// The recording of macOS (DESIGN 「녹화」, ARCHITECTURE 「녹화」): the picture
// of the app's window or of its screen by ScreenCaptureKit, the system's
// sound with it, the microphone by AVCaptureSession, and the MP4 by
// AVAssetWriter, whose H.264 is VideoToolbox's and AAC AudioToolbox's: only
// what the system has. The sound goes to the app (src/record/mixer.rs) to be
// mixed and comes back to be written. Rust calls the functions marked
// @_cdecl from threads of its own, never the main one; everything of a
// recording happens on one queue.
//
// The time line of the file: host time from `go`, less the paused time.
// Frames go in at the frame rate from a timer, the newest picture each time,
// so the file has every frame even while the screen does not change. The
// first picture is one without the count down (`clean`), put at the start.

import AVFoundation
import CoreGraphics
import CoreMedia
import Foundation
import ScreenCaptureKit
import VideoToolbox

public typealias HvAudio = @convention(c) (UnsafeMutableRawPointer?, Int32, UnsafePointer<Float>?, Int32, Int32, Int32, Int64) -> Void
public typealias HvEvent = @convention(c) (UnsafeMutableRawPointer?, UnsafePointer<CChar>?) -> Void

/// Sources of the sound as the app hears them; TICK tells it where the time
/// line is, for the mix up to then, and FLUSH asks it for the rest.
let MIC: Int32 = 0
let SYSTEM: Int32 = 1
let FLUSH: Int32 = 2
let TICK: Int32 = 3
let RATE: Int32 = 48_000

func cString(_ text: String) -> UnsafeMutablePointer<CChar> { strdup(text)! }

func json(_ value: Any) -> UnsafeMutablePointer<CChar> {
    let data = (try? JSONSerialization.data(withJSONObject: value)) ?? Data("{}".utf8)
    return cString(String(decoding: data, as: UTF8.self))
}

@_cdecl("hv_rec_free")
public func hvRecFree(_ text: UnsafeMutablePointer<CChar>?) { free(text) }

// ---------- what the system has ----------

/// Whether VideoToolbox has an H.264 encoder in hardware.
func hardwareH264() -> Bool {
    var list: CFArray?
    guard VTCopyVideoEncoderList(nil, &list) == noErr, let encoders = list as? [[String: Any]] else { return false }
    return encoders.contains { encoder in
        (encoder[kVTVideoEncoderList_CodecType as String] as? UInt32) == kCMVideoCodecType_H264
            && (encoder[kVTVideoEncoderList_IsHardwareAccelerated as String] as? Bool) == true
    }
}

func microphones() -> [AVCaptureDevice] {
    let kinds: [AVCaptureDevice.DeviceType]
    if #available(macOS 14.0, *) {
        kinds = [.microphone, .external]
    } else {
        kinds = [.builtInMicrophone, .externalUnknown]
    }
    return AVCaptureDevice.DiscoverySession(deviceTypes: kinds, mediaType: .audio, position: .unspecified).devices
}

func micAccess() -> String {
    switch AVCaptureDevice.authorizationStatus(for: .audio) {
    case .authorized: return "granted"
    case .denied: return "denied"
    case .restricted: return "restricted"
    default: return "ask"
    }
}

/// What 설정 and the start of a recording need to know, as JSON: whether
/// this macOS records (13 and later: ScreenCaptureKit with the system's
/// sound), the permissions, the encoder and the microphones. Asks nothing.
@_cdecl("hv_rec_probe")
public func hvRecProbe() -> UnsafeMutablePointer<CChar> {
    let os = ProcessInfo.processInfo.operatingSystemVersion
    var supported = false
    if #available(macOS 13.0, *) { supported = true }
    return json([
        "os": "\(os.majorVersion).\(os.minorVersion).\(os.patchVersion)",
        "supported": supported,
        "screen": CGPreflightScreenCaptureAccess() ? "granted" : "ask",
        "mic": micAccess(),
        "hardware": hardwareH264(),
        "mics": microphones().map { ["id": $0.uniqueID, "name": $0.localizedName] },
        "defaultMic": AVCaptureDevice.default(for: .audio)?.uniqueID ?? "",
    ])
}

/// Asks for 화면 기록 the first time; false when it is not given (macOS
/// then wants the app started again once it is).
@_cdecl("hv_rec_request_screen")
public func hvRecRequestScreen() -> Bool { CGRequestScreenCaptureAccess() }

/// Asks for the microphone the first time, and waits for the answer.
@_cdecl("hv_rec_request_mic")
public func hvRecRequestMic() -> Bool {
    if AVCaptureDevice.authorizationStatus(for: .audio) == .authorized { return true }
    let answered = DispatchSemaphore(value: 0)
    var given = false
    AVCaptureDevice.requestAccess(for: .audio) { ok in
        given = ok
        answered.signal()
    }
    answered.wait()
    return given
}

