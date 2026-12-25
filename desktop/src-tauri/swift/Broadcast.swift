// The broadcast of macOS (docs/broadcast/ARCHITECTURE.md 「캡처」,
// 「부호화」): the app's window or a display by ScreenCaptureKit as NV12 of
// the broadcast's size, encoded by VideoToolbox in real time as H.264
// Constrained Baseline and handed to the app as Annex B; the microphone by
// the recording's Meter (Recorder.swift, the same module). The broadcast's
// own windows are left out of a display's capture by their window numbers,
// as macOS 15 does not honour a window's sharingType.
//
// A picture is encoded when it changed, when a viewer needs a key frame, and
// at least once a second, with a key frame every `keyEvery`. Everything of a
// broadcast happens on its queue; VideoToolbox calls back on its own thread.

import AVFoundation
import CoreGraphics
import CoreMedia
import Foundation
import ScreenCaptureKit
import SystemConfiguration
import VideoToolbox

public typealias HvVideo = @convention(c) (UnsafeMutableRawPointer?, UnsafePointer<UInt8>?, Int, Bool) -> Void
public typealias HvWant = @convention(c) (UnsafeMutableRawPointer?) -> Bool

func castError(_ text: String) -> NSError {
    NSError(domain: "hv", code: 20, userInfo: [NSLocalizedDescriptionKey: text])
}

// ---------- the displays and the network ----------

func activeDisplays() -> [CGDirectDisplayID] {
    var count: UInt32 = 0
    CGGetActiveDisplayList(0, nil, &count)
    var list = [CGDirectDisplayID](repeating: 0, count: Int(count))
    CGGetActiveDisplayList(count, &list, &count)
    return Array(list.prefix(Int(count)))
}

/// The displays as JSON: their ids, names and which is the main one.
@_cdecl("hv_cast_monitors")
public func hvCastMonitors() -> UnsafeMutablePointer<CChar> {
    json(activeDisplays().enumerated().map { i, id -> [String: Any] in
        let mode = CGDisplayCopyDisplayMode(id)
        let (w, h) = (mode?.pixelWidth ?? CGDisplayPixelsWide(id), mode?.pixelHeight ?? CGDisplayPixelsHigh(id))
        let main = CGDisplayIsMain(id) != 0
        return ["id": String(id), "name": "모니터 \(i + 1) (\(w)×\(h)\(main ? ", 주 모니터" : ""))", "primary": main]
    })
}

/// The display the middle of window `number` is on.
func display(of number: UInt32) -> CGDirectDisplayID? {
    guard let infos = CGWindowListCopyWindowInfo(.optionIncludingWindow, CGWindowID(number)) as? [[String: Any]],
          let bounds = infos.first?[kCGWindowBounds as String] as? NSDictionary,
          let rect = CGRect(dictionaryRepresentation: bounds as CFDictionary) else { return nil }
    var id: CGDirectDisplayID = 0
    var count: UInt32 = 0
    CGGetDisplaysWithPoint(CGPoint(x: rect.midX, y: rect.midY), 1, &id, &count)
    return count > 0 ? id : nil
}

@_cdecl("hv_cast_monitor_of")
public func hvCastMonitorOf(_ number: UInt32) -> UnsafeMutablePointer<CChar> {
    cString(display(of: number).map { String($0) } ?? "")
}

