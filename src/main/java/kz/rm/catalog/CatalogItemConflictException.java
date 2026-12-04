package kz.rm.catalog;

/** Recoverable business-state conflicts. Unexpected invariant failures remain internal errors. */
public final class CatalogItemConflictException extends IllegalStateException {
    public enum Code {
        CATALOG_STALE_VERSION, CATALOG_ITEM_NOT_DRAFT, CATALOG_ITEM_ARCHIVED,
        CATALOG_PUBLICATION_PREREQUISITE, CATALOG_ARCHIVE_BLOCKED_BY_INVENTORY,
        CATALOG_ARCHIVE_BLOCKED_BY_PUBLISHED_OFFER
    }
    private final Code code;
    CatalogItemConflictException(Code code,String message){super(message);this.code=code;}
    public Code code(){return code;}
}