// ---------- what is recorded ----------

/// How long ScreenCaptureKit is waited for, in seconds: it may never answer,
/// and it may ask the user something first. Not measured.
let ANSWER_WITHIN = 30.0

/// An answer given on another thread, waited for only so long.
final class Answer<T> {
    private let done = DispatchSemaphore(value: 0)
    private let lock = NSLock()
    private var result: Result<T, Error>?
    private var over = false

    /// Gives the answer; false when nobody waits for it any more.
    @discardableResult
    func give(_ answer: Result<T, Error>) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        if over { return false }
        result = answer
        done.signal()
        return true
    }

    /// Gives `value`, or why there is none: the system's `error`, else `missing`.
    func give(_ value: T?, _ error: Error?, _ missing: @autoclosure () -> Error) {
        give(value.map(Result.success) ?? .failure(error ?? missing()))
    }

    /// The answer, waited for `seconds` at most.
    func wait(_ seconds: Double) throws -> T {
        _ = done.wait(timeout: .now() + seconds)
        lock.lock()
        defer { lock.unlock() }
        over = true
        guard let result else {
            throw NSError(domain: "hv", code: 8, userInfo: [NSLocalizedDescriptionKey: "macOS의 화면 캡처가 \(Int(seconds))초 안에 답하지 않았습니다. 다시 해 보고, 계속되면 앱을 다시 실행하세요"])
        }
        return try result.get()
    }
}

@available(macOS 13.0, *)
func shareable(within seconds: Double = ANSWER_WITHIN) throws -> SCShareableContent {
    let answer = Answer<SCShareableContent>()
    SCShareableContent.getExcludingDesktopWindows(false, onScreenWindowsOnly: true) { found, error in
        answer.give(found, error, NSError(domain: "hv", code: 1, userInfo: [NSLocalizedDescriptionKey: "화면 내용을 읽지 못했습니다"]))
    }
    return try answer.wait(seconds)
}

/// The scale of the screen `display` (pixels to a point).
func scale(of display: CGDirectDisplayID) -> CGFloat {
    guard let mode = CGDisplayCopyDisplayMode(display), mode.width > 0 else { return 2 }
    return CGFloat(mode.pixelWidth) / CGFloat(mode.width)
}

/// The window `number` of this app, and the screen most of it is on.
@available(macOS 13.0, *)
func source(_ number: UInt32) throws -> (SCWindow, SCDisplay) {
    let content = try shareable()
    guard let window = content.windows.first(where: { $0.windowID == number }) else {
        throw NSError(domain: "hv", code: 2, userInfo: [NSLocalizedDescriptionKey: "앱 창을 찾지 못했습니다"])
    }
    let center = CGPoint(x: window.frame.midX, y: window.frame.midY)
    guard let display = content.displays.first(where: { $0.frame.contains(center) }) ?? content.displays.first else {
        throw NSError(domain: "hv", code: 3, userInfo: [NSLocalizedDescriptionKey: "화면을 찾지 못했습니다"])
    }
    return (window, display)
}

/// The window `number` of this app, waited for a little, as it may only just
/// have been shown; none for 0, or when it does not show.
@available(macOS 13.0, *)
func shown(_ number: UInt32) -> SCWindow? {
    guard number != 0 else { return nil }
    for _ in 0..<10 {
        if let window = try? shareable(within: 1).windows.first(where: { $0.windowID == number }) { return window }
        Thread.sleep(forTimeInterval: 0.05)
    }
    return nil
}

/// The size in pixels of what `scope` ("window" or "display") records of
/// window `number`, as JSON, or an error.
@_cdecl("hv_rec_source")
public func hvRecSource(_ number: UInt32, _ scope: UnsafePointer<CChar>) -> UnsafeMutablePointer<CChar> {
    guard #available(macOS 13.0, *) else { return json(["error": "macOS 13 이상에서 녹화할 수 있습니다"]) }
    do {
        let (window, display) = try source(number)
        let s = scale(of: display.displayID)
        let size = String(cString: scope) == "display"
            ? CGSize(width: CGFloat(display.width) * s, height: CGFloat(display.height) * s)
            : CGSize(width: window.frame.width * s, height: window.frame.height * s)
        return json(["width": Int(size.width.rounded()), "height": Int(size.height.rounded())])
    } catch {
        return json(["error": error.localizedDescription])
    }
}

// ---------- opening and closing ----------

/// The system's sound, less this app's own, with what `settings` captures.
@available(macOS 13.0, *)
func takeSystemSound(_ settings: SCStreamConfiguration) {
    settings.capturesAudio = true
    settings.sampleRate = Int(RATE)
    settings.channelCount = 2
    settings.excludesCurrentProcessAudio = true
}

