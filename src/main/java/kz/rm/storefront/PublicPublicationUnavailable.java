package kz.rm.storefront;

/** Valid reference, but no current public admission. Do not disclose why. */
public final class PublicPublicationUnavailable extends IllegalArgumentException {
    private PublicPublicationUnavailable(String code){super(code);}
    public static PublicPublicationUnavailable offer(){return new PublicPublicationUnavailable("QR_UNAVAILABLE");}
    public static PublicPublicationUnavailable image(){return new PublicPublicationUnavailable("PUBLIC_MEDIA_UNAVAILABLE");}
}
