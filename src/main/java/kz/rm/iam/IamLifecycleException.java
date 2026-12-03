package kz.rm.iam;

/** Explicit lifecycle conflict, compatible with existing IllegalStateException consumers. */
public final class IamLifecycleException extends IllegalStateException {
    public enum Code { ACCOUNT_STATE_CONFLICT, DELETION_REQUEST_CONFLICT, CREDENTIAL_BUSY, IAM_INVITATION_VERSION_CONFLICT, IAM_INVITATION_STATUS, IAM_MEMBERSHIP_VERSION_CONFLICT, IAM_MEMBERSHIP_STATUS_CONFLICT, IAM_ROLE_CODE_CONFLICT, IAM_SEPARATION_STATUS, IAM_INVITATION_EXPIRED, IAM_RESPONSIBILITY_RECOVERY_REQUIRED, IAM_IDEMPOTENCY_CONFLICT, REPORTING_VERSION_CONFLICT, REPORTING_CYCLE }
    private final Code code;
    public IamLifecycleException(Code code,String message){super(message);this.code=code;}
    public Code code(){return code;}
}
