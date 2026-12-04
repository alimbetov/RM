package kz.rm.fx;

/** Expected seller pricing conflicts; invariant failures remain internal errors. */
public final class FxSellerConflictException extends IllegalStateException {
    public enum Code { CUR_R2A_RATE_SUPERSEDED, CUR_R2A_POLICY_STALE, CUR_R2A_DECISION_CONFLICT, CUR_R2A_REQUEST_KEY_CONFLICT, CUR_R2A_ACTIVE_NEGOTIATION, CUR_R2B_GUARDRAIL_STALE, CUR_R2B_CALCULATION_EXPIRED, CUR_R2B_RATE_TOO_OLD, CUR_R2B_PRICE_OUTSIDE_BOUNDS, CUR_R2B_PRICE_DELTA_EXCEEDED }
    private final Code code;
    public FxSellerConflictException(Code code){super(code.name());this.code=code;}
    public Code code(){return code;}
}
