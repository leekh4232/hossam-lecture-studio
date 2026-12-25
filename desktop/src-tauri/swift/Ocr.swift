// The text in a picture of the window for the app's MCP (DESIGN 「AI 연결(MCP)」
// 그림 속 글자), read by the system's own text recognition (Vision), on this
// Mac only. Built with Recorder.swift (build.rs), whose json() and
// hv_rec_free it shares. Rust calls it from a thread of the MCP server.

import Foundation
import ImageIO
import Vision

/// The text of the PNG `bytes`: {"pieces": [{x, y, w, h, text}]}, each a run
/// of text on one line, in the picture's pixels from its top left; or {"error"}.
@_cdecl("hv_ocr")
public func hvOcr(_ bytes: UnsafePointer<UInt8>, _ count: Int) -> UnsafeMutablePointer<CChar> {
    let data = Data(bytes: bytes, count: count)
    guard let source = CGImageSourceCreateWithData(data as CFData, nil),
          let image = CGImageSourceCreateImageAtIndex(source, 0, nil)
    else { return json(["error": "그림을 읽지 못했습니다"]) }
    let request = VNRecognizeTextRequest()
    request.recognitionLevel = .accurate
    // code is not words of a language: no correction of its names and symbols
    request.usesLanguageCorrection = false
    if #available(macOS 13.0, *) {
        // Korean from the third revision on, the comments of code included
        request.revision = VNRecognizeTextRequestRevision3
        request.recognitionLanguages = ["ko-KR", "en-US"]
    }
    do {
        try VNImageRequestHandler(cgImage: image, options: [:]).perform([request])
    } catch {
        return json(["error": error.localizedDescription])
    }
    let (width, height) = (Double(image.width), Double(image.height))
    let pieces: [[String: Any]] = (request.results ?? []).compactMap { found in
        guard let text = found.topCandidates(1).first?.string else { return nil }
        // Vision's box is of 0 to 1 from the bottom left
        let box = found.boundingBox
        return [
            "x": Double(box.minX) * width,
            "y": Double(1 - box.maxY) * height,
            "w": Double(box.width) * width,
            "h": Double(box.height) * height,
            "text": text,
        ]
    }
    return json(["pieces": pieces])
}
