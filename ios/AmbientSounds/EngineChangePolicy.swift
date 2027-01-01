import Foundation

/// Current engine identity AND its unique observation token must match.
/// Delayed callbacks from stopped engines cannot affect a replacement even
/// if an object address is reused after deallocation.
enum EngineChangePolicy {
    static func shouldStop(observed:ObjectIdentifier,current:ObjectIdentifier?,observedToken:UUID,currentToken:UUID?,playing:Bool,running:Bool) -> Bool {
        current == observed && currentToken == observedToken && playing && !running
    }
}
