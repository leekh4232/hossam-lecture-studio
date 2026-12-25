// The MP4 of a lecture file on macOS (src/lesson/mac.rs): its frames, drawn by
// the page, and its sound, written as fast as the encoder takes them and not
// by a clock. Everything of a file happens on the thread of the app that
// writes it; only finishing waits for AVAssetWriter's own.

import AVFoundation
import CoreMedia
import CoreVideo
import Foundation

/// The frames that may wait for the encoder, before the page waits for it.
private let MOST_WAITING = 60
/// How long the encoder may take none, in seconds, before it counts as stuck.
private let STUCK = 30.0

private func fault(_ text: String) -> NSError {
    NSError(domain: "hv", code: 5, userInfo: [NSLocalizedDescriptionKey: text])
}

private final class LessonFile {
    let writer: AVAssetWriter
    let videoIn: AVAssetWriterInput
    let audioIn: AVAssetWriterInput
    let adaptor: AVAssetWriterInputPixelBufferAdaptor
    let format: CMAudioFormatDescription
    let fps: Int32
    /// The picture of the last frame, written again while nothing changes.
    var picture: CVPixelBuffer?
    var frames: Int64 = 0
    var samples: Int64 = 0
    /// What the inputs have not taken yet. Each takes only so much ahead of the
    /// other, so neither may be waited for alone: both would then wait for ever.
    var pictures: [(CVPixelBuffer, Int64)] = []
    var sounds: [CMSampleBuffer] = []
    /// Keeps the Mac awake, and the app from being slowed down while its window is out of sight.
    let activity = ProcessInfo.processInfo.beginActivity(options: .userInitiated, reason: "lecture video")

    init(_ path: String, _ width: Int, _ height: Int, _ fps: Int32, _ videoBitrate: Int, _ audioBitrate: Int) throws {
        guard let format = mixFormat() else { throw fault("소리의 형식을 만들지 못했습니다") }
        self.format = format
        self.fps = fps
        writer = try AVAssetWriter(outputURL: URL(fileURLWithPath: path), fileType: .mp4)
        writer.shouldOptimizeForNetworkUse = true
        videoIn = AVAssetWriterInput(mediaType: .video, outputSettings: videoSettings(writer, width, height, fps, videoBitrate))
        audioIn = AVAssetWriterInput(mediaType: .audio, outputSettings: soundSettings(audioBitrate))
        adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: videoIn, sourcePixelBufferAttributes: [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange,
            kCVPixelBufferWidthKey as String: width,
            kCVPixelBufferHeightKey as String: height,
        ])
        guard writer.canAdd(videoIn), writer.canAdd(audioIn) else { throw fault("영상 파일을 만들 수 없습니다") }
        writer.add(videoIn)
        writer.add(audioIn)
        guard writer.startWriting() else { throw writer.error ?? fault("영상 파일을 시작하지 못했습니다") }
        writer.startSession(atSourceTime: .zero)
    }

    deinit { ProcessInfo.processInfo.endActivity(activity) }

    /// Gives both inputs what they take now, until at most `most` frames wait and, for none, no sound either.
    private func pump(_ most: Int) throws {
        var since = Date()
        var ended: [AVAssetWriterInput] = []
        func end(_ input: AVAssetWriterInput) {
            if !ended.contains(input) { input.markAsFinished() }
            ended.append(input)
        }
        while true {
            var gave = false
            while let (picture, frame) = pictures.first, videoIn.isReadyForMoreMediaData {
                guard adaptor.append(picture, withPresentationTime: CMTime(value: frame, timescale: fps)) else { throw writer.error ?? fault("그림을 쓰지 못했습니다") }
                pictures.removeFirst()
                gave = true
            }
            while let sound = sounds.first, audioIn.isReadyForMoreMediaData {
                guard audioIn.append(sound) else { throw writer.error ?? fault("소리를 쓰지 못했습니다") }
                sounds.removeFirst()
                gave = true
            }
            if most == 0 {
                // the one that ended no longer holds the other back
                if pictures.isEmpty { end(videoIn) }
                if sounds.isEmpty { end(audioIn) }
                if pictures.isEmpty && sounds.isEmpty { return }
            } else if pictures.count <= most {
                return
            }
            guard writer.status == .writing else { throw writer.error ?? fault("영상 압축이 멈췄습니다") }
            if gave { since = Date() }
            guard Date().timeIntervalSince(since) < STUCK else { throw fault("영상 압축기가 답하지 않습니다") }
            usleep(500)
        }
    }

    func sound(_ values: UnsafePointer<Float>, _ count: Int) throws {
        guard let sample = mixSample(values, count, samples, format) else { throw fault("소리를 만들지 못했습니다") }
        sounds.append(sample)
        samples += Int64(count)
        try pump(MOST_WAITING)
    }

    /// The next frame: `nv12`, or for none the last one again.
    func frame(_ nv12: UnsafePointer<UInt8>?) throws {
        if let nv12 {
            guard let pool = adaptor.pixelBufferPool else { throw fault("그림을 담을 곳이 없습니다") }
            var buffer: CVPixelBuffer?
            CVPixelBufferPoolCreatePixelBuffer(nil, pool, &buffer)
            guard let buffer else { throw fault("그림을 담을 메모리가 없습니다") }
            CVPixelBufferLockBaseAddress(buffer, [])
            var from = nv12
            for plane in 0..<2 {
                guard let to = CVPixelBufferGetBaseAddressOfPlane(buffer, plane) else { continue }
                let (rows, stride) = (CVPixelBufferGetHeightOfPlane(buffer, plane), CVPixelBufferGetBytesPerRowOfPlane(buffer, plane))
                // the chroma's row holds a pair for every two pixels
                let row = CVPixelBufferGetWidth(buffer)
                for y in 0..<rows { memcpy(to + y * stride, from + y * row, row) }
                from += rows * row
            }
            CVPixelBufferUnlockBaseAddress(buffer, [])
            picture = buffer
        }
        guard let picture else { throw fault("첫 그림이 없습니다") }
        pictures.append((picture, frames))
        frames += 1
        try pump(MOST_WAITING)
    }

    func finish() throws {
        try pump(0)
        writer.endSession(atSourceTime: CMTime(value: frames, timescale: fps))
        let done = DispatchSemaphore(value: 0)
        writer.finishWriting { done.signal() }
        done.wait()
        guard writer.status == .completed else { throw writer.error ?? fault("영상 파일을 닫지 못했습니다") }
    }
}

