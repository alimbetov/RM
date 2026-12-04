package kz.rm.storefront;

/** Scoped lookup failure. Diagnostic text never crosses the HTTP boundary. */
public final class StorefrontNotFoundException extends IllegalArgumentException {
    public enum Code { RESOURCE_NOT_FOUND, COMMERCIAL_CONTEXT_NOT_CONFIGURED }
    private final Code code;
    public StorefrontNotFoundException(Code code,String diagnostic){super(diagnostic);this.code=code;}
    public Code code(){return code;}
}
