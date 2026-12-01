package kz.rm.iam;

/** Expected public ingress rejection, not a credential verdict. */
public final class NativeRateLimitException extends RuntimeException {
    public NativeRateLimitException(){super("Authentication attempt limit exceeded");}
}
