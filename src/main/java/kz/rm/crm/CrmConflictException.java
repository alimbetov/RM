package kz.rm.crm;

/** Expected business conflict; retains existing IllegalStateException service contract. */
public final class CrmConflictException extends IllegalStateException {
    public enum Code { STALE_CUSTOMER_VERSION, CUSTOMER_STATE_OR_VERSION_CONFLICT, CUSTOMER_ACTIVE_CONTRACTS, STALE_CONTACT_VERSION, CONTACT_PARENT_STATE_CONFLICT, CONTACT_STATE_OR_VERSION_CONFLICT, STALE_CATEGORY_VERSION, CATEGORY_ARCHIVED, CUSTOMER_ARCHIVED, CONTRACT_TERMINAL, INVALID_CONTRACT_TRANSITION, INVALID_CONTRACT_RENEWAL, STALE_CONTRACT_VERSION, STALE_INTERACTION_VERSION, INTERACTION_TERMINAL }
    private final Code code;
    public CrmConflictException(Code code,String message){super(message);this.code=code;}
    public Code code(){return code;}
}
