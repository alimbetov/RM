package kz.rm.fx.auto;

/** Expected governance conflict. Internal evidence failures remain invariant errors. */
public final class FxAutoConflictException extends IllegalStateException {
    public enum Code { FX_AUTO_IDEMPOTENCY_CONFLICT, FX_AUTO_STALE_POLICY_REVISION, FX_AUTO_POLICY_ALREADY_HAS_ACTIVATION, FX_AUTO_STALE_EXECUTION_EPOCH }
    private final Code code;
    public FxAutoConflictException(Code code){super(code.name());this.code=code;}
    public Code code(){return code;}
}