/// Starts `stream`, and waits until it has; one that starts too late is stopped again.
@available(macOS 13.0, *)
func startCapture(_ stream: SCStream, within seconds: Double = ANSWER_WITHIN) throws {
    let answer = Answer<Void>()
    stream.startCapture { error in
        if let error {
            answer.give(.failure(error))
        } else if !answer.give(.success(())) {
            stream.stopCapture { _ in }
        }
    }
    try answer.wait(seconds)
}

/// Stops `stream`, and waits until it has, `seconds` at most.
@available(macOS 13.0, *)
func stopCapture(_ stream: SCStream, within seconds: Double = 3) {
    let done = DispatchSemaphore(value: 0)
    stream.stopCapture { _ in done.signal() }
    _ = done.wait(timeout: .now() + seconds)
}

/// The code of the error of `openMicrophone` when there is no microphone.
let NO_MICROPHONE = 6

/// Microphone `id`, the default one when it is not there, heard by `delegate` on `queue`.
func openMicrophone(_ id: String, _ delegate: AVCaptureAudioDataOutputSampleBufferDelegate, _ queue: DispatchQueue) throws -> AVCaptureSession {
    let session = AVCaptureSession()
    guard let device = microphones().first(where: { $0.uniqueID == id }) ?? AVCaptureDevice.default(for: .audio) else {
        throw NSError(domain: "hv", code: NO_MICROPHONE, userInfo: [NSLocalizedDescriptionKey: "마이크를 찾지 못했습니다"])
    }
    let input = try AVCaptureDeviceInput(device: device)
    let output = AVCaptureAudioDataOutput()
    output.audioSettings = monoFloat
    output.setSampleBufferDelegate(delegate, queue: queue)
    guard session.canAddInput(input), session.canAddOutput(output) else {
        throw NSError(domain: "hv", code: 7, userInfo: [NSLocalizedDescriptionKey: "마이크를 열지 못했습니다"])
    }
    session.addInput(input)
    session.addOutput(output)
    session.startRunning()
    return session
}

// ---------- a recording ----------

struct Config: Decodable {
    let path: String
    let scope: String
    let window: UInt32
    let width: Int
    let height: Int
    let fps: Int32
    let videoBitrate: Int
    let audioBitrate: Int
    let mic: Bool
    let micId: String
    let system: Bool
    /// The automatic run's: a test pattern and two tones in place of the screen and the sound.
    let synthetic: Bool
    /// The window of the recording's time and sound (record/info.rs), left
    /// out of a recording of the screen; 0 for none.
    let exclude: UInt32
    /// record/mod.rs SETTLE and ARRIVE, in ms.
    let settle: Int64
    let arrive: Int64
}

final class Recording: NSObject, AVCaptureAudioDataOutputSampleBufferDelegate {
    let config: Config
    let context: UnsafeMutableRawPointer?
    let audio: HvAudio
    let event: HvEvent
    let queue = DispatchQueue(label: "kr.hossam.lecturestudio.record")
    let clock = CMClockGetHostTimeClock()

    let writer: AVAssetWriter
    let videoIn: AVAssetWriterInput
    let audioIn: AVAssetWriterInput
    let adaptor: AVAssetWriterInputPixelBufferAdaptor
    var audioFormat: CMAudioFormatDescription?

    var stream: AnyObject?
    var mic: AVCaptureSession?
    var timer: DispatchSourceTimer?

    /// The newest picture and when it was taken (host time).
    var latest: CVPixelBuffer?
    var latestAt = CMTime.invalid
    /// Host time of `go`, before which nothing is written, and the paused time.
    var goAt: CMTime?
    var started = false
    var pausedAt: CMTime?
    var paused = CMTime.zero
    var lastFrame: Int64 = -1
    /// The frame of the time line at 48 kHz the timer last reached.
    var lastNow: Int64 = 0
    var failed: String?
    /// The automatic run's tones, by frame of the time line.
    var tone: Int64 = 0

