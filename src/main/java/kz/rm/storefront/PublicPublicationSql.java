package kz.rm.storefront;

/** Shared live public admission predicates. No materialized permissions, no
 * source binary exposure and no authorization of commercial writes.
 * Each caller uses a single SQL statement for the visibility decision.
 */
public final class PublicPublicationSql {
    private PublicPublicationSql(){}
    public static final String OFFERS="""
        SELECT q.tenant_id,q.offer_id,q.public_ref,c.id AS item_id,c.kind,c.sku,
               c.source_locale,o.title,o.unit_price,o.currency,o.row_version,sf.slug
        FROM crm.store_offer_qr_ref q
        JOIN crm.store_offer o ON o.tenant_id=q.tenant_id AND o.id=q.offer_id
        JOIN crm.store_front sf ON sf.tenant_id=q.tenant_id
        JOIN crm.cat_item c ON c.tenant_id=o.tenant_id AND c.id=o.catalog_item_id
        JOIN public.iam_workspace w ON w.id=q.tenant_id
        WHERE q.state='ACTIVE' AND q.active_offer_id=q.offer_id
          AND w.kind='ORGANIZATION' AND w.status='ACTIVE'
          AND sf.state='PUBLISHED' AND o.state='PUBLISHED'
          AND c.kind IN ('PRODUCT','SERVICE') AND c.state='PUBLISHED'
        """;
    public static String offers(boolean strictCurrency){
        return OFFERS+(strictCurrency?"""
          AND o.currency='KZT' AND EXISTS (
              SELECT 1 FROM public.tenant_currency_policy p
              JOIN public.tenant_allowed_currency a ON a.tenant_id=p.tenant_id
              WHERE p.tenant_id=q.tenant_id AND p.market_country='KZ'
                AND p.public_price_currency='KZT' AND p.status='ACTIVE'
                AND a.currency_code='KZT' AND a.purpose='PUBLIC_PRICE'
                AND a.state='ENABLED'
          )
          """:"");
    }

    /** Correlated on the admitted offer alias p. Each condition has its own
     * KATO argument; stock may fit a single warehouse, never a sum. */
    public static final String REGION_LISTED="""
        EXISTS (SELECT 1 FROM public.org_location l
          WHERE l.workspace_id=p.tenant_id AND l.location_type='WAREHOUSE'
            AND l.status='ACTIVE' AND l.kato_code=?)
        """;
    public static final String REGION_FITS="""
        EXISTS (SELECT 1 FROM public.org_location l
          JOIN crm.inv_stock_balance b ON b.tenant_id=l.workspace_id
            AND b.location_id=l.id AND b.item_id=p.item_id
          WHERE l.workspace_id=p.tenant_id AND l.location_type='WAREHOUSE'
            AND l.status='ACTIVE' AND l.kato_code=? AND b.on_hand-b.reserved>=?)
        """;
    public static final String REGION_BAND="CASE WHEN NOT "+REGION_LISTED+
        " THEN 'NOT_LISTED_IN_REGION' WHEN "+REGION_FITS+
        " THEN 'INDICATIVE_AVAILABLE' ELSE 'INSUFFICIENT_STOCK' END";

    /** Gallery metadata and actual derivative read use the same exact join. */
    public static final String IMAGES="""
        SELECT v.tenant_id,v.item_id,v.id,v.public_ref,v.width_pixels,v.height_pixels,v.sort_order,
               f.id AS file_id,s.storage_key,f.size_bytes,f.sha256
        FROM crm.file_catalog_public_variant v
        JOIN crm.file_attachment a ON a.tenant_id=v.tenant_id AND a.id=v.attachment_id
        JOIN crm.file_object f ON f.tenant_id=v.tenant_id AND f.id=v.derivative_file_id
        JOIN crm.file_object src ON src.tenant_id=v.tenant_id AND src.id=v.original_file_id
        JOIN crm.file_storage s ON s.tenant_id=f.tenant_id AND s.file_id=f.id
        JOIN crm.file_storage ss ON ss.tenant_id=src.tenant_id AND ss.file_id=src.id
        WHERE v.state='ACTIVE' AND v.active_slot=v.sort_order AND v.sanitizer_version='PNG_R1'
          AND a.owner_type='CATALOG_ITEM' AND a.owner_id=v.item_id
          AND a.file_id=v.derivative_file_id AND a.purpose='PUBLIC_PRODUCT_IMAGE' AND a.detached_at IS NULL
          AND f.state='AVAILABLE' AND f.scan_status='CLEAN'
          AND f.content_class='INTERNAL' AND f.mime_type='image/png'
          AND regexp_like(f.request_key,'^QRIMG_V2_[0-9a-f]{48}$')
          AND f.size_bytes BETWEEN 1 AND 20971520 AND f.sha256 IS NOT NULL AND length(f.sha256)=64
          AND src.state='AVAILABLE' AND src.scan_status='CLEAN'
          AND src.content_class IN ('INTERNAL','BUSINESS_PUBLIC_CANDIDATE')
          AND src.mime_type IN ('image/png','image/jpeg')
          AND (src.request_key IS NULL OR substring(src.request_key,1,6)<>'QRIMG_')
          AND src.sha256 IS NOT NULL AND length(src.sha256)=64
          AND regexp_like(f.sha256,'^[0-9a-f]{64}$') AND regexp_like(src.sha256,'^[0-9a-f]{64}$')
          AND v.width_pixels BETWEEN 1 AND 4096 AND v.height_pixels BETWEEN 1 AND 4096
          AND CAST(v.width_pixels AS bigint)*v.height_pixels<=4000000
          AND s.state='ACTIVE' AND s.encrypted_format_version=0
          AND ss.state='ACTIVE' AND ss.encrypted_format_version=0
          AND NOT EXISTS (SELECT 1 FROM crm.file_attachment h
              WHERE h.tenant_id=src.tenant_id AND h.file_id=src.id AND h.owner_type='CRM_CUSTOMER')
        """;
}
