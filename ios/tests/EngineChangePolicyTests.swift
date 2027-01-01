import Foundation

@main struct EngineChangePolicyTests {
    static func main() {
        final class EngineIdentity {}
        let old = EngineIdentity(), current = EngineIdentity(), token = UUID(), stale = UUID()
        precondition(!EngineChangePolicy.shouldStop(observed:ObjectIdentifier(old),current:ObjectIdentifier(current),observedToken:token,currentToken:token,playing:true,running:false))
        precondition(!EngineChangePolicy.shouldStop(observed:ObjectIdentifier(old),current:nil,observedToken:token,currentToken:nil,playing:true,running:false))
        precondition(!EngineChangePolicy.shouldStop(observed:ObjectIdentifier(current),current:ObjectIdentifier(current),observedToken:stale,currentToken:token,playing:true,running:false))
        precondition(!EngineChangePolicy.shouldStop(observed:ObjectIdentifier(current),current:ObjectIdentifier(current),observedToken:token,currentToken:token,playing:false,running:false))
        precondition(!EngineChangePolicy.shouldStop(observed:ObjectIdentifier(current),current:ObjectIdentifier(current),observedToken:token,currentToken:token,playing:true,running:true))
        precondition(EngineChangePolicy.shouldStop(observed:ObjectIdentifier(current),current:ObjectIdentifier(current),observedToken:token,currentToken:token,playing:true,running:false))
        print("Engine configuration identity/token/active-state policy: 6 cases passed")
    }
}
