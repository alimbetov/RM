package kz.rm.onboard;

import org.springframework.jdbc.core.JdbcTemplate;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.math.BigDecimal;
import static kz.rm.onboard.ProductPreviewPlan.*;

/** Technical writes only. Receipt is independent of expiring preview data. */
final class ProductReceiptRepository {
    private final JdbcTemplate jdbc;
    private final ProductPreviewRepository tx;
    ProductReceiptRepository(JdbcTemplate jdbc){this.jdbc=jdbc;this.tx=new ProductPreviewRepository(jdbc);}
    record Stored(ProductImportReceipt receipt,String confirmation,int priceCount,int groupCount,int receiptCount){}
    Stored find(UUID tenant,UUID actor,String key){
        tx.requireTx();
        record Root(UUID id,UUID validation,UUID preview,String key,String plan,String warnings,
            Instant at,UUID warehouse,String doc,String locale,Instant priceAt,String confirmation,
            int rows,int prices,int groups,int receipts){}
        Root root=jdbc.query("""
            SELECT id,validation_id,preview_id,request_key,plan_digest,warnings_digest,committed_at,
                   warehouse_id,document_ref,locale,price_at,confirmation_digest,row_count,price_count,group_count,receipt_count
            FROM crm.onboard_receipt_r1c WHERE tenant_id=? AND actor_id=? AND request_key=?
            """,rs->{
                if(!rs.next())return null;
                Timestamp priceAt=rs.getTimestamp(11);
                return new Root(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getObject(3,UUID.class),
                    rs.getString(4),rs.getString(5),rs.getString(6),rs.getTimestamp(7).toInstant(),
                    rs.getObject(8,UUID.class),rs.getString(9),rs.getString(10),priceAt==null?null:priceAt.toInstant(),
                    rs.getString(12),rs.getInt(13),rs.getInt(14),rs.getInt(15),rs.getInt(16));
            },tenant,actor,key);
        if(root==null)return null;
        var rows=jdbc.query("""
            SELECT row_no,item_id,sku,title,model_code,item_version,group_id,assignment_revision,
                   price_id,price,movement_id,quantity,balance_before,balance_after
            FROM crm.onboard_receipt_row_r1c WHERE tenant_id=? AND receipt_id=? ORDER BY row_no
            """,(rs,n)->new ProductImportReceipt.Row(rs.getInt(1),rs.getObject(2,UUID.class),rs.getString(3),
                rs.getString(4),rs.getString(5),rs.getLong(6),rs.getObject(7,UUID.class),rs.getObject(8,Long.class),
                rs.getObject(9,UUID.class),rs.getBigDecimal(10),rs.getObject(11,UUID.class),rs.getBigDecimal(12),
                rs.getBigDecimal(13),rs.getBigDecimal(14)),tenant,root.id());
        if(rows.size()!=root.rows()||rows.stream().filter(r->r.priceId()!=null).count()!=root.prices()
            ||rows.stream().filter(r->r.groupId()!=null).count()!=root.groups()
            ||rows.stream().filter(r->r.movementId()!=null).count()!=root.receipts())
            throw new IllegalStateException("RECEIPT_INTEGRITY");
        return new Stored(new ProductImportReceipt(root.id(),root.validation(),root.preview(),root.key(),
            root.plan(),root.warnings(),root.at(),root.warehouse(),root.doc(),root.locale(),root.priceAt(),rows),
            root.confirmation(),root.prices(),root.groups(),root.receipts());
    }
    void claim(Payload p,UUID receipt,String manifest){
        tx.requireTx();
        if(p.receipts()==0)return;
        int inserted=jdbc.update("""
            INSERT INTO crm.onboard_document_r1c(tenant_id,warehouse_id,document_ref,manifest_digest,receipt_id)
            VALUES (?,?,?,?,?) ON CONFLICT (tenant_id,warehouse_id,document_ref) DO NOTHING
            """,p.tenant(),p.settings().warehouse(),p.settings().documentRef(),manifest,receipt);
        if(inserted!=1)throw new AtomicProductImport.Conflict(AtomicProductImport.Code.DOCUMENT_ALREADY_IMPORTED);
    }
    void save(Preview plan,ProductImportReceipt receipt,String confirmation){
        tx.requireTx();Payload p=plan.payload();
        jdbc.update("""
            INSERT INTO crm.onboard_receipt_r1c(id,tenant_id,actor_id,validation_id,preview_id,request_key,
                confirmation_digest,plan_digest,warnings_digest,warehouse_id,document_ref,locale,price_at,
                committed_at,row_count,price_count,group_count,receipt_count)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,receipt.id(),p.tenant(),p.actor(),plan.validationId(),plan.previewId(),plan.requestKey(),
                confirmation,plan.planDigest(),plan.warningsDigest(),receipt.warehouse(),receipt.documentRef(),receipt.locale(),
                receipt.priceAt()==null?null:Timestamp.from(receipt.priceAt()),Timestamp.from(receipt.committedAt()),
                p.rows().size(),p.prices(),p.groups(),p.receipts());
        for(var r:receipt.rows()){
            jdbc.update("""
                INSERT INTO crm.onboard_receipt_row_r1c(tenant_id,receipt_id,row_no,item_id,sku,title,model_code,
                    item_version,group_id,assignment_revision,price_id,price,movement_id,quantity,balance_before,balance_after)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,p.tenant(),receipt.id(),r.rowNo(),r.itemId(),r.sku(),r.title(),r.modelCode(),r.itemVersion(),
                r.groupId(),r.assignmentRevision(),r.priceId(),r.price(),r.movementId(),r.quantity(),r.before(),r.after());
        }
    }
}