    init(_ config: Config, _ context: UnsafeMutableRawPointer?, _ audio: @escaping HvAudio, _ event: @escaping HvEvent) throws {
        self.config = config
        self.context = context
        self.audio = audio
        self.event = event
        let url = URL(fileURLWithPath: config.path)
        writer = try AVAssetWriter(outputURL: url, fileType: .mp4)
        // the index before the samples (YouTube's Fast Start), and a movie
        // fragment every 10 s, so that a recording cut off plays up to its last
        writer.shouldOptimizeForNetworkUse = true
        writer.movieFragmentInterval = CMTime(seconds: 10, preferredTimescale: 1_000)

        // a key frame every two seconds: a lecture's screen changes little,
        // and a key frame of it costs as much as many frames that follow it
        let keyEvery = Int(config.fps) * 2
        var compression: [String: Any] = [
            AVVideoAverageBitRateKey: config.videoBitrate,
            AVVideoProfileLevelKey: AVVideoProfileLevelH264HighAutoLevel,
            AVVideoH264EntropyModeKey: AVVideoH264EntropyModeCABAC,
            AVVideoMaxKeyFrameIntervalKey: keyEvery,
            AVVideoMaxKeyFrameIntervalDurationKey: Double(keyEvery) / Double(config.fps),
            AVVideoAllowFrameReorderingKey: true,
            AVVideoExpectedSourceFrameRateKey: config.fps,
            kVTCompressionPropertyKey_AllowOpenGOP as String: false,
        ]
        func video(_ compression: [String: Any]) -> [String: Any] {
            [
                AVVideoCodecKey: AVVideoCodecType.h264,
                AVVideoWidthKey: config.width,
                AVVideoHeightKey: config.height,
                AVVideoColorPropertiesKey: [
                    AVVideoColorPrimariesKey: AVVideoColorPrimaries_ITU_R_709_2,
                    AVVideoTransferFunctionKey: AVVideoTransferFunction_ITU_R_709_2,
                    AVVideoYCbCrMatrixKey: AVVideoYCbCrMatrix_ITU_R_709_2,
                ],
                AVVideoCompressionPropertiesKey: compression,
            ]
        }
        // a system that does not take closed GOPs as asked keeps VideoToolbox's own
        if !writer.canApply(outputSettings: video(compression), forMediaType: .video) {
            compression.removeValue(forKey: kVTCompressionPropertyKey_AllowOpenGOP as String)
        }
        videoIn = AVAssetWriterInput(mediaType: .video, outputSettings: video(compression))
        videoIn.expectsMediaDataInRealTime = true
        adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: videoIn, sourcePixelBufferAttributes: [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange,
            kCVPixelBufferWidthKey as String: config.width,
            kCVPixelBufferHeightKey as String: config.height,
        ])

        // AAC-LC, 48 kHz stereo (quality.rs AUDIO_BITRATE)
        let sound: [String: Any] = [
            AVFormatIDKey: kAudioFormatMPEG4AAC,
            AVSampleRateKey: RATE,
            AVNumberOfChannelsKey: 2,
            AVEncoderBitRateKey: config.audioBitrate,
        ]
        audioIn = AVAssetWriterInput(mediaType: .audio, outputSettings: sound)
        audioIn.expectsMediaDataInRealTime = true
        guard writer.canAdd(videoIn), writer.canAdd(audioIn) else {
            throw NSError(domain: "hv", code: 4, userInfo: [NSLocalizedDescriptionKey: "녹화 파일을 만들 수 없습니다"])
        }
        writer.add(videoIn)
        writer.add(audioIn)