/// The network adapters up with an IPv4 address, loopback and link-local
/// ones left out, as JSON: the system's name with the BSD one, the address
/// and the prefix.
@_cdecl("hv_cast_adapters")
public func hvCastAdapters() -> UnsafeMutablePointer<CChar> {
    var shown: [String: String] = [:]
    for interface in (SCNetworkInterfaceCopyAll() as? [SCNetworkInterface]) ?? [] {
        if let bsd = SCNetworkInterfaceGetBSDName(interface) as String?,
           let name = SCNetworkInterfaceGetLocalizedDisplayName(interface) as String? {
            shown[bsd] = name
        }
    }
    var list: [[String: Any]] = []
    var first: UnsafeMutablePointer<ifaddrs>?
    guard getifaddrs(&first) == 0 else { return json(list) }
    defer { freeifaddrs(first) }
    var at = first
    while let entry = at?.pointee {
        at = entry.ifa_next
        let flags = Int32(entry.ifa_flags)
        guard flags & IFF_UP != 0, flags & IFF_RUNNING != 0, flags & IFF_LOOPBACK == 0,
              let address = entry.ifa_addr, address.pointee.sa_family == UInt8(AF_INET),
              let mask = entry.ifa_netmask else { continue }
        let ip = address.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { $0.pointee.sin_addr.s_addr }
        let bits = mask.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { $0.pointee.sin_addr.s_addr }
        // the bytes in network order
        let bytes = withUnsafeBytes(of: ip) { Array($0) }
        if bytes[0] == 169 && bytes[1] == 254 { continue }
        let bsd = String(cString: entry.ifa_name)
        list.append([
            "name": shown[bsd].map { "\($0) (\(bsd))" } ?? bsd,
            "address": bytes.map(String.init).joined(separator: "."),
            "prefix": bits.nonzeroBitCount,
        ])
    }
    return json(list)
}

// ---------- a broadcast ----------

/// How long ScreenCaptureKit is waited for, in seconds: a start waits for it
/// twice, within START_WITHIN of mod.rs, so that the reason is told.
let CAST_ANSWER_WITHIN = 4.0

struct CastConfig: Decodable {
    var scope: String
    var window: UInt32
    var monitor: String
    let width: Int
    let height: Int
    let fps: Int32
    /// The mean bits a second, and the most bytes in `burstWithin` seconds.
    let bitrate: Int
    let burst: Int
    let burstWithin: Double
    /// In seconds (KEY_EVERY, KEY_APART and SETTLE of mod.rs).
    let keyEvery: Double
    let keyApart: Double
    let settle: Double
}

/// The window numbers of the broadcast's own windows, left out of a display's capture.
var castHidden: [UInt32] = []

/// What `config` captures: its display without the broadcast's own windows
/// (and that display), or the app's window alone.
@available(macOS 13.0, *)
func castFilter(_ config: CastConfig) throws -> (SCContentFilter, SCDisplay?) {
    let content = try shareable(within: CAST_ANSWER_WITHIN)
    if config.scope == "display" {
        let id = UInt32(config.monitor) ?? display(of: config.window) ?? CGMainDisplayID()
        guard let display = content.displays.first(where: { $0.displayID == id }) else {
            throw castError("고른 모니터를 찾지 못했습니다. 모니터 연결을 확인하세요")
        }
        let hidden = content.windows.filter { castHidden.contains($0.windowID) }
        return (SCContentFilter(display: display, excludingWindows: hidden), display)
    }
    guard let window = content.windows.first(where: { $0.windowID == config.window }) else {
        throw castError("앱 창을 찾지 못했습니다. 창이 최소화되어 있으면 띄운 뒤 다시 하세요")
    }
    return (SCContentFilter(desktopIndependentWindow: window), nil)
}

@available(macOS 13.0, *)
final class Cast: NSObject, SCStreamOutput, SCStreamDelegate {
    var config: CastConfig
    let context: UnsafeMutableRawPointer?
    let video: HvVideo
    let want: HvWant
    let event: HvEvent
    let queue = DispatchQueue(label: "kr.hossam.lecturestudio.cast")
    let clock = CMClockGetHostTimeClock()
    let started: CMTime
    var stream: SCStream?
    var shownDisplay: SCDisplay?
    var session: VTCompressionSession?
    var remade = false
    var timer: DispatchSourceTimer?
    var latest: CVPixelBuffer?
    var black: CVPixelBuffer?
    var dark = false
    var changed = true
    var lastSent: CFAbsoluteTime?
    var lastKey: CFAbsoluteTime?
    /// When the picture last changed, and whether a viewer waits for a key frame.
    var lastChange: CFAbsoluteTime = 0
    var keyWanted = false

