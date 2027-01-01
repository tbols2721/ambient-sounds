/// The current engine alone may stop its own active session. A delayed
/// notification from an engine intentionally replaced or disposed is stale.
enum EngineChangePolicy {
    static func shouldStop(observed: ObjectIdentifier, current: ObjectIdentifier?, playing: Bool, running: Bool) -> Bool {
        current == observed && playing && !running
    }
}