        var asbd = AudioStreamBasicDescription(
            mSampleRate: Float64(RATE), mFormatID: kAudioFormatLinearPCM,
            mFormatFlags: kAudioFormatFlagIsFloat | kAudioFormatFlagIsPacked,
            mBytesPerPacket: 8, mFramesPerPacket: 1, mBytesPerFrame: 8,
            mChannelsPerFrame: 2, mBitsPerChannel: 32, mReserved: 0)
        CMAudioFormatDescriptionCreate(allocator: nil, asbd: &asbd, layoutSize: 0, layout: nil, magicCookieSize: 0, magicCookie: nil, extensions: nil, formatDescriptionOut: &audioFormat)
        super.init()
    }

    func tell(_ value: [String: Any]) {
        let text = json(value)
        event(context, text)
        free(text)
    }

    /// Starts the capture; nothing is written before `go`.
    @available(macOS 13.0, *)
    func start() throws {
        guard writer.startWriting() else { throw writer.error ?? NSError(domain: "hv", code: 5) }
        if !config.synthetic {
            do {
                try startStream()
                if config.mic { mic = try openMicrophone(config.micId, self, queue) }
            } catch {
                // no capture goes on after a failed start, nor calls the app back
                queue.sync { failed = error.localizedDescription }
                _ = stop()
                throw error
            }
        }
        let timer = DispatchSource.makeTimerSource(queue: queue)
        timer.schedule(deadline: .now(), repeating: 1.0 / Double(config.fps), leeway: .milliseconds(1))
        timer.setEventHandler { [weak self] in self?.tick() }
        timer.resume()
        self.timer = timer
    }

    @available(macOS 13.0, *)
    func startStream() throws {
        let (window, display) = try source(config.window)
        let filter = config.scope == "display"
            ? SCContentFilter(display: display, excludingWindows: shown(config.exclude).map { [$0] } ?? [])
            : SCContentFilter(desktopIndependentWindow: window)
        let settings = SCStreamConfiguration()
        settings.width = config.width
        settings.height = config.height
        settings.minimumFrameInterval = CMTime(value: 1, timescale: config.fps)
        settings.pixelFormat = kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange
        settings.colorMatrix = CGDisplayStream.yCbCrMatrix_ITU_R_709_2
        settings.showsCursor = true
        settings.queueDepth = 6
        if #available(macOS 14.0, *) { settings.ignoreShadowsSingleWindow = true }
        if config.system { takeSystemSound(settings) }
        let stream = SCStream(filter: filter, configuration: settings, delegate: self)
        try stream.addStreamOutput(self, type: .screen, sampleHandlerQueue: queue)
        if config.system { try stream.addStreamOutput(self, type: .audio, sampleHandlerQueue: queue) }
        try startCapture(stream)
        self.stream = stream
    }

    /// Where host time `at` is on the file's time line, in seconds; nil before `go` and while paused.
    func line(_ at: CMTime) -> Double? {
        guard let goAt, pausedAt == nil, at >= goAt else { return nil }
        return CMTimeSubtract(CMTimeSubtract(at, goAt), paused).seconds
    }

    /// Whether the newest picture is without the count down: taken once the
    /// screen had settled after `go`, or, on a screen that does not change and
    /// so gives no new picture, the last to come of those taken by then.
    func clean(_ now: CMTime) -> Bool {
        guard let goAt else { return false }
        let settled = CMTimeAdd(goAt, CMTime(value: config.settle, timescale: 1_000))
        return latestAt >= settled || now >= CMTimeAdd(settled, CMTime(value: config.arrive, timescale: 1_000))
    }

    // the timer: the newest picture, as frame n of the time line
    func tick() {
        let now = CMClockGetTime(clock)
        if config.synthetic { synthesize(now) }
        guard failed == nil, let t = line(now), let frame = latest else { return }
        if !started {
            guard clean(now) || config.synthetic else { return }
            writer.startSession(atSourceTime: .zero)
            started = true
        }
        lastNow = Int64(t * Double(RATE))
        audio(context, TICK, nil, 0, 2, RATE, lastNow)
        // the first picture stands from the start of the file on
        let n = lastFrame < 0 ? 0 : Int64((t * Double(config.fps)).rounded())
        guard n > lastFrame, videoIn.isReadyForMoreMediaData else { return }
        if !adaptor.append(frame, withPresentationTime: CMTime(value: n, timescale: config.fps)) {
            fail(writer.error?.localizedDescription ?? "화면을 쓰지 못했습니다", input: "video")
            return
        }
        lastFrame = n
    }

    /// Sound in, to the app to be mixed: `samples` are interleaved, `channels`
    /// to a frame. From `go` on: the app holds it until the first picture.
    func hear(_ source: Int32, _ sample: CMSampleBuffer) {
        guard let t = line(CMSampleBufferGetPresentationTimeStamp(sample)), let (samples, channels, rate) = pcm(sample) else { return }
        let pos = Int64((t * Double(RATE)).rounded())
        samples.withUnsafeBufferPointer { buffer in
            audio(context, source, buffer.baseAddress, Int32(samples.count / channels), Int32(channels), Int32(rate), pos)
        }
    }

    /// Mixed sound back from the app, stereo interleaved, from frame `pos`.
    func write(_ samples: UnsafePointer<Float>, _ frames: Int, _ pos: Int64) {
        guard started, failed == nil, frames > 0, let audioFormat, audioIn.isReadyForMoreMediaData else { return }
        let bytes = frames * 8
        var block: CMBlockBuffer?
        guard CMBlockBufferCreateWithMemoryBlock(allocator: nil, memoryBlock: nil, blockLength: bytes, blockAllocator: nil, customBlockSource: nil, offsetToData: 0, dataLength: bytes, flags: kCMBlockBufferAssureMemoryNowFlag, blockBufferOut: &block) == noErr, let block,
              CMBlockBufferReplaceDataBytes(with: samples, blockBuffer: block, offsetIntoDestination: 0, dataLength: bytes) == noErr else { return }
        var sample: CMSampleBuffer?
        guard CMAudioSampleBufferCreateReadyWithPacketDescriptions(allocator: nil, dataBuffer: block, formatDescription: audioFormat, sampleCount: frames, presentationTimeStamp: CMTime(value: pos, timescale: RATE), packetDescriptions: nil, sampleBufferOut: &sample) == noErr, let sample else { return }
        if !audioIn.append(sample) { fail(writer.error?.localizedDescription ?? "소리를 쓰지 못했습니다", input: "audio") }
    }

    func fail(_ why: String, input: String = "") {
        guard failed == nil else { return }
        failed = why
        // the writer's error in full, for the log: its domain, code and the error under it
        if let error = writer.error as NSError? {
            FileHandle.standardError.write(Data("recording failed (\(input)): \(error.domain) \(error.code) \(error.userInfo)\n".utf8))
        }
        tell(["kind": "failed", "error": why])
    }

    // the microphone
    func captureOutput(_ output: AVCaptureOutput, didOutput sample: CMSampleBuffer, from connection: AVCaptureConnection) {
        hear(MIC, sample)
    }

    // ---------- the automatic run's ----------

    /// Moving bars and, from frame 0 of the time line on, 440 Hz on the
    /// microphone and 880 Hz from the system, each at half of full.
    func synthesize(_ now: CMTime) {
        if latest == nil, let pool = adaptor.pixelBufferPool {
            var buffer: CVPixelBuffer?
            CVPixelBufferPoolCreatePixelBuffer(nil, pool, &buffer)
            latest = buffer
        }
        if let picture = latest {
            CVPixelBufferLockBaseAddress(picture, [])
            let width = CVPixelBufferGetWidthOfPlane(picture, 0)
            let height = CVPixelBufferGetHeightOfPlane(picture, 0)
            let step = Int(lastFrame + 1) * 8
            if let luma = CVPixelBufferGetBaseAddressOfPlane(picture, 0)?.assumingMemoryBound(to: UInt8.self) {
                let row = CVPixelBufferGetBytesPerRowOfPlane(picture, 0)
                for y in 0..<height {
                    for x in 0..<width { luma[y * row + x] = UInt8(((x + step) / 64 % 2 == 0) ? 200 : 40) }
                }
            }
            if let chroma = CVPixelBufferGetBaseAddressOfPlane(picture, 1) {
                memset(chroma, 128, CVPixelBufferGetBytesPerRowOfPlane(picture, 1) * CVPixelBufferGetHeightOfPlane(picture, 1))
            }
            CVPixelBufferUnlockBaseAddress(picture, [])
            latestAt = now
        }
        guard started, let t = line(now) else { return }
        let upTo = Int64(t * Double(RATE))
        guard upTo > tone else { return }
        let frames = Int(upTo - tone)
        let at = { (hz: Double, i: Int) in Float(sin(Double(self.tone + Int64(i)) * hz * 2 * .pi / Double(RATE)) * 0.5) }
        let mic = (0..<frames).map { at(440, $0) }
        let system = (0..<frames).flatMap { i -> [Float] in let s = at(880, i); return [s, s] }
        mic.withUnsafeBufferPointer { audio(context, MIC, $0.baseAddress, Int32(frames), 1, RATE, tone) }
        system.withUnsafeBufferPointer { audio(context, SYSTEM, $0.baseAddress, Int32(frames), 2, RATE, tone) }
        tone = upTo
    }

    // ---------- the controls ----------

    func go() { queue.sync { goAt = CMClockGetTime(clock) } }

    func pause() {
        queue.sync {
            if pausedAt == nil { pausedAt = CMClockGetTime(clock) }
        }
    }

    func resume() {
        queue.sync {
            if let at = pausedAt {
                paused = CMTimeAdd(paused, CMTimeSubtract(CMClockGetTime(clock), at))
                pausedAt = nil
            }
        }
    }

    /// Ends the capture and the file; the error that cut it short, if any.
    func stop() -> String? {
        if #available(macOS 13.0, *), let stream = stream as? SCStream { stopCapture(stream) }
        mic?.stopRunning()
        var started = false
        queue.sync {
            timer?.cancel()
            started = self.started
            if started {
                // the rest of the sound the app holds
                audio(context, FLUSH, nil, 0, 2, RATE, lastNow)
                videoIn.markAsFinished()
                audioIn.markAsFinished()
            }
        }
        guard started else {
            writer.cancelWriting()
            try? FileManager.default.removeItem(atPath: config.path)
            return failed ?? "녹화가 시작되기 전에 끝났습니다"
        }
        let done = DispatchSemaphore(value: 0)
        writer.finishWriting { done.signal() }
        done.wait()
        if writer.status != .completed { return writer.error?.localizedDescription ?? failed ?? "녹화 파일을 닫지 못했습니다" }
        return failed
    }
}