    init(_ config: CastConfig, _ context: UnsafeMutableRawPointer?, _ video: @escaping HvVideo, _ want: @escaping HvWant, _ event: @escaping HvEvent) throws {
        self.config = config
        self.context = context
        self.video = video
        self.want = want
        self.event = event
        started = CMClockGetTime(clock)
        super.init()
        black = blackPicture(config.width, config.height)
        try makeEncoder()
        try startStream()
        let timer = DispatchSource.makeTimerSource(queue: queue)
        timer.schedule(deadline: .now(), repeating: 1.0 / Double(config.fps), leeway: .milliseconds(1))
        timer.setEventHandler { [weak self] in self?.tick() }
        timer.resume()
        self.timer = timer
    }

    func tell(_ value: [String: Any]) {
        let text = json(value)
        event(context, text)
        free(text)
    }

    func filter() throws -> SCContentFilter {
        let (filter, display) = try castFilter(config)
        shownDisplay = display
        return filter
    }

    func startStream() throws {
        let settings = SCStreamConfiguration()
        settings.width = config.width
        settings.height = config.height
        settings.minimumFrameInterval = CMTime(value: 1, timescale: config.fps)
        settings.pixelFormat = kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange
        settings.colorMatrix = CGDisplayStream.yCbCrMatrix_ITU_R_709_2
        settings.showsCursor = true
        settings.queueDepth = 5
        settings.backgroundColor = CGColor.black
        if #available(macOS 14.0, *) {
            settings.preservesAspectRatio = true
            settings.scalesToFit = true
            settings.ignoreShadowsSingleWindow = true
        }
        let stream = SCStream(filter: try filter(), configuration: settings, delegate: self)
        try stream.addStreamOutput(self, type: .screen, sampleHandlerQueue: queue)
        try startCapture(stream, within: CAST_ANSWER_WITHIN)
        self.stream = stream
    }

    func stopStream() {
        guard let stream else { return }
        self.stream = nil
        stopCapture(stream, within: 2)
    }

    /// The broadcast's windows left out anew, after one of them opened.
    func hideAgain() {
        guard let stream, shownDisplay != nil, let filter = try? filter() else { return }
        stream.updateContentFilter(filter) { _ in }
    }

    func makeEncoder() throws {
        var made: VTCompressionSession?
        let status = VTCompressionSessionCreate(
            allocator: nil, width: Int32(config.width), height: Int32(config.height),
            codecType: kCMVideoCodecType_H264, encoderSpecification: nil, imageBufferAttributes: nil,
            compressedDataAllocator: nil, outputCallback: nil, refcon: nil, compressionSessionOut: &made)
        guard status == noErr, let made else { throw castError("화면 부호기를 만들지 못했습니다 (\(status))") }
        VTSessionSetProperty(made, key: kVTCompressionPropertyKey_RealTime, value: kCFBooleanTrue)
        if VTSessionSetProperty(made, key: kVTCompressionPropertyKey_ProfileLevel, value: kVTProfileLevel_H264_ConstrainedBaseline_AutoLevel) != noErr {
            // an encoder that knows only Baseline makes it constrained
            VTSessionSetProperty(made, key: kVTCompressionPropertyKey_ProfileLevel, value: kVTProfileLevel_H264_Baseline_AutoLevel)
        }
        VTSessionSetProperty(made, key: kVTCompressionPropertyKey_AllowFrameReordering, value: kCFBooleanFalse)
        VTSessionSetProperty(made, key: kVTCompressionPropertyKey_AverageBitRate, value: config.bitrate as CFNumber)
        VTSessionSetProperty(made, key: kVTCompressionPropertyKey_DataRateLimits, value: [config.burst as NSNumber, config.burstWithin as NSNumber] as CFArray)
        VTSessionSetProperty(made, key: kVTCompressionPropertyKey_MaxKeyFrameInterval, value: (Int(config.fps) * Int(config.keyEvery)) as CFNumber)
        VTSessionSetProperty(made, key: kVTCompressionPropertyKey_ExpectedFrameRate, value: config.fps as CFNumber)
        VTCompressionSessionPrepareToEncodeFrames(made)
        session = made
    }

    func dropEncoder() {
        guard let session else { return }
        self.session = nil
        VTCompressionSessionCompleteFrames(session, untilPresentationTimeStamp: .invalid)
        VTCompressionSessionInvalidate(session)
    }

    /// The encoder failed: made anew once, then the broadcast fails.
    func encoderFailed(_ status: OSStatus) {
        dropEncoder()
        if !remade {
            remade = true
            if (try? makeEncoder()) != nil {
                changed = true
                lastKey = nil
                return
            }
        }
        tell(["kind": "failed", "error": "화면 부호화가 멈췄습니다 (\(status))"])
    }

    func tick() {
        let now = CFAbsoluteTimeGetCurrent()
        if want(context) { keyWanted = true }
        if changed { lastChange = now }
        let key = lastKey.map { now - $0 >= (keyWanted ? config.keyApart : config.keyEvery) } ?? true
        let due = lastSent.map { now - $0 >= 1 } ?? true
        guard changed || key || due || now - lastChange < config.settle,
              let session, let picture = dark ? black : latest else { return }
        lastSent = now
        changed = false
        if key {
            lastKey = now
            keyWanted = false
        }
        let at = CMTimeSubtract(CMClockGetTime(clock), started)
        let options = key ? [kVTEncodeFrameOptionKey_ForceKeyFrame: kCFBooleanTrue] as CFDictionary : nil
        let status = VTCompressionSessionEncodeFrame(
            session, imageBuffer: picture, presentationTimeStamp: at,
            duration: CMTime(value: 1, timescale: config.fps), frameProperties: options, infoFlagsOut: nil
        ) { [weak self] status, _, sample in
            guard let self else { return }
            guard status == noErr, let sample else {
                self.queue.async { self.encoderFailed(status) }
                return
            }
            self.send(sample)
        }
        if status != noErr { encoderFailed(status) }
    }

    /// An encoded picture to the app as Annex B, SPS and PPS before a key frame.
    func send(_ sample: CMSampleBuffer) {
        let attachments = CMSampleBufferGetSampleAttachmentsArray(sample, createIfNecessary: false) as? [[CFString: Any]]
        let key = !((attachments?.first?[kCMSampleAttachmentKey_NotSync] as? Bool) ?? false)
        let startCode: [UInt8] = [0, 0, 0, 1]
        var out = Data()
        if key, let format = CMSampleBufferGetFormatDescription(sample) {
            var count = 0
            CMVideoFormatDescriptionGetH264ParameterSetAtIndex(format, parameterSetIndex: 0, parameterSetPointerOut: nil, parameterSetSizeOut: nil, parameterSetCountOut: &count, nalUnitHeaderLengthOut: nil)
            for i in 0..<count {
                var set: UnsafePointer<UInt8>?
                var size = 0
                if CMVideoFormatDescriptionGetH264ParameterSetAtIndex(format, parameterSetIndex: i, parameterSetPointerOut: &set, parameterSetSizeOut: &size, parameterSetCountOut: nil, nalUnitHeaderLengthOut: nil) == noErr, let set {
                    out.append(contentsOf: startCode)
                    out.append(set, count: size)
                }
            }
        }
        guard let block = CMSampleBufferGetDataBuffer(sample) else { return }
        var length = 0
        var pointer: UnsafeMutablePointer<CChar>?
        guard CMBlockBufferGetDataPointer(block, atOffset: 0, lengthAtOffsetOut: nil, totalLengthOut: &length, dataPointerOut: &pointer) == noErr,
              let pointer else { return }
        // the NAL units with their 4-byte lengths before them (AVCC), each after a start code
        pointer.withMemoryRebound(to: UInt8.self, capacity: length) { bytes in
            var at = 0
            while at + 4 <= length {
                let size = Int(bytes[at]) << 24 | Int(bytes[at + 1]) << 16 | Int(bytes[at + 2]) << 8 | Int(bytes[at + 3])
                at += 4
                guard size > 0, at + size <= length else { break }
                out.append(contentsOf: startCode)
                out.append(bytes + at, count: size)
                at += size
            }
        }
        out.withUnsafeBytes { video(context, $0.bindMemory(to: UInt8.self).baseAddress, out.count, key) }
    }

    func retarget(_ target: CastConfig) -> String? {
        queue.sync {
            stopStream()
            config.scope = target.scope
            config.window = target.window
            config.monitor = target.monitor
            latest = nil
            changed = true
            do {
                try startStream()
                return nil
            } catch {
                return error.localizedDescription
            }
        }
    }

    func stop() {
        timer?.cancel()
        timer = nil
        stopStream()
        queue.sync { dropEncoder() }
    }

    // SCStreamOutput
    func stream(_ stream: SCStream, didOutputSampleBuffer sample: CMSampleBuffer, of type: SCStreamOutputType) {
        guard type == .screen, stream === self.stream,
              let infos = CMSampleBufferGetSampleAttachmentsArray(sample, createIfNecessary: false) as? [[SCStreamFrameInfo: Any]],
              let status = infos.first?[.status] as? Int, SCFrameStatus(rawValue: status) == .complete,
              let picture = CMSampleBufferGetImageBuffer(sample) else { return }
        latest = picture
        changed = true
    }

    // SCStreamDelegate: the window or the display went away; black until another is picked
    func stream(_ stream: SCStream, didStopWithError error: Error) {
        queue.async {
            guard stream === self.stream else { return }
            self.stream = nil
            self.tell(["kind": "lost"])
        }
    }
}

