import Foundation
import AVFAudio
import CryptoKit
import AudioToolbox

/// Owns fixed source memory until its engine/node are stopped and detached.
/// Only the C render thread mutates DSP state; parameters are lock-free atomics.
final class PreparedSource: @unchecked Sendable {
    enum Failure: Error { case invalidAsset, invalidPCM, allocation }
    let sound: Sound
    private let state: OpaquePointer
    private let pcm: AVAudioPCMBuffer?

    init(sound: Sound) throws {
        self.sound = sound
        var decoded: AVAudioPCMBuffer?
        var samples: UnsafePointer<Int16>?
        if let spec = sound.recording {
            guard let url = Bundle.main.url(forResource: spec.name, withExtension: "flac"),
                  let count = try url.resourceValues(forKeys: [.fileSizeKey]).fileSize,
                  count == spec.bytes else { throw Failure.invalidAsset }
            let bytes = try Data(contentsOf: url, options: [.mappedIfSafe])
            guard bytes.count == spec.bytes, Self.hash(bytes) == spec.fileHash else { throw Failure.invalidAsset }
            let file = try AVAudioFile(forReading: url, commonFormat: .pcmFormatInt16, interleaved: true)
            let format = file.processingFormat
            guard format.sampleRate == 48_000, format.channelCount == 2, format.isInterleaved,
                  format.commonFormat == .pcmFormatInt16, file.length == AVAudioFramePosition(spec.frames),
                  let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(spec.frames)) else { throw Failure.invalidPCM }
            try file.read(into: buffer, frameCount: AVAudioFrameCount(spec.frames))
            guard buffer.frameLength == AVAudioFrameCount(spec.frames), let ptr = buffer.int16ChannelData?[0] else { throw Failure.invalidPCM }
            let n = spec.frames * 4
            guard buffer.audioBufferList.pointee.mNumberBuffers == 1,
                  buffer.audioBufferList.pointee.mBuffers.mDataByteSize == UInt32(n) else { throw Failure.invalidPCM }
            // Both currently supported iPhone and iOS Simulator architectures are little-endian.
            // The selected full decoded buffer is bounded by the known exact 46,080,000 bytes.
            let raw = Data(bytesNoCopy: UnsafeMutableRawPointer(ptr), count: n, deallocator: .none)
            guard Self.hash(raw) == spec.pcmHash else { throw Failure.invalidPCM }
            decoded = buffer; samples = UnsafePointer(ptr)
        }
        pcm = decoded
        guard let result = ambient_create(sound.dsp, UInt64.random(in: 1...UInt64.max), samples, sound.recording?.frames ?? 0) else { throw Failure.allocation }
        state = result
        ambient_warm(state)
    }
    deinit { ambient_destroy(state) }
    func configure(volume: Double, bass: Double) { ambient_configure(state, Float(volume), Float(bass)) }
    func makeNode(format: AVAudioFormat) -> AVAudioSourceNode {
        // The callback is nonisolated and holds this source alive. No file IO,
        // arrays, escaping main-actor calls or lock-taking in the render loop.
        AVAudioSourceNode(format: format) { [self] _, _, frameCount, audioBufferList in
            let buffers = UnsafeMutableAudioBufferListPointer(audioBufferList)
            guard frameCount <= 1_048_576, buffers.count == 2, buffers[0].mNumberChannels == 1, buffers[1].mNumberChannels == 1,
                  buffers[0].mDataByteSize >= frameCount * 4, buffers[1].mDataByteSize >= frameCount * 4,
                  let left = buffers[0].mData?.assumingMemoryBound(to: Float.self),
                  let right = buffers[1].mData?.assumingMemoryBound(to: Float.self) else { return kAudio_ParamError }
            ambient_render(state, left, right, Int(frameCount)); return noErr
        }
    }
    private static func hash(_ bytes: Data) -> String { SHA256.hash(data: bytes).map { String(format: "%02x", $0) }.joined() }
}
