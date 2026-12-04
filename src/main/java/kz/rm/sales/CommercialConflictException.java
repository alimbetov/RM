package kz.rm.sales;

/** Expected commercial state conflicts. Internal invariant failures stay distinct. */
public final class CommercialConflictException extends IllegalStateException {
    public enum Code {
        PUBLIC_MARKET_CURRENCY_NOT_ALLOWED,
        PRICE_RECONFIRM_REQUIRED,
        QR_UNAVAILABLE,
        ORDER_QR_VERSION_CONFLICT,
        SELLER_INACTIVE,
        SELLER_STOREFRONT_PAUSED,
        QUOTE_OFFER_UNAVAILABLE,
        QUOTE_PRODUCT_UNAVAILABLE,
        QUOTE_ALREADY_CONSUMED_OR_INVALID,
        QUOTE_EXPIRED,
        QUOTE_RECONFIRM_REQUIRED,
        QUOTE_CURRENCY_CHANGED,
        QUOTE_CONSUME_RACE,
        PROPOSAL_VERSION_CONFLICT,
        PROPOSAL_EXPIRED,
        PROPOSAL_TERMINAL,
        PROPOSAL_ROUND_LIMIT,
        SELLER_STOREFRONT_MISSING,
        OFFER_NOT_PUBLISHED,
        PRODUCT_NOT_PUBLISHED,
        PROPOSAL_IDEMPOTENCY_CONFLICT
    }
    private final Code code;
    public CommercialConflictException(Code code){super(code.name());this.code=code;}
    public Code code(){return code;}
}
