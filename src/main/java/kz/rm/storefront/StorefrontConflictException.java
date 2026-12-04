package kz.rm.storefront;

/** Expected business conflicts, distinct from unexpected invariant failures. */
public final class StorefrontConflictException extends IllegalStateException {
    public enum Code {
        STALE_STOREFRONT_VERSION, STOREFRONT_INVALID_STATE, STOREFRONT_CREATE_CONFLICT, CATALOG_ITEM_NOT_ELIGIBLE,
        STALE_OFFER_VERSION, OFFER_INVALID_STATE, STOREFRONT_UNAVAILABLE,
        STALE_COMMERCIAL_CONTEXT, COMMERCIAL_CONTEXT_KZT_REQUIRED,
        FX_SELLER_APPROVAL_PUBLISHED_ONLY, FX_SELLER_APPROVAL_KZT_ONLY,
        STALE_QR_VERSION, STALE_QR_GENERATION, QR_NOT_ISSUED, QR_ALREADY_ACTIVE, QR_IDEMPOTENCY_CONFLICT,
        QR_OFFER_NOT_PUBLISHED, QR_PRODUCT_NOT_PUBLISHED, QR_REISSUE_REQUIRED
    }
    private final Code code;
    public StorefrontConflictException(Code code){this(code,code.name());}
    public StorefrontConflictException(Code code,String diagnostic){super(diagnostic);this.code=code;}
    public Code code(){return code;}
}