// ScreenCaptureKit's, which macOS before 13 lacks (its sound came in 13)
@available(macOS 13.0, *)
extension Recording: SCStreamOutput, SCStreamDelegate {
    // SCStreamOutput
    func stream(_ stream: SCStream, didOutputSampleBuffer sample: CMSampleBuffer, of type: SCStreamOutputType) {
        switch type {
        case .screen:
            guard let infos = CMSampleBufferGetSampleAttachmentsArray(sample, createIfNecessary: false) as? [[SCStreamFrameInfo: Any]],
                  let status = infos.first?[.status] as? Int, SCFrameStatus(rawValue: status) == .complete,
                  let picture = CMSampleBufferGetImageBuffer(sample) else { return }
            latest = picture
            latestAt = CMSampleBufferGetPresentationTimeStamp(sample)
        case .audio:
            hear(SYSTEM, sample)
        default:
            break
        }
    }

    // SCStreamDelegate: the capture ended by itself, as when the window closed
    func stream(_ stream: SCStream, didStopWithError error: Error) {
        queue.async { self.fail(error.localizedDescription) }
    }
}

let monoFloat: [String: Any] = [
    AVFormatIDKey: kAudioFormatLinearPCM,
    AVSampleRateKey: RATE,
    AVNumberOfChannelsKey: 1,
    AVLinearPCMBitDepthKey: 32,
    AVLinearPCMIsFloatKey: true,
    AVLinearPCMIsNonInterleaved: false,
    AVLinearPCMIsBigEndianKey: false,
]

