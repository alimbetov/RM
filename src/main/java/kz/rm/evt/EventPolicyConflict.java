package kz.rm.evt;

/** Expected draft-policy lifecycle and compare-and-set conflicts only. */
public final class EventPolicyConflict extends IllegalStateException {
    public enum Code { EVT_DRAFT_REQUIRED, EVT_RULE_TRANSITION, EVT_VERSION_CONFLICT }
    private final Code code;
    public EventPolicyConflict(Code code){super(code.name());this.code=code;}
    public Code code(){return code;}
}
