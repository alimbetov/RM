package kz.rm.storefront;

/** Preserve legacy service diagnostics, hide them from anonymous transport. */
public final class PublicCurrencyUnavailable extends IllegalStateException {
    PublicCurrencyUnavailable(IllegalStateException cause){super(cause.getMessage(),cause);}
}
