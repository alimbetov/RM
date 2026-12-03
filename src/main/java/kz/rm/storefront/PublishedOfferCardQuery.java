package kz.rm.storefront;

import kz.rm.files.CatalogPublicProductMedia;
import kz.rm.inventory.RegionalPublicAvailabilityPort;
import kz.rm.organization.CommerceCurrencyAdmission;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * QR-01 anonymous read boundary. A random public reference is not a grant:
 * every read verifies the current workspace, storefront, offer and PRODUCT
 * publication. QR-02A media is read through the FILES-owned approved-derivative
 * policy; stock stays UNKNOWN until qualified regional query integration.
 */
@Service
public class PublishedOfferCardQuery {
    public record PublicCard(String publicRef, String storeSlug, String sku,
                             String title, String description, String locale,
                             String sourceLocale, BigDecimal unitPrice,
                             String currency, long offerRowVersion,
                             String availabilityBand,
                             List<CatalogPublicProductMedia.Image> images,String itemKind,boolean checkoutAllowed) {}

    private final JdbcTemplate jdbc;
    private final CatalogPublicProductMedia publicMedia;
    private final RegionalPublicAvailabilityPort regional;
    private final CommerceCurrencyAdmission currencyAdmission;

    public PublishedOfferCardQuery(JdbcTemplate jdbc,
                                   CatalogPublicProductMedia publicMedia,
                                   RegionalPublicAvailabilityPort regional) {
        this(jdbc,publicMedia,regional,null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public PublishedOfferCardQuery(JdbcTemplate jdbc,
                                   CatalogPublicProductMedia publicMedia,
                                   RegionalPublicAvailabilityPort regional,
                                   CommerceCurrencyAdmission currencyAdmission) {
        this.jdbc=jdbc;
        this.publicMedia=publicMedia;
        this.regional=regional;
        this.currencyAdmission=currencyAdmission;
    }

    @Transactional(readOnly = true)
    public PublicCard findPublished(String publicRef, String locale) {
        return readCard(publicRef,locale,null,0);
    }

    private PublicCard readCard(String publicRef,String locale,String kato,int quantity){
        if (publicRef == null || !publicRef.matches("[A-Za-z0-9_-]{32}"))
            throw new IllegalArgumentException("QR_UNAVAILABLE");
        if (locale == null || !List.of("kk","ru","en","zh-Hans").contains(locale))
            throw new IllegalArgumentException("Unsupported locale");
        boolean strict=currencyAdmission!=null&&currencyAdmission.enabled();
        // Card, gallery and optional stock band share one statement snapshot.
        boolean withRegion=kato!=null;
        String band=withRegion?PublicPublicationSql.REGION_BAND:
            "CASE WHEN p.kind='PRODUCT' THEN 'UNKNOWN' ELSE 'NOT_APPLICABLE' END";
        Object[] arguments=withRegion?new Object[]{kato,kato,BigDecimal.valueOf(quantity),locale,publicRef}:
            new Object[]{locale,publicRef};
        record Row(PublicCard card,CatalogPublicProductMedia.Image image){}
        var rows=jdbc.query("""
            SELECT p.public_ref,p.slug,p.sku,COALESCE(trans.name,src.name,p.title),
                COALESCE(trans.description,src.description),p.source_locale,trans.locale,src.locale,
                p.unit_price,p.currency,p.row_version,p.kind,
                m.public_ref,m.width_pixels,m.height_pixels,m.sort_order,
            """+band+" "+"""
            AS availability_band
            FROM (
            """+PublicPublicationSql.offers(strict)+"""
            ) p
            LEFT JOIN crm.cat_item_i18n trans ON trans.tenant_id=p.tenant_id AND trans.item_id=p.item_id AND trans.locale=?
            LEFT JOIN crm.cat_item_i18n src ON src.tenant_id=p.tenant_id AND src.item_id=p.item_id AND src.locale=p.source_locale
            LEFT JOIN (
            """+PublicPublicationSql.IMAGES+"""
            ) m ON m.tenant_id=p.tenant_id AND m.item_id=p.item_id
            WHERE p.public_ref=? ORDER BY m.sort_order,m.id LIMIT 20
            """,(rs,n)->{
                String kind=rs.getString(12);
                boolean product="PRODUCT".equals(kind);
                var card=new PublicCard(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5),
                    rs.getString(7)!=null?rs.getString(7):rs.getString(8)!=null?rs.getString(8):rs.getString(6),
                    rs.getString(6),rs.getBigDecimal(9),rs.getString(10),rs.getLong(11),
                    rs.getString(17),List.of(),kind,product);
                String mediaRef=rs.getString(13);
                return new Row(card,mediaRef==null?null:new CatalogPublicProductMedia.Image(mediaRef,"image/png",
                    rs.getInt(14),rs.getInt(15),rs.getInt(16)));
            },arguments);
        if(rows.isEmpty()){
            // Keep existing currency-specific service errors for a visible
            // reference denied by currency policy; never return partial media.
            if(strict){
                record CurrencyTarget(java.util.UUID tenant,String currency){}
                var target=jdbc.query("SELECT p.tenant_id,p.currency FROM ("+
                    PublicPublicationSql.offers(false)+") p WHERE p.public_ref=?",
                    rs->rs.next()?new CurrencyTarget(rs.getObject(1,java.util.UUID.class),rs.getString(2)):null,publicRef);
                if(target!=null){
                    try{currencyAdmission.assertPublicRead(target.tenant(),target.currency());}
                    catch(IllegalStateException denied){throw new PublicCurrencyUnavailable(denied);}
                }
            }
            throw PublicPublicationUnavailable.offer();
        }
        PublicCard card=rows.getFirst().card();
        if(withRegion&&!card.checkoutAllowed())throw new IllegalArgumentException("SERVICE_STOCK_NOT_APPLICABLE");
        var images=rows.stream().map(Row::image).filter(java.util.Objects::nonNull).limit(20).toList();
        return new PublicCard(card.publicRef(),card.storeSlug(),card.sku(),card.title(),card.description(),
            card.locale(),card.sourceLocale(),card.unitPrice(),card.currency(),card.offerRowVersion(),
            card.availabilityBand(),images,card.itemKind(),card.checkoutAllowed());
    }

    /** QR-02B: exact KATO and requested integer quantity. This is an
     * advisory LIVE stock band, NEVER a reservation or checkout guarantee. */
    @Transactional(readOnly=true)
    public PublicCard findPublished(String publicRef,String locale,
                                    String exactKato,int requestedQuantity) {
        if(exactKato==null||!exactKato.matches("[0-9]{9}")||requestedQuantity<1||requestedQuantity>1000)
            throw new IllegalArgumentException("Invalid region parameters");
        var result=readCard(publicRef,locale,exactKato,requestedQuantity);
        regional.validateRegion(exactKato,requestedQuantity);
        return result;
    }

}
