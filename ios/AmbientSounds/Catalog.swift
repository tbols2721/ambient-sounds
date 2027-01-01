import Foundation

enum Sound: String, CaseIterable, Identifiable, Sendable {
    case aircraft = "AIRCRAFT", train = "TRAIN", white = "WHITE", pink = "PINK", brown = "BROWN", a320 = "AIRCRAFT_A320", smooth = "TRAIN_SMOOTH"
    var id: String { rawValue }
    var title: String { switch self { case .aircraft: return "737 cabin"; case .train: return "Deep rail"; case .white: return "White noise"; case .pink: return "Pink noise"; case .brown: return "Brown noise"; case .a320: return "A320 cabin"; case .smooth: return "Smooth rail" } }
    var dsp: Int32 { switch self { case .aircraft: return 0; case .train: return 1; case .white: return 2; case .pink: return 3; case .brown: return 4; case .a320: return 5; case .smooth: return 6 } }
    var detail: String { switch self { case .aircraft: return "Recorded · 3m 30s loop"; case .a320: return "Recorded · 4m loop"; default: return "Generated · continuous" } }
    var recording: Recording? { switch self {
    case .aircraft: return .init(name:"aircraft-737", bytes:8_930_910, frames:10_080_000, fileHash:"813f468b649a0546bda05c1c5579a475e907c265b2c8efa1f1bffe8beb8bc53a", pcmHash:"173e605685bb36d3a4de3be06f1a5b2f4b6e4408203cfc1c2a3308c9d9d88f34")
    case .a320: return .init(name:"aircraft-a320", bytes:9_516_099, frames:11_520_000, fileHash:"8bcf981973da506579a1129649d2bbdd0db8163b73744fe3ca46f0a21b0949c3", pcmHash:"ffd2ffeeec4e2a3c4850b3504b6c2182d58554f8e4e985f62adc3f0684dbdd79")
    default: return nil } }
    struct Recording: Sendable { let name: String; let bytes: Int; let frames: Int; let fileHash: String; let pcmHash: String }
}

enum SoundCategory: String, CaseIterable, Identifiable {
    case train = "Train", aircraft = "Aircraft", noise = "Noise"
    var id: String { rawValue }
    var icon: String { switch self { case .train: return "train.side.front.car"; case .aircraft: return "airplane"; case .noise: return "waveform" } }
    var sounds: [Sound] { switch self { case .train: return [.train,.smooth]; case .aircraft: return [.aircraft,.a320]; case .noise: return [.white,.pink,.brown] } }
}
