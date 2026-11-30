package kz.rm.iam;

/** Stable authentication/authorization error codes; compatible with legacy SecurityException consumers.
 * Messages are diagnostic only, not an HTTP disclosure contract.
 */
public final class IamAccessException extends SecurityException {
    public enum Code { INVALID_CREDENTIALS, INVALID_SESSION, INVALID_PROOF, EMAIL_UNAVAILABLE,
        ACCESS_DENIED, OWNER_TRANSFER_REQUIRED, ADMIN_REVOCATION_REQUIRED }
    private final Code code;
    public IamAccessException(Code code,String message){super(message);this.code=code;}
    public Code code(){return code;}
}