/// Does `act`; what went wrong, or nil.
private func told(_ act: () throws -> Void) -> UnsafeMutablePointer<CChar>? {
    do {
        try autoreleasepool { try act() }
        return nil
    } catch {
        return cString(error.localizedDescription)
    }
}

private func file(_ handle: UnsafeMutableRawPointer) -> LessonFile {
    Unmanaged<LessonFile>.fromOpaque(handle).takeUnretainedValue()
}

@_cdecl("hv_lesson_open")
public func hvLessonOpen(_ path: UnsafePointer<CChar>, _ width: Int32, _ height: Int32, _ fps: Int32, _ videoBitrate: Int32, _ audioBitrate: Int32, _ handle: UnsafeMutablePointer<UnsafeMutableRawPointer?>) -> UnsafeMutablePointer<CChar>? {
    told {
        let file = try LessonFile(String(cString: path), Int(width), Int(height), fps, Int(videoBitrate), Int(audioBitrate))
        handle.pointee = Unmanaged.passRetained(file).toOpaque()
    }
}

@_cdecl("hv_lesson_sound")
public func hvLessonSound(_ handle: UnsafeMutableRawPointer, _ samples: UnsafePointer<Float>, _ frames: Int32) -> UnsafeMutablePointer<CChar>? {
    told { try file(handle).sound(samples, Int(frames)) }
}

@_cdecl("hv_lesson_frame")
public func hvLessonFrame(_ handle: UnsafeMutableRawPointer, _ nv12: UnsafePointer<UInt8>?) -> UnsafeMutablePointer<CChar>? {
    told { try file(handle).frame(nv12) }
}

@_cdecl("hv_lesson_finish")
public func hvLessonFinish(_ handle: UnsafeMutableRawPointer) -> UnsafeMutablePointer<CChar>? {
    told { try file(handle).finish() }
}

/// Lets go of the file, given up when it was not finished.
@_cdecl("hv_lesson_close")
public func hvLessonClose(_ handle: UnsafeMutableRawPointer) {
    let file = Unmanaged<LessonFile>.fromOpaque(handle).takeRetainedValue()
    if file.writer.status == .writing { file.writer.cancelWriting() }
}