/// A black NV12 picture of `width`×`height`.
func blackPicture(_ width: Int, _ height: Int) -> CVPixelBuffer? {
    var made: CVPixelBuffer?
    guard CVPixelBufferCreate(nil, width, height, kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange, nil, &made) == kCVReturnSuccess,
          let picture = made else { return nil }
    CVPixelBufferLockBaseAddress(picture, [])
    for (plane, value) in [(0, Int32(16)), (1, Int32(128))] {
        if let base = CVPixelBufferGetBaseAddressOfPlane(picture, plane) {
            memset(base, value, CVPixelBufferGetBytesPerRowOfPlane(picture, plane) * CVPixelBufferGetHeightOfPlane(picture, plane))
        }
    }
    CVPixelBufferUnlockBaseAddress(picture, [])
    return picture
}

var castNow: NSObject?

/// Starts a broadcast's capture and encoder of `config` (JSON of CastConfig); nil, or the error.
@_cdecl("hv_cast_start")
public func hvCastStart(_ config: UnsafePointer<CChar>, _ context: UnsafeMutableRawPointer?, _ video: @escaping HvVideo, _ want: @escaping HvWant, _ event: @escaping HvEvent) -> UnsafeMutablePointer<CChar>? {
    guard #available(macOS 13.0, *) else { return cString("macOS 13 이상에서 방송할 수 있습니다") }
    hvCastStop()
    do {
        let parsed = try JSONDecoder().decode(CastConfig.self, from: Data(String(cString: config).utf8))
        castNow = try Cast(parsed, context, video, want, event)
        return nil
    } catch {
        return cString(error.localizedDescription)
    }
}

