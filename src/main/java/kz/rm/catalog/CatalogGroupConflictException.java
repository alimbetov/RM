package kz.rm.catalog;

/** Expected optimistic revision conflicts; unexpected invariant failures remain internal errors. */
public final class CatalogGroupConflictException extends IllegalStateException {
    public enum Code { CAT_GROUP_STALE_REVISION, CAT_ASSIGNMENT_STALE_REVISION }
    private final Code code;
    public CatalogGroupConflictException(Code code){super(code.name());this.code=code;}
    public Code code(){return code;}
}
