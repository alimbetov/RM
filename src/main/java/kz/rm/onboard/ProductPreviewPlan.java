package kz.rm.onboard;

import kz.rm.files.ProductWorkbookScanAdmission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.WarehouseStaffScopeService;
import kz.rm.validation.SafeTextValidator;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.text.Normalizer;
import java.util.*;

/** Immutable typed plan and canonical digest; no domain effects. */
public final class ProductPreviewPlan {
    private ProductPreviewPlan(){}
    public enum State { INVALID, READY, CANCELED, SUPERSEDED, EXPIRED, COMMITTED }
    public enum Code {
        XLSX_INVALID_FORMAT,XLSX_LIMIT_EXCEEDED,XLSX_UNSUPPORTED_VERSION,XLSX_UNSAFE_CONTENT,
        XLSX_INVALID_LAYOUT,FIELD_REQUIRED,FIELD_INVALID,DECIMAL_OUT_OF_RANGE,SKU_DUPLICATE_IN_FILE,
        ZERO_PRICE,TEMPLATE_CONTEXT_CHANGED,XLSX_SCAN_DENIED,XLSX_BUSY,SKU_ALREADY_EXISTS,GROUP_UNAVAILABLE,
        WAREHOUSE_REQUIRED,DOCUMENT_REQUIRED,DOCUMENT_ALREADY_IMPORTED,SETTINGS_INVALID,NO_PRICE,NO_RECEIPT,DRAFT_NOT_SELLABLE
    }
    public record Settings(UUID warehouse,String documentRef,Instant validFrom) {
        public Settings {
            if(documentRef!=null){
                SafeTextValidator.requireSafe(documentRef);
                documentRef=Normalizer.normalize(documentRef.trim(),Normalizer.Form.NFC);
                if(documentRef.isBlank()||documentRef.length()>120)throw new IllegalArgumentException("DOCUMENT_REF_INVALID");
            }
            if(validFrom!=null&&(validFrom.isBefore(Instant.parse("0001-01-01T00:00:00Z"))
                    ||!validFrom.isBefore(Instant.parse("+10000-01-01T00:00:00Z"))
                    ||validFrom.getNano()%1000!=0))
                throw new IllegalArgumentException("PRICE_EFFECTIVE_TIME_INVALID");
        }
    }
    public record Issue(int rowNo,String field,Code code,boolean warning) {}
    public record Row(int rowNo,String sku,String title,String modelCode,String groupCode,
                      UUID groupId,Long groupRevision,BigDecimal unitPrice,BigDecimal quantityDelta,
                      String receiptKey) {}
    public record Payload(UUID tenant,UUID actor,UUID contextId,String locale,String fileDigest,
        Settings settings,TenantAuthorization.ProductPreviewFence lifecycle,
        WarehouseStaffScopeService.ProductReceiptFence warehouseFence,
        Instant createdAt,Instant expiresAt,List<Row> rows,List<Issue> issues,boolean truncated) {
        public Payload {
            rows=List.copyOf(rows);issues=List.copyOf(issues);
            if(rows.size()>1000||issues.size()>1003)throw new IllegalArgumentException("PREVIEW_LIMIT");
        }
        public boolean ready(){return !truncated&&!rows.isEmpty()&&issues.stream().allMatch(Issue::warning);}
        public int prices(){return (int)rows.stream().filter(r->r.unitPrice()!=null).count();}
        public int receipts(){return (int)rows.stream().filter(r->r.quantityDelta()!=null&&r.quantityDelta().signum()>0).count();}
        public int groups(){return (int)rows.stream().filter(r->r.groupId()!=null).count();}
    }
    public record Preview(UUID validationId,UUID previewId,String requestKey,String planDigest,
                          String warningsDigest,long generation,State state,Payload payload) {
        public boolean canApply(){return false;} // R1B development-only; no apply path admitted.
        public boolean readyForReview(){return state==State.READY;}
    }