@_cdecl("hv_cast_black")
public func hvCastBlack(_ on: Bool) {
    guard #available(macOS 13.0, *), let cast = castNow as? Cast else { return }
    cast.queue.async {
        cast.dark = on
        cast.changed = true
    }
}

/// Captures what `config` says from now on; nil, or the error.
@_cdecl("hv_cast_retarget")
public func hvCastRetarget(_ config: UnsafePointer<CChar>) -> UnsafeMutablePointer<CChar>? {
    guard #available(macOS 13.0, *), let cast = castNow as? Cast else { return cString("방송하고 있지 않습니다") }
    do {
        let parsed = try JSONDecoder().decode(CastConfig.self, from: Data(String(cString: config).utf8))
        return cast.retarget(parsed).map(cString)
    } catch {
        return cString(error.localizedDescription)
    }
}

/// Leaves window `number` out of a display's capture, now and from now on.
@_cdecl("hv_cast_exclude")
public func hvCastExclude(_ number: UInt32) {
    guard #available(macOS 13.0, *) else { return }
    if let cast = castNow as? Cast {
        cast.queue.async {
            castHidden.append(number)
            cast.hideAgain()
        }
    } else {
        castHidden.append(number)
    }
}

/// The start's small picture of what `config` would broadcast, drawn in its
/// shape with black around it into `out`, RGBA of `width`×`height`; nil, or
/// why there is none. It asks for no permission: the start asks for 화면 기록.
@_cdecl("hv_cast_preview")
public func hvCastPreview(_ config: UnsafePointer<CChar>, _ out: UnsafeMutablePointer<UInt8>, _ width: Int, _ height: Int) -> UnsafeMutablePointer<CChar>? {
    guard #available(macOS 14.0, *) else { return cString("macOS 14부터 미리보기를 보여 줍니다") }
    guard CGPreflightScreenCaptureAccess() else { return cString("화면 기록 권한을 주면 미리보기를 보여 줍니다") }
    do {
        let parsed = try JSONDecoder().decode(CastConfig.self, from: Data(String(cString: config).utf8))
        let settings = SCStreamConfiguration()
        settings.width = width
        settings.height = height
        settings.scalesToFit = true
        settings.preservesAspectRatio = true
        settings.ignoreShadowsSingleWindow = true
        settings.backgroundColor = CGColor.black
        let answer = Answer<CGImage>()
        SCScreenshotManager.captureImage(contentFilter: try castFilter(parsed).0, configuration: settings) { taken, error in
            answer.give(taken, error, castError("화면을 받지 못했습니다"))
        }
        let image = try answer.wait(CAST_ANSWER_WITHIN)
        guard let context = CGContext(data: out, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                                      space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else {
            throw castError("미리보기를 그리지 못했습니다")
        }
        context.setFillColor(CGColor.black)
        context.fill(CGRect(x: 0, y: 0, width: width, height: height))
        let scale = min(Double(width) / Double(image.width), Double(height) / Double(image.height))
        let (w, h) = (Double(image.width) * scale, Double(image.height) * scale)
        context.draw(image, in: CGRect(x: (Double(width) - w) / 2, y: (Double(height) - h) / 2, width: w, height: h))
        return nil
    } catch {
        return cString(error.localizedDescription)
    }
}

/// Ends the broadcast's capture and encoder; nothing is called back after it.
@_cdecl("hv_cast_stop")
public func hvCastStop() {
    guard #available(macOS 13.0, *), let cast = castNow as? Cast else { return }
    castNow = nil
    cast.stop()
}

// ---------- the microphone ----------

var castMic: Meter?

/// Opens the default microphone for the broadcast; nil, or the error.
@_cdecl("hv_cast_mic_start")
public func hvCastMicStart(_ context: UnsafeMutableRawPointer?, _ audio: @escaping HvAudio) -> UnsafeMutablePointer<CChar>? {
    hvCastMicStop()
    guard AVCaptureDevice.authorizationStatus(for: .audio) == .authorized else {
        return cString("마이크 권한이 없습니다")
    }
    do {
        castMic = try Meter("", context, audio)
        return nil
    } catch {
        castMic = nil
        return cString(error.localizedDescription)
    }
}

@_cdecl("hv_cast_mic_stop")
public func hvCastMicStop() {
    castMic?.close()
    castMic = nil
}