/// The 32-bit float samples of `sample`, interleaved, with channels and rate.
func pcm(_ sample: CMSampleBuffer) -> ([Float], Int, Double)? {
    guard let format = CMSampleBufferGetFormatDescription(sample),
          let asbd = CMAudioFormatDescriptionGetStreamBasicDescription(format)?.pointee,
          asbd.mFormatID == kAudioFormatLinearPCM, asbd.mFormatFlags & kAudioFormatFlagIsFloat != 0, asbd.mBitsPerChannel == 32 else { return nil }
    let frames = CMSampleBufferGetNumSamples(sample)
    let channels = Int(asbd.mChannelsPerFrame)
    guard frames > 0, channels > 0 else { return nil }
    var needed = 0
    CMSampleBufferGetAudioBufferListWithRetainedBlockBuffer(sample, bufferListSizeNeededOut: &needed, bufferListOut: nil, bufferListSize: 0, blockBufferAllocator: nil, blockBufferMemoryAllocator: nil, flags: 0, blockBufferOut: nil)
    let raw = UnsafeMutableRawPointer.allocate(byteCount: needed, alignment: 16)
    defer { raw.deallocate() }
    let list = raw.bindMemory(to: AudioBufferList.self, capacity: 1)
    var block: CMBlockBuffer?
    guard CMSampleBufferGetAudioBufferListWithRetainedBlockBuffer(sample, bufferListSizeNeededOut: nil, bufferListOut: list, bufferListSize: needed, blockBufferAllocator: nil, blockBufferMemoryAllocator: nil, flags: kCMSampleBufferFlag_AudioBufferList_Assure16ByteAlignment, blockBufferOut: &block) == noErr else { return nil }
    var out = [Float](repeating: 0, count: frames * channels)
    let buffers = UnsafeMutableAudioBufferListPointer(list)
    if asbd.mFormatFlags & kAudioFormatFlagIsNonInterleaved != 0 {
        for (c, buffer) in buffers.enumerated() where c < channels {
            guard let data = buffer.mData?.assumingMemoryBound(to: Float.self) else { continue }
            for i in 0..<frames { out[i * channels + c] = data[i] }
        }
    } else if let data = buffers.first?.mData?.assumingMemoryBound(to: Float.self) {
        for i in 0..<(frames * channels) { out[i] = data[i] }
    }
    return (out, channels, asbd.mSampleRate)
}

var current: Recording?

/// Starts a recording of `config` (JSON of Config), up to `go`; nil, or the error.
@_cdecl("hv_rec_start")
public func hvRecStart(_ config: UnsafePointer<CChar>, _ context: UnsafeMutableRawPointer?, _ audio: @escaping HvAudio, _ event: @escaping HvEvent) -> UnsafeMutablePointer<CChar>? {
    guard #available(macOS 13.0, *) else { return cString("macOS 13 이상에서 녹화할 수 있습니다") }
    do {
        let parsed = try JSONDecoder().decode(Config.self, from: Data(String(cString: config).utf8))
        let recording = try Recording(parsed, context, audio, event)
        try recording.start()
        current = recording
        return nil
    } catch {
        return cString(error.localizedDescription)
    }
}

@_cdecl("hv_rec_go")
public func hvRecGo() { current?.go() }

@_cdecl("hv_rec_pause")
public func hvRecPause() { current?.pause() }

@_cdecl("hv_rec_resume")
public func hvRecResume() { current?.resume() }

/// Mixed sound from the app (called on the recording's queue, from `audio`).
@_cdecl("hv_rec_write")
public func hvRecWrite(_ samples: UnsafePointer<Float>, _ frames: Int32, _ pos: Int64) {
    current?.write(samples, Int(frames), pos)
}

