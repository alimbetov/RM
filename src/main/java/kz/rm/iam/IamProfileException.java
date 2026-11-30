package kz.rm.iam;

/** Stable service-level profile failures; existing IllegalStateException callers remain compatible. */
public final class IamProfileException extends IllegalStateException {
    public enum Code { PROFILE_NOT_PROVISIONED, PROFILE_VERSION_CONFLICT }
    private final Code code;
    public IamProfileException(Code code,String message) {super(message);this.code=code;}
    public Code code(){return code;}
}
