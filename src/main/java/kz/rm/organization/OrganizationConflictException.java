package kz.rm.organization;

/** Typed expected conflicts; remains compatible with existing service callers. */
public final class OrganizationConflictException extends IllegalStateException {
    public enum Code {
        STALE_LOCATION_VERSION, LOCATION_CLOSED, INVALID_LOCATION_TRANSITION,
        LOCATION_ACTIVE_COMMITMENTS, LOCATION_STOCK_REMAINS, KATO_CHANGE_BLOCKED_BY_HISTORY,
        TENANT_CURRENCY_MANDATORY_KZT, TENANT_CURRENCY_POLICY_REVIEW_REQUIRED,
        TENANT_CURRENCY_STALE_VERSION, TENANT_CURRENCY_POLICY_NOT_INITIALIZED
    }
    private final Code code;
    public OrganizationConflictException(Code code,String message) {
        super(message);
        this.code=code;
    }
    public Code code(){return code;}
}
