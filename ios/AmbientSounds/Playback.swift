import SwiftUI
import AVFAudio
import MediaPlayer

@MainActor final class Playback: ObservableObject {
    @Published private(set) var selected: Sound
    @Published private(set) var favorite: Sound?
    @Published private(set) var playing = false
    @Published private(set) var preparing = false
    @Published private(set) var status = "Ready"
    @Published private(set) var remaining = 0
    @Published var volume: Double { didSet { defaults.set(volume,forKey:"volume"); configure() } }
    @Published var bass: Double { didSet { defaults.set(bass,forKey:"bass"); configure() } }
    @Published var minutes: Int { didSet { defaults.set(minutes,forKey:"minutes"); if playing { resetTimer() } } }
    @Published var mix: Bool { didSet { defaults.set(mix,forKey:"mix") } }
    private let defaults: UserDefaults
    private var activeSource: PreparedSource?
    private var engine: AVAudioEngine?
    private var node: AVAudioSourceNode?
    private var engineObservation: NSObjectProtocol?
    private var engineObservationToken: UUID?
    private var generation: UInt64 = 0
    private var deadline: TimeInterval?
    private var timer: Timer?
    private var observations: [NSObjectProtocol] = []
    private var mediaTargets: [(MPRemoteCommand, Any)] = []
    private let session = AVAudioSession.sharedInstance()

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        selected = Sound(rawValue: defaults.string(forKey:"sound") ?? "") ?? .aircraft
        favorite = Sound(rawValue: defaults.string(forKey:"favorite") ?? "")
        let v = defaults.object(forKey:"volume") as? Double ?? 0.25
        let b = defaults.object(forKey:"bass") as? Double ?? 1.5
        volume = v.isFinite ? min(1,max(0,v)) : 0.25; bass = b.isFinite ? min(4,max(0,b)) : 1.5
        let m = defaults.integer(forKey:"minutes"); minutes = [0,15,30,60,120].contains(m) ? m : 0
        mix = defaults.bool(forKey:"mix")
        observeSession(); configureMedia()
    }
    func select(_ sound: Sound) {
        guard !preparing, sound != selected else { return }
        if playing { prepare(sound) } else { store(sound) }
    }
    func toggleFavorite() {
        favorite = favorite == selected ? nil : selected
        if let favorite { defaults.set(favorite.rawValue,forKey:"favorite") } else { defaults.removeObject(forKey:"favorite") }
    }
    func togglePlayback() { if playing || preparing { stop() } else { prepare(selected) } }
    private func store(_ sound: Sound) { selected = sound; defaults.set(sound.rawValue,forKey:"sound") }
    private func configure() { activeSource?.configure(volume:volume,bass:bass) }
    private func prepare(_ sound: Sound) {
        guard !preparing else { return }
        preparing = true; generation &+= 1; let token = generation
        status = "Preparing sound…"
        Task { [weak self] in
            // At most one preparation task, even if Stop is tapped during it.
            let result = await Task.detached(priority: .userInitiated) { Result { try PreparedSource(sound:sound) } }.value
            guard let self else { return }
            self.preparing = false
            guard self.generation == token else { return }
            switch result {
            case .failure: self.status = self.playing ? "Sound unavailable. Previous sound playing." : "Sound unavailable. Try again."
            case .success(let source): self.start(source)
            }
        }
    }
    private func start(_ source: PreparedSource) {
        // The previous source is retained while preparation runs. Engine
        // transition itself is a restart, not Android's equal-power crossfade.
        let hadPlayback = playing
        do {
            if !hadPlayback { try session.setCategory(.playback, mode:.default, options: mix ? [.mixWithOthers] : []); try session.setActive(true) }
            guard let format = AVAudioFormat(commonFormat:.pcmFormatFloat32,sampleRate:48_000,channels:2,interleaved:false) else { throw PreparedSource.Failure.allocation }
            tearDownEngine()
            let newEngine = AVAudioEngine(), newNode = source.makeNode(format:format)
            newEngine.attach(newNode); newEngine.connect(newNode,to:newEngine.mainMixerNode,format:format)
            engine = newEngine; node = newNode; activeSource = source; configure(); newEngine.prepare(); try newEngine.start()
            store(source.sound); playing = true; status = "Playing"
            let token=observeEngine(newEngine)
            // A configuration change can happen during engine startup before
            // registration. Never publish a stopped engine as playing.
            guard newEngine.isRunning else { engineChanged(identity:ObjectIdentifier(newEngine),token:token); return }
            if !hadPlayback { resetTimer() }
            publishMedia()
        } catch { stop(reason:"Sound unavailable. Try again.") }
    }
    private func observeEngine(_ observed: AVAudioEngine) -> UUID {
        let identity = ObjectIdentifier(observed), token = UUID()
        engineObservationToken = token
        engineObservation = NotificationCenter.default.addObserver(forName:.AVAudioEngineConfigurationChange,object:observed,queue:nil) { [weak self] _ in
            // Capture only Sendable immutable identity values across queues.
            // The main actor resolves its own current engine, avoiding both
            // stale pointers and a synchronous AVAudioEngine callback teardown.
            Task { @MainActor [weak self] in self?.engineChanged(identity:identity,token:token) }
        }
        return token
    }
    private func engineChanged(identity:ObjectIdentifier,token:UUID) {
        guard let current=engine, EngineChangePolicy.shouldStop(observed:identity,current:ObjectIdentifier(current),observedToken:token,currentToken:engineObservationToken,playing:playing,running:current.isRunning) else { return }
        stop(reason:"Audio configuration changed. Tap Play to resume.")
    }
    private func tearDownEngine() {
        if let engineObservation { NotificationCenter.default.removeObserver(engineObservation) }; engineObservation = nil; engineObservationToken = nil
        // Retire this engine's identity before intentional stop, so any
        // previously enqueued notification cannot stop a replacement.
        let previousEngine = engine, previousNode = node
        node = nil; engine = nil
        if let previousEngine { previousEngine.stop(); if let previousNode { previousEngine.disconnectNodeOutput(previousNode); previousEngine.detach(previousNode) } }
        activeSource = nil
    }
    func stop(reason: String = "Ready") {
        generation &+= 1; tearDownEngine(); playing = false; deadline = nil; remaining = 0
        timer?.invalidate(); timer = nil; status = reason
        try? session.setActive(false,options:.notifyOthersOnDeactivation); publishMedia()
    }
    private func resetTimer() {
        timer?.invalidate(); timer = nil; remaining = 0; deadline = nil
        guard playing, [15,30,60,120].contains(minutes) else { return }
        deadline = ProcessInfo.processInfo.systemUptime + Double(minutes * 60); tick()
        let t = Timer(timeInterval:1,repeats:true) { [weak self] _ in Task { @MainActor in self?.tick() } }
        timer = t; RunLoop.main.add(t,forMode:.common)
    }
    private func tick() {
        guard playing, let deadline else { return }
        let seconds = deadline - ProcessInfo.processInfo.systemUptime
        if seconds <= 0 { stop() } else { remaining = Int(ceil(seconds)) }
    }
    func checkTimer() { tick() }
    private func observeSession() {
        let center = NotificationCenter.default
        observations.append(center.addObserver(forName:AVAudioSession.interruptionNotification,object:session,queue:.main) { [weak self] notice in
            let kind = (notice.userInfo?[AVAudioSessionInterruptionTypeKey] as? NSNumber)?.uintValue
            if kind == AVAudioSession.InterruptionType.began.rawValue { Task { @MainActor in self?.stop(reason:"Interrupted. Tap Play to resume.") } }
        })
        observations.append(center.addObserver(forName:AVAudioSession.routeChangeNotification,object:session,queue:.main) { [weak self] notice in
            let reason = (notice.userInfo?[AVAudioSessionRouteChangeReasonKey] as? NSNumber)?.uintValue
            if reason == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue { Task { @MainActor in self?.stop(reason:"Audio device disconnected.") } }
        })
        observations.append(center.addObserver(forName:AVAudioSession.mediaServicesWereResetNotification,object:session,queue:.main) { [weak self] _ in Task { @MainActor in self?.stop(reason:"Audio reset. Tap Play to resume.") } })
    }
    private func configureMedia() {
        let remote = MPRemoteCommandCenter.shared()
        remote.playCommand.isEnabled = false; remote.togglePlayPauseCommand.isEnabled = false
        for command in [remote.pauseCommand,remote.stopCommand] {
            let target = command.addTarget { [weak self] _ in Task { @MainActor in self?.stop() }; return .success }
            mediaTargets.append((command,target)); command.isEnabled = false
        }
    }
    private func publishMedia() {
        let remote = MPRemoteCommandCenter.shared(); remote.pauseCommand.isEnabled = playing; remote.stopCommand.isEnabled = playing
        MPNowPlayingInfoCenter.default().nowPlayingInfo = playing ? [MPMediaItemPropertyTitle:selected.title,MPMediaItemPropertyArtist:"Ambient Sounds",MPNowPlayingInfoPropertyPlaybackRate:1.0,MPNowPlayingInfoPropertyIsLiveStream:true] : nil
    }
    deinit { if let engineObservation { NotificationCenter.default.removeObserver(engineObservation) }; for observation in observations { NotificationCenter.default.removeObserver(observation) }; for (command,target) in mediaTargets { command.removeTarget(target) }; timer?.invalidate() }
}
