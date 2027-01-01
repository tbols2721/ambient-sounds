@main struct EngineChangePolicyTests {
    static func main() {
        final class EngineIdentity {}
        let old = EngineIdentity(), current = EngineIdentity()
        // Old/stopped and intentional teardown notifications are stale.
        precondition(!EngineChangePolicy.shouldStop(observed:ObjectIdentifier(old),current:ObjectIdentifier(current),playing:true,running:false))
        precondition(!EngineChangePolicy.shouldStop(observed:ObjectIdentifier(old),current:nil,playing:true,running:false))
        precondition(!EngineChangePolicy.shouldStop(observed:ObjectIdentifier(current),current:ObjectIdentifier(current),playing:false,running:false))
        // Current still-running engine remains active; a stopped current
        // engine must clear session state without automatic resumption.
        precondition(!EngineChangePolicy.shouldStop(observed:ObjectIdentifier(current),current:ObjectIdentifier(current),playing:true,running:true))
        precondition(EngineChangePolicy.shouldStop(observed:ObjectIdentifier(current),current:ObjectIdentifier(current),playing:true,running:false))
        print("Engine configuration identity/active-state policy: 5 cases passed")
    }
}
