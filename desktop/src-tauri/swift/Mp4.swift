// What the MP4s of macOS have alike, the recording's (Recorder.swift) and a
// lecture's (Lesson.swift): H.264 in BT.709, AAC-LC, and the mixed sound as
// AVAssetWriter takes it.

import AVFoundation
import CoreMedia
import VideoToolbox

/// The writer of the MP4 at `path`. Its index comes after the samples and
/// mp4.rs moves it: asked to put it first (`shouldOptimizeForNetworkUse`),
/// macOS 27 writes to a hidden copy beside the file and leaves it there.
func mp4Writer(_ path: String) throws -> AVAssetWriter {
    try AVAssetWriter(outputURL: URL(fileURLWithPath: path), fileType: .mp4)
}

/// H.264 High with a key frame every two seconds: a lecture's screen changes
/// little, and a key frame of it costs as much as many frames that follow it.
func videoSettings(_ writer: AVAssetWriter, _ width: Int, _ height: Int, _ fps: Int32, _ bitrate: Int) -> [String: Any] {
    let keyEvery = Int(fps) * 2
    var compression: [String: Any] = [
        AVVideoAverageBitRateKey: bitrate,
        AVVideoProfileLevelKey: AVVideoProfileLevelH264HighAutoLevel,
        AVVideoH264EntropyModeKey: AVVideoH264EntropyModeCABAC,
        AVVideoMaxKeyFrameIntervalKey: keyEvery,
        AVVideoMaxKeyFrameIntervalDurationKey: Double(keyEvery) / Double(fps),
        AVVideoAllowFrameReorderingKey: true,
        AVVideoExpectedSourceFrameRateKey: fps,
        kVTCompressionPropertyKey_AllowOpenGOP as String: false,
    ]
    func video(_ compression: [String: Any]) -> [String: Any] {
        [
            AVVideoCodecKey: AVVideoCodecType.h264,
            AVVideoWidthKey: width,
            AVVideoHeightKey: height,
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
    return video(compression)
}

/// AAC-LC, 48 kHz stereo (quality.rs AUDIO_BITRATE).
func soundSettings(_ bitrate: Int) -> [String: Any] {
    [
        AVFormatIDKey: kAudioFormatMPEG4AAC,
        AVSampleRateKey: RATE,
        AVNumberOfChannelsKey: 2,
        AVEncoderBitRateKey: bitrate,
    ]
}

/// The mixed sound: 32-bit float, stereo interleaved.
func mixFormat() -> CMAudioFormatDescription? {
    var asbd = AudioStreamBasicDescription(
        mSampleRate: Float64(RATE), mFormatID: kAudioFormatLinearPCM,
        mFormatFlags: kAudioFormatFlagIsFloat | kAudioFormatFlagIsPacked,
        mBytesPerPacket: 8, mFramesPerPacket: 1, mBytesPerFrame: 8,
        mChannelsPerFrame: 2, mBitsPerChannel: 32, mReserved: 0)
    var format: CMAudioFormatDescription?
    CMAudioFormatDescriptionCreate(allocator: nil, asbd: &asbd, layoutSize: 0, layout: nil, magicCookieSize: 0, magicCookie: nil, extensions: nil, formatDescriptionOut: &format)
    return format
}

/// `frames` of the mixed sound from frame `pos`, copied.
func mixSample(_ samples: UnsafePointer<Float>, _ frames: Int, _ pos: Int64, _ format: CMAudioFormatDescription) -> CMSampleBuffer? {
    let bytes = frames * 8
    var block: CMBlockBuffer?
    guard CMBlockBufferCreateWithMemoryBlock(allocator: nil, memoryBlock: nil, blockLength: bytes, blockAllocator: nil, customBlockSource: nil, offsetToData: 0, dataLength: bytes, flags: kCMBlockBufferAssureMemoryNowFlag, blockBufferOut: &block) == noErr, let block,
          CMBlockBufferReplaceDataBytes(with: samples, blockBuffer: block, offsetIntoDestination: 0, dataLength: bytes) == noErr else { return nil }
    var sample: CMSampleBuffer?
    CMAudioSampleBufferCreateReadyWithPacketDescriptions(allocator: nil, dataBuffer: block, formatDescription: format, sampleCount: frames, presentationTimeStamp: CMTime(value: pos, timescale: RATE), packetDescriptions: nil, sampleBufferOut: &sample)
    return sample
}