    static String digest(Payload p){
        return hash(encode(p));
    }
    static String warningDigest(Payload p){
        return hash(bytes(out->{
            write(out,"RM-ONBOARD-WARNINGS/v1");
            var warnings=p.issues().stream().filter(Issue::warning).toList();
            out.writeInt(warnings.size());
            for(Issue i:warnings)writeIssue(out,i);
        }));
    }
    static String receiptKey(UUID tenant,UUID warehouse,String document,String sku){
        return "xlsx-"+hash(bytes(out->{
            write(out,"RM-ONBOARD-RECEIPT/v1");write(out,tenant);write(out,warehouse);
            write(out,document);write(out,sku);
        }));
    }
    /** Versioned binary encoding, unambiguous null/length boundaries, no Java serialization. */
    static byte[] encode(Payload p){
        return bytes(out->{
            write(out,"RM-ONBOARD-PREVIEW/v1");
            write(out,p.tenant());write(out,p.actor());write(out,p.contextId());write(out,p.locale());
            write(out,p.fileDigest());write(out,p.settings().warehouse());write(out,p.settings().documentRef());
            write(out,p.settings().validFrom());write(out,p.lifecycle().membershipId());
            out.writeLong(p.lifecycle().membershipVersion());out.writeLong(p.lifecycle().accountVersion());
            out.writeBoolean(p.warehouseFence()!=null);
            if(p.warehouseFence()!=null){out.writeLong(p.warehouseFence().warehouseVersion());out.writeLong(p.warehouseFence().scopeVersion());}
            write(out,p.createdAt());write(out,p.expiresAt());out.writeBoolean(p.truncated());
            out.writeInt(p.rows().size());
            for(Row r:p.rows()){
                out.writeInt(r.rowNo());write(out,r.sku());write(out,r.title());write(out,r.modelCode());
                write(out,r.groupCode());write(out,r.groupId());out.writeLong(r.groupRevision()==null?-1:r.groupRevision());
                write(out,r.unitPrice());write(out,r.quantityDelta());write(out,r.receiptKey());
            }
            out.writeInt(p.issues().size());
            for(Issue i:p.issues())writeIssue(out,i);
        });
    }
    private static void writeIssue(DataOutputStream out,Issue i)throws IOException{
        out.writeInt(i.rowNo());write(out,i.field());write(out,i.code().name());out.writeBoolean(i.warning());
    }
    private static void write(DataOutputStream out,Object value)throws IOException{
        if(value==null){out.writeInt(-1);return;}
        String s=value instanceof BigDecimal d?d.toPlainString():value.toString();
        byte[] encoded=s.getBytes(StandardCharsets.UTF_8);
        if(encoded.length>4096)throw new IllegalArgumentException("PREVIEW_FIELD_LIMIT");
        out.writeInt(encoded.length);out.write(encoded);
    }
    static Payload decode(byte[] encoded){
        if(encoded==null||encoded.length>2*1024*1024)throw new IllegalStateException("PREVIEW_PAYLOAD_LIMIT");
        try(var in=new DataInputStream(new ByteArrayInputStream(encoded))){
            if(!"RM-ONBOARD-PREVIEW/v1".equals(read(in)))throw new IOException("Unknown payload");
            UUID tenant=uuid(in),actor=uuid(in),context=uuid(in);
            String locale=read(in),file=read(in);
            Settings settings=new Settings(uuid(in),read(in),instant(in));
            var lifecycle=new TenantAuthorization.ProductPreviewFence(uuid(in),in.readLong(),in.readLong());
            var warehouse=in.readBoolean()?new WarehouseStaffScopeService.ProductReceiptFence(in.readLong(),in.readLong()):null;
            Instant created=instant(in),expiry=instant(in);boolean truncated=in.readBoolean();
            int n=count(in);var rows=new ArrayList<Row>(n);
            for(int i=0;i<n;i++){
                int row=in.readInt();String sku=read(in),title=read(in),model=read(in),group=read(in);
                UUID groupId=uuid(in);long version=in.readLong();
                rows.add(new Row(row,sku,title,model,group,groupId,version==-1?null:version,decimal(in),decimal(in),read(in)));
            }
            int k=in.readInt();if(k<0||k>1003)throw new IOException("Invalid issue count");var issues=new ArrayList<Issue>(k);
            for(int i=0;i<k;i++)issues.add(new Issue(in.readInt(),read(in),Code.valueOf(read(in)),in.readBoolean()));
            if(in.read()!=-1)throw new IOException("Trailing payload");
            return new Payload(tenant,actor,context,locale,file,settings,lifecycle,warehouse,created,expiry,rows,issues,truncated);
        }catch(IOException|RuntimeException ex){throw new IllegalStateException("PREVIEW_PAYLOAD_INVALID");}
    }
    private static int count(DataInputStream in)throws IOException{
        int n=in.readInt();if(n<0||n>1000)throw new IOException("Invalid count");return n;
    }
    private static String read(DataInputStream in)throws IOException{
        int n=in.readInt();if(n==-1)return null;if(n<0||n>4096)throw new IOException("Invalid field size");
        byte[] b=in.readNBytes(n);if(b.length!=n)throw new EOFException();
        return new String(b,StandardCharsets.UTF_8);
    }
    private static UUID uuid(DataInputStream in)throws IOException{String x=read(in);return x==null?null:UUID.fromString(x);}
    private static Instant instant(DataInputStream in)throws IOException{String x=read(in);return x==null?null:Instant.parse(x);}
    private static BigDecimal decimal(DataInputStream in)throws IOException{String x=read(in);return x==null?null:new BigDecimal(x);}
    private interface Encoder{void write(DataOutputStream out)throws IOException;}
    private static byte[] bytes(Encoder encoder){
        try(var b=new ByteArrayOutputStream();var out=new DataOutputStream(b)){
            encoder.write(out);out.flush();return b.toByteArray();
        }catch(IOException ex){throw new IllegalStateException("PREVIEW_ENCODING");}
    }
    static String hash(byte[] bytes){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(java.security.NoSuchAlgorithmException ex){throw new IllegalStateException("SHA-256 unavailable",ex);}
    }
}
