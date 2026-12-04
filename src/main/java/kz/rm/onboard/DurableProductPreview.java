package kz.rm.onboard;

import kz.rm.catalog.CatalogGroupService;
import kz.rm.catalog.CatalogQueryService;
import kz.rm.files.ProductWorkbookScanAdmission;
import kz.rm.iam.*;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.Instant;
import java.util.*;
import static kz.rm.onboard.ProductPreviewPlan.*;

/** Explicitly constructed R1B candidate; no Spring bean or application route.
 * NativeSessionService owns the READ COMMITTED transaction, including technical writes.
 * Input parsing/scanning precedes the transaction. No owner commands are invoked.
 */
public final class DurableProductPreview {
    public record Context(UUID id,String locale,Instant expiresAt){}
    private final ProductPreviewRepository store;
    private final TenantAuthorization auth;
    private final WarehouseStaffScopeService scopes;
    private final CatalogQueryService catalog;
    private final CatalogGroupService groups;
    public DurableProductPreview(JdbcTemplate jdbc,TenantAuthorization auth,WarehouseStaffScopeService scopes,
                                 CatalogQueryService catalog,CatalogGroupService groups){
        store=new ProductPreviewRepository(jdbc);this.auth=Objects.requireNonNull(auth);
        this.scopes=Objects.requireNonNull(scopes);this.catalog=Objects.requireNonNull(catalog);
        this.groups=Objects.requireNonNull(groups);
    }
    public Context issue(VerifiedActor actor,UUID tenant,String locale){
        var lifecycle=auth.productPreviewFence(actor,tenant);
        if(locale==null||!Set.of("ru","kk","en").contains(locale))throw new IllegalArgumentException("Invalid locale");
        var c=store.issue(tenant,actor.userId(),locale,lifecycle);
        return new Context(c.id(),c.locale(),c.expiresAt());
    }
    public byte[] template(VerifiedActor actor,UUID tenant,UUID context){
        var lifecycle=auth.productPreviewFence(actor,tenant);
        var c=store.context(tenant,actor.userId(),context,lifecycle);
        var dictionary=groups.currentProductDictionary(actor,tenant,1000).stream()
            .map(n->new ProductWorkbookR1a.Group(n.code(),n.label())).toList();
        return new ProductWorkbookR1a().template(new ProductWorkbookR1a.TemplateContext(c.locale(),c.id().toString(),dictionary));
    }
    public Preview validate(VerifiedActor actor,UUID tenant,UUID context,Settings settings,
                            ProductWorkbookScanAdmission.Scanned scanned){
        var p=prepare(actor,tenant,context,settings,scanned);
        return store.insert(p,null);
    }
    private Payload prepare(VerifiedActor actor,UUID tenant,UUID context,Settings input,
                            ProductWorkbookScanAdmission.Scanned scanned){
        var lifecycle=auth.productPreviewFence(actor,tenant);
        UUID user=actor.userId();
        Objects.requireNonNull(input);Objects.requireNonNull(scanned);
        var c=store.context(tenant,user,context,lifecycle);
        if(!c.id().toString().equals(scanned.marker())||!c.locale().equals(scanned.locale()))
            throw new SecurityException("Template context unavailable");
        var parsed=scanned.parsed();
        boolean hasPrice=parsed.rows().stream().anyMatch(r->r.unitPrice()!=null);
        boolean hasReceipt=parsed.rows().stream().anyMatch(r->r.quantityDelta()!=null&&r.quantityDelta().signum()>0);
        // Admission precedes any domain data reads. No unauthorized diagnostic oracle.
        if(hasPrice)auth.requireForCommand(user,tenant,DomainPermission.CATALOG_PRICE_MANAGE);
        WarehouseStaffScopeService.ProductReceiptFence warehouse=null;
        if(hasReceipt){
            auth.requireForCommand(user,tenant,DomainPermission.INVENTORY_RECEIVE);
            if(input.warehouse()!=null)warehouse=scopes.productReceiptFence(actor,tenant,input.warehouse());
        }
        Instant now=store.now();
        Settings settings=new Settings(input.warehouse(),input.documentRef(),
                hasPrice?(input.validFrom()==null?now:input.validFrom()):null);
        var errors=new Issues(parsed);
        if(hasReceipt&&warehouse!=null&&settings.documentRef()!=null&&store.documentExists(tenant,settings.warehouse(),settings.documentRef()))
            errors.add(0,"documentRef",Code.DOCUMENT_ALREADY_IMPORTED,false);
        if(hasReceipt){
            if(settings.warehouse()==null)errors.add(0,"warehouse",Code.WAREHOUSE_REQUIRED,false);
            if(settings.documentRef()==null)errors.add(0,"documentRef",Code.DOCUMENT_REQUIRED,false);
        }else if(input.warehouse()!=null||input.documentRef()!=null){
            errors.add(0,"settings",Code.SETTINGS_INVALID,false);
        }
        if(!hasPrice&&input.validFrom()!=null)errors.add(0,"validFrom",Code.SETTINGS_INVALID,false);
        // Catalogue owner accepts KZT exact decimal and validFrom, not an offer.
        kz.rm.organization.TenantCurrencyPolicyService.requireKnownCurrency("KZT");
        var skus=parsed.rows().stream().map(ProductWorkbookR1a.ProductRow::sku).filter(Objects::nonNull).toList();
        var existing=catalog.existingSkus(actor,tenant,skus);
        var dictionary=new HashMap<String,CatalogGroupService.Node>();
        for(var node:groups.currentProductDictionary(actor,tenant,1000))dictionary.put(node.code(),node);
        var rows=new ArrayList<Row>();
        for(var row:parsed.rows()){
            if(row.sku()!=null&&existing.contains(row.sku()))errors.add(row.rowNo(),"sku",Code.SKU_ALREADY_EXISTS,false);
            var node=row.groupCode()==null?null:dictionary.get(row.groupCode());
            if(row.groupCode()!=null&&node==null)errors.add(row.rowNo(),"groupCode",Code.GROUP_UNAVAILABLE,false);
            String key=row.sku()!=null&&row.quantityDelta()!=null&&row.quantityDelta().signum()>0
                    &&settings.warehouse()!=null&&settings.documentRef()!=null?
                    receiptKey(tenant,settings.warehouse(),settings.documentRef(),row.sku()):null;
            rows.add(new Row(row.rowNo(),row.sku(),row.title(),row.modelCode(),row.groupCode(),
                node==null?null:node.id(),node==null?null:node.revision(),row.unitPrice(),row.quantityDelta(),key));
        }
        if(!parsed.rows().isEmpty()){
            if(parsed.rows().stream().anyMatch(r->r.unitPrice()==null))errors.add(0,"unitPrice",Code.NO_PRICE,true);
            if(parsed.rows().stream().anyMatch(r->r.quantityDelta()==null))errors.add(0,"quantityDelta",Code.NO_RECEIPT,true);
            errors.add(0,"file",Code.DRAFT_NOT_SELLABLE,true);
        }
        errors.values.sort(Comparator.comparingInt(Issue::rowNo).thenComparing(Issue::field).thenComparing(Issue::code));
        actor.userId();
        // Document format checked here; durable cross-intent uniqueness must be
        // checked/claimed atomically in R1C, not inferred from a manual movement key.
        return new Payload(tenant,user,context,c.locale(),scanned.fileSha256(),settings,lifecycle,
                warehouse,now,now.plusSeconds(1800),rows,errors.values,errors.truncated);
    }
    private static final class Issues {
        final List<Issue> values=new ArrayList<>();boolean truncated;
        Issues(ProductWorkbookR1a.Parsed p){
            truncated=p.truncated();
            for(var issue:p.issues())add(issue.rowNo(),issue.field(),Code.valueOf(issue.code().name()),
                issue.severity()==ProductWorkbookR1a.Severity.WARNING);
        }
        void add(int row,String field,Code code,boolean warning){
            if(values.size()<1000||(row==0&&warning&&values.size()<1003))values.add(new Issue(row,field,code,warning));
            else truncated=true;
        }
    }
    Preview admittedLocked(VerifiedActor actor,UUID tenant,UUID validation){
        var lifecycle=auth.productPreviewFence(actor,tenant);UUID user=actor.userId();
        // Immutable hint is read without a root lock. Owner scope fences precede root lock.
        var hint=store.get(tenant,user,validation,false);var p=hint.payload();
        if(!lifecycle.equals(p.lifecycle()))throw new SecurityException("Preview lifecycle changed");
        if(p.prices()>0)auth.requireForCommand(user,tenant,DomainPermission.CATALOG_PRICE_MANAGE);
        if(p.receipts()>0){
            auth.requireForCommand(user,tenant,DomainPermission.INVENTORY_RECEIVE);
            if(p.settings().warehouse()!=null&&!Objects.equals(p.warehouseFence(),
                    scopes.productReceiptFence(actor,tenant,p.settings().warehouse())))
                throw new SecurityException("Preview warehouse changed");
        }
        var locked=store.get(tenant,user,validation,true);
        if(!hint.payload().equals(locked.payload()))throw new IllegalStateException("PREVIEW_INTEGRITY");
        if((locked.state()==State.READY||locked.state()==State.INVALID)&&!store.now().isBefore(p.expiresAt()))
            locked=store.transition(locked,State.EXPIRED);
        actor.userId();
        return locked;
    }
    public Preview get(VerifiedActor actor,UUID tenant,UUID validation){
        return admittedLocked(actor,tenant,validation);
    }
    public Preview cancel(VerifiedActor actor,UUID tenant,UUID validation,long expectedGeneration){
        var locked=admittedLocked(actor,tenant,validation);
        if(locked.state()==State.CANCELED||locked.state()==State.EXPIRED)return locked;
        if(locked.state()==State.COMMITTED)throw new IllegalStateException("PREVIEW_TERMINAL");
        if(expectedGeneration<1||locked.generation()!=expectedGeneration)throw new IllegalStateException("PREVIEW_CHANGED");
        return store.transition(locked,State.CANCELED);
    }
    /** Reupload same context and effective settings; changed settings require
     * explicit cancellation and a fresh validation. No implicit editing of old plans. */
    public Preview revalidate(VerifiedActor actor,UUID tenant,UUID previous,long generation,
                              ProductWorkbookScanAdmission.Scanned replacement){
        var lifecycle=auth.productPreviewFence(actor,tenant);
        var hint=store.get(tenant,actor.userId(),previous,false);
        if(!lifecycle.equals(hint.payload().lifecycle()))throw new SecurityException("Preview lifecycle changed");
        // Prepare all new owner admission before acquiring old root. Both use
        // the same warehouse, avoiding opposite scope lock order.
        Payload next=prepare(actor,tenant,hint.payload().contextId(),hint.payload().settings(),replacement);
        var locked=admittedLocked(actor,tenant,previous);
        if(locked.generation()!=generation||locked.state()==State.EXPIRED
                ||locked.state()==State.CANCELED||locked.state()==State.SUPERSEDED||locked.state()==State.COMMITTED)
            throw new IllegalStateException("PREVIEW_CHANGED");
        store.transition(locked,State.SUPERSEDED);
        return store.insert(next,previous);
    }
}