/// Ends the recording; nil, or why it failed or ended early.
@_cdecl("hv_rec_stop")
public func hvRecStop() -> UnsafeMutablePointer<CChar>? {
    guard let recording = current else { return nil }
    current = nil
    return recording.stop().map(cString)
}

// ---------- the meters ----------

/// One source heard and nothing kept of it: for the meters of 설정 and of
/// 「녹화 범위」, and the broadcast's microphone (Broadcast.swift).
final class Meter: NSObject, AVCaptureAudioDataOutputSampleBufferDelegate {
    let source: Int32
    let context: UnsafeMutableRawPointer?
    let audio: HvAudio
    let queue = DispatchQueue(label: "kr.hossam.lecturestudio.meter")
    var session: AVCaptureSession?
    var stream: AnyObject?
    var closed = false

    /// Microphone `id`.
    init(_ id: String, _ context: UnsafeMutableRawPointer?, _ audio: @escaping HvAudio) throws {
        source = MIC
        self.context = context
        self.audio = audio
        super.init()
        session = try openMicrophone(id, self, queue)
    }

    /// The system's sound, as a recording takes it: of a capture whose picture nobody takes.
    @available(macOS 13.0, *)
    init(systemSound context: UnsafeMutableRawPointer?, _ audio: @escaping HvAudio) throws {
        source = SYSTEM
        self.context = context
        self.audio = audio
        super.init()
        guard let display = try shareable().displays.first else {
            throw NSError(domain: "hv", code: 3, userInfo: [NSLocalizedDescriptionKey: "화면을 찾지 못했습니다"])
        }
        let settings = SCStreamConfiguration()
        settings.width = 2
        settings.height = 2
        settings.minimumFrameInterval = CMTime(value: 1, timescale: 1)
        takeSystemSound(settings)
        let stream = SCStream(filter: SCContentFilter(display: display, excludingWindows: []), configuration: settings, delegate: nil)
        try stream.addStreamOutput(self, type: .audio, sampleHandlerQueue: queue)
        do {
            try startCapture(stream)
        } catch {
            // one that starts too late is not heard: the app's side is gone by then
            close()
            throw error
        }
        self.stream = stream
    }

    /// Lets go of the source; the app's callback is not called any more after it.
    func close() {
        session?.stopRunning()
        if #available(macOS 13.0, *), let stream = stream as? SCStream { stopCapture(stream) }
        queue.sync { closed = true }
    }

    func hear(_ sample: CMSampleBuffer) {
        guard !closed, let (samples, channels, rate) = pcm(sample) else { return }
        samples.withUnsafeBufferPointer { audio(context, source, $0.baseAddress, Int32(samples.count / channels), Int32(channels), Int32(rate), 0) }
    }

    func captureOutput(_ output: AVCaptureOutput, didOutput sample: CMSampleBuffer, from connection: AVCaptureConnection) {
        hear(sample)
    }
}

@available(macOS 13.0, *)
extension Meter: SCStreamOutput {
    func stream(_ stream: SCStream, didOutputSampleBuffer sample: CMSampleBuffer, of type: SCStreamOutputType) {
        if type == .audio { hear(sample) }
    }
}

/// Opens `source` (microphone `id`) for a meter, in `meter` until
/// `hv_rec_meter_stop`; nil, or why not as JSON of record/mod.rs Unheard.
/// Asks for the microphone the first time; 화면 기록 is only looked at.
@_cdecl("hv_rec_meter_start")
public func hvRecMeterStart(_ source: Int32, _ id: UnsafePointer<CChar>, _ context: UnsafeMutableRawPointer?, _ audio: @escaping HvAudio, _ meter: UnsafeMutablePointer<UnsafeMutableRawPointer?>) -> UnsafeMutablePointer<CChar>? {
    do {
        let open: Meter
        if source == MIC {
            guard hvRecRequestMic() else { return json(["short": "권한 없음", "why": "마이크 권한이 없습니다"]) }
            open = try Meter(String(cString: id), context, audio)
        } else {
            guard #available(macOS 13.0, *) else { return json(["short": "지원 안 함", "why": "macOS 13 이상에서 들을 수 있습니다"]) }
            guard CGPreflightScreenCaptureAccess() else { return json(["short": "권한 없음", "why": "화면 기록 권한이 없습니다"]) }
            open = try Meter(systemSound: context, audio)
        }
        meter.pointee = Unmanaged.passRetained(open).toOpaque()
        return nil
    } catch {
        let missing = (error as NSError).domain == "hv" && (error as NSError).code == NO_MICROPHONE
        return json(["short": missing ? "장치 없음" : "열기 실패", "why": error.localizedDescription])
    }
}

@_cdecl("hv_rec_meter_stop")
public func hvRecMeterStop(_ meter: UnsafeMutableRawPointer) {
    Unmanaged<Meter>.fromOpaque(meter).takeRetainedValue().close()
}
