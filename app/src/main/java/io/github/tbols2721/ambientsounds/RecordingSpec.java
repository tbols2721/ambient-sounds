package io.github.tbols2721.ambientsounds;

/** Only these two immutable, licensed APK assets may enter the recorded-source path. */
enum RecordingSpec {
    CABIN_737(Ambience.Sound.AIRCRAFT, "aircraft-737", 210, 8_930_910,
            "813f468b649a0546bda05c1c5579a475e907c265b2c8efa1f1bffe8beb8bc53a",
            "173e605685bb36d3a4de3be06f1a5b2f4b6e4408203cfc1c2a3308c9d9d88f34"),
    CABIN_A320(Ambience.Sound.AIRCRAFT_A320, "aircraft-a320", 240, 9_516_099,
            "8bcf981973da506579a1129649d2bbdd0db8163b73744fe3ca46f0a21b0949c3",
            "ffd2ffeeec4e2a3c4850b3504b6c2182d58554f8e4e985f62adc3f0684dbdd79");

    final Ambience.Sound sound;
    final String filename, assetHash, pcmHash;
    final int seconds, assetBytes, pcmBytes;
    RecordingSpec(Ambience.Sound sound, String filename, int seconds, int assetBytes, String assetHash, String pcmHash) {
        this.sound = sound; this.filename = filename; this.seconds = seconds; this.assetBytes = assetBytes;
        this.assetHash = assetHash; this.pcmHash = pcmHash;
        pcmBytes = seconds * Ambience.SAMPLE_RATE * 4;
    }
    static RecordingSpec forSound(Ambience.Sound sound) {
        for (RecordingSpec spec : values()) if (spec.sound == sound) return spec;
        throw new IllegalArgumentException("not a recorded sound");
    }
    String assetPath() { return "audio/" + filename + ".flac"; }
    String cacheName() { return filename + "-" + pcmHash + ".pcm"; }
    String partialName() { return filename + ".partial"; }
}
