package kz.rm.onboard;

import kz.rm.catalog.*;
import kz.rm.iam.*;
import kz.rm.inventory.AuthenticatedInventoryCommands;
import kz.rm.validation.RmValidationRules;
import kz.rm.validation.SafeTextValidator;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static kz.rm.onboard.ProductPreviewPlan.*;

/** R1C development-only coordinator. Not a bean, route, or release admission.
 * The public test/development entry owns a real Native root transaction and
 * returns a receipt only after the proxied transaction commits.
 */
public final class AtomicProductImport {
    public enum Code { PREVIEW_CHANGED, PREVIEW_EXPIRED, CONFIRMATION_MISMATCH,
        DOCUMENT_ALREADY_IMPORTED, SKU_ALREADY_EXISTS, PLAN_INTEGRITY }
    public static final class Conflict extends IllegalStateException {
        private final Code code;
        public Conflict(Code code){super(code.name());this.code=code;}
        public Code code(){return code;}
    }
    public record Confirmation(UUID validationId,UUID previewId,long generation,String requestKey,
                               String planDigest,String warningsDigest,boolean warningsAccepted) {
        public Confirmation {
            if(validationId==null||previewId==null||generation<1||requestKey==null
                ||!requestKey.matches("[A-Za-z0-9_-]{8,100}")||planDigest==null||!planDigest.matches("[0-9a-f]{64}")
                ||warningsDigest==null||!warningsDigest.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException("Invalid confirmation");
        }
        String fingerprint(){
            return hash(("RM-ONBOARD-CONFIRM/v1\n"+validationId+"\n"+previewId+"\n"+generation+"\n"+
                requestKey+"\n"+planDigest+"\n"+warningsDigest+"\n"+warningsAccepted).getBytes(StandardCharsets.UTF_8));
        }
    }
    private final NativeSessionService sessions;
    private final TenantAuthorization auth;
    private final WarehouseStaffScopeService scopes;
    private final CatalogItemService items;
    private final CatalogQueryService query;
    private final CatalogGroupService groups;
    private final AuthenticatedInventoryCommands inventory;
    private final ProductPreviewRepository plans;
    private final ProductReceiptRepository receipts;
    private final DurableProductPreview previews;
    private final Environment environment;
    public AtomicProductImport(JdbcTemplate jdbc,NativeSessionService sessions,TenantAuthorization auth,
            WarehouseStaffScopeService scopes,CatalogItemService items,CatalogQueryService query,
            CatalogGroupService groups,AuthenticatedInventoryCommands inventory,Environment environment){
        this.sessions=Objects.requireNonNull(sessions);this.auth=Objects.requireNonNull(auth);
        this.scopes=Objects.requireNonNull(scopes);this.items=Objects.requireNonNull(items);
        this.query=Objects.requireNonNull(query);this.groups=Objects.requireNonNull(groups);
        this.inventory=Objects.requireNonNull(inventory);this.environment=Objects.requireNonNull(environment);
        plans=new ProductPreviewRepository(jdbc);receipts=new ProductReceiptRepository(jdbc);
        previews=new DurableProductPreview(jdbc,auth,scopes,query,groups);
    }
    public ProductImportReceipt apply(String nativeToken,UUID tenant,Confirmation confirmation){
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("IMPORT_ROOT_TRANSACTION_REQUIRED");
        return sessions.withActorReadCommitted(nativeToken,actor->execute(actor,tenant,confirmation));
    }
    public ProductImportReceipt resultByRequest(String nativeToken,UUID tenant,String requestKey){
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("IMPORT_ROOT_TRANSACTION_REQUIRED");
        if(requestKey==null||!requestKey.matches("[A-Za-z0-9_-]{8,100}"))throw new IllegalArgumentException("Invalid request key");
        return sessions.withActorReadCommitted(nativeToken,actor->{
            auth.productPreviewFence(actor,tenant);
            var existing=receipts.find(tenant,actor.userId(),requestKey);
            if(existing==null)throw new SecurityException("Result unavailable");
            admitReceipt(actor,tenant,existing);
            return existing.receipt();
        });
    }
    private void admitReceipt(VerifiedActor actor,UUID tenant,ProductReceiptRepository.Stored old){
        UUID user=actor.userId();
        if(old.priceCount()>0)auth.requireForCommand(user,tenant,DomainPermission.CATALOG_PRICE_MANAGE);
        if(old.receiptCount()>0)scopes.productReceiptFence(actor,tenant,old.receipt().warehouse());
        actor.userId();
    }
    private ProductImportReceipt replay(VerifiedActor actor,UUID tenant,Confirmation c,ProductReceiptRepository.Stored old){
        admitReceipt(actor,tenant,old);
        if(!old.confirmation().equals(c.fingerprint()))throw new Conflict(Code.CONFIRMATION_MISMATCH);
        return old.receipt();
    }
    // Package-private so qualification can force a transaction rollback after
    // all effects. No public path that returns success inside an outer TX.
    ProductImportReceipt execute(VerifiedActor actor,UUID tenant,Confirmation c){
        if(!environment.getProperty("rm.mvp.service-mode.enabled",Boolean.class,false))
            throw new SecurityException("Strict MVP service admission required");
        Objects.requireNonNull(c);
        auth.productPreviewFence(actor,tenant);UUID user=actor.userId();
        var previous=receipts.find(tenant,user,c.requestKey());
        if(previous!=null)return replay(actor,tenant,c,previous);
        var locked=previews.admittedLocked(actor,tenant,c.validationId());
        // Second lookup after serialization: another exact-key apply may have
        // committed while this transaction waited. No additional owner writes.
        previous=receipts.find(tenant,user,c.requestKey());
        if(previous!=null)return replay(actor,tenant,c,previous);
        if(locked.state()==State.EXPIRED)throw new Conflict(Code.PREVIEW_EXPIRED);
        if(locked.state()!=State.READY)throw new Conflict(Code.PREVIEW_CHANGED);
        if(!c.previewId().equals(locked.previewId())||c.generation()!=locked.generation()
                ||!c.requestKey().equals(locked.requestKey())||!c.planDigest().equals(locked.planDigest())
                ||!c.warningsDigest().equals(locked.warningsDigest())||!c.warningsAccepted())
            throw new Conflict(Code.CONFIRMATION_MISMATCH);
        Payload p=locked.payload();
        List<Row> ordered=verifyPlan(p,locked.planDigest());
        UUID receiptId=UUID.randomUUID();
        // Document identity is claimed before owner mutation; deferred FK
        // binds it to the same-transaction immutable receipt at commit.
        receipts.claim(p,receiptId,manifest(p,ordered));
        List<String> keys=ordered.stream().map(Row::receiptKey).filter(Objects::nonNull).toList();
        if(!keys.isEmpty())inventory.fenceReceiptRequests(actor,tenant,p.settings().warehouse(),keys);
        var groupIds=ordered.stream().map(Row::groupId).filter(Objects::nonNull).distinct().toList();
        if(!groupIds.isEmpty())groups.fenceCurrentGroups(actor,tenant,groupIds);
        if(!plans.now().isBefore(p.expiresAt()))throw new Conflict(Code.PREVIEW_EXPIRED);
        if(!query.existingSkus(actor,tenant,ordered.stream().map(Row::sku).toList()).isEmpty())
            throw new Conflict(Code.SKU_ALREADY_EXISTS);
        // Exact current group id/revision/code, not label or historical replacement.
        for(Row r:ordered)if(r.groupId()!=null){
            var group=groups.getNode(actor,tenant,r.groupId());
            if(group.kind()!=CatalogItem.Kind.PRODUCT||!group.code().equals(r.groupCode())
                ||group.revision()!=r.groupRevision())throw new Conflict(Code.PLAN_INTEGRITY);
        }
        var actual=new ArrayList<ProductImportReceipt.Row>();
        var executed=new HashSet<String>();
        for(Row r:ordered){
            if(!executed.add(r.sku()))throw new Conflict(Code.PLAN_INTEGRITY);
            var item=items.createDraft(actor,tenant,r.sku(),CatalogItem.Kind.PRODUCT,p.locale(),r.title(),r.modelCode());
            Long assignment=null;
            if(r.groupId()!=null){
                var a=groups.assignCurrent(actor,tenant,item.id(),r.groupId(),0);
                if(!a.groupId().equals(r.groupId())||a.revision()!=1||!a.itemId().equals(item.id()))
                    throw new Conflict(Code.PLAN_INTEGRITY);
                assignment=a.revision();
            }
            if(r.unitPrice()!=null)item=items.addPriceRevision(actor,tenant,item.id(),r.unitPrice(),"KZT",
                p.settings().validFrom(),item.rowVersion());
            // Authoritative owner projection returns actual price revision id.
            var current=query.get(actor,tenant,item.id(),p.settings().validFrom()==null?p.createdAt():p.settings().validFrom());
            if(!current.item().equals(item)||item.state()!=CatalogItem.State.DRAFT||!item.sku().equals(r.sku())
                ||!Objects.equals(item.modelCode(),r.modelCode())||!current.sourceName().equals(r.title())
                ||item.rowVersion()!=(r.unitPrice()==null?0:1))
                throw new Conflict(Code.PLAN_INTEGRITY);
            var price=current.effectivePrice();
            if(r.unitPrice()==null?price!=null:price==null||price.amount().compareTo(r.unitPrice())!=0
                ||!"KZT".equals(price.currency())||!price.validFrom().equals(p.settings().validFrom()))
                throw new Conflict(Code.PLAN_INTEGRITY);
            if(!Objects.equals(current.groupAssignment().groupId(),r.groupId())
                ||current.groupAssignment().revision()!=(assignment==null?0L:assignment))
                throw new Conflict(Code.PLAN_INTEGRITY);
            var movement=r.receiptKey()==null?null:inventory.receive(actor,tenant,p.settings().warehouse(),
                item.id(),r.receiptKey(),r.quantityDelta());
            if((r.receiptKey()!=null&&movement==null)||movement!=null&&(!movement.tenantId().equals(tenant)||!movement.itemId().equals(item.id())
                ||!movement.locationId().equals(p.settings().warehouse())||movement.delta().compareTo(r.quantityDelta())!=0
                ||movement.before().signum()!=0||movement.after().compareTo(r.quantityDelta())!=0))
                throw new Conflict(Code.PLAN_INTEGRITY);
            actual.add(new ProductImportReceipt.Row(r.rowNo(),item.id(),item.sku(),current.sourceName(),
                item.modelCode(),item.rowVersion(),r.groupId(),assignment,price==null?null:price.id(),
                price==null?null:price.amount(),movement==null?null:movement.id(),
                movement==null?null:movement.delta(),movement==null?null:movement.before(),movement==null?null:movement.after()));
        }
        if(executed.size()!=ordered.size()||actual.size()!=p.rows().size()
            ||actual.stream().filter(r->r.priceId()!=null).count()!=p.prices()
            ||actual.stream().filter(r->r.groupId()!=null).count()!=p.groups()
            ||actual.stream().filter(r->r.movementId()!=null).count()!=p.receipts())
            throw new Conflict(Code.PLAN_INTEGRITY);
        actual.sort(Comparator.comparingInt(ProductImportReceipt.Row::rowNo));
        actor.userId();
        var receipt=new ProductImportReceipt(receiptId,locked.validationId(),locked.previewId(),locked.requestKey(),
            locked.planDigest(),locked.warningsDigest(),plans.now(),p.settings().warehouse(),p.settings().documentRef(),
            p.locale(),p.settings().validFrom(),actual);
        receipts.save(locked,receipt,c.fingerprint());
        plans.transition(locked,State.COMMITTED);
        // Return exact persisted representation on first commit and replay.
        var stored=receipts.find(tenant,user,c.requestKey());
        if(stored==null)throw new Conflict(Code.PLAN_INTEGRITY);
        return stored.receipt();
    }
    private static boolean code(String s){return s!=null&&s.matches("[A-Z0-9][A-Z0-9._/-]{0,79}");}
    private static boolean validAmount(BigDecimal n){return n!=null&&RmValidationRules.fitsNumeric19_4(n)&&n.signum()>=0;}
    static List<Row> verifyPlan(Payload p,String expectedDigest){
        if(!p.ready()||!digest(p).equals(expectedDigest)||p.fileDigest()==null||!p.fileDigest().matches("[0-9a-f]{64}")
            ||!Set.of("ru","kk","en").contains(p.locale())||p.lifecycle()==null)
            throw new Conflict(Code.PLAN_INTEGRITY);
        var skus=new HashSet<String>();var rowNos=new HashSet<Integer>();var keys=new HashSet<String>();
        if((p.prices()>0)!=(p.settings().validFrom()!=null)
            ||(p.receipts()>0?(p.settings().warehouse()==null||p.settings().documentRef()==null||p.warehouseFence()==null):
                (p.settings().warehouse()!=null||p.settings().documentRef()!=null||p.warehouseFence()!=null)))
            throw new Conflict(Code.PLAN_INTEGRITY);
        for(Row r:p.rows()){
            if(r.rowNo()<3||r.rowNo()>1002||!rowNos.add(r.rowNo())||!code(r.sku())||!skus.add(r.sku())
                ||r.title()==null||r.title().isBlank()||r.title().length()>240||!r.title().equals(r.title().trim())
                ||(r.modelCode()!=null&&!code(r.modelCode()))||(r.groupCode()==null)!=(r.groupId()==null)
                ||(r.groupId()==null)!=(r.groupRevision()==null)
                ||(r.groupId()!=null&&(!code(r.groupCode())||r.groupRevision()<1))
                ||(r.unitPrice()!=null&&!validAmount(r.unitPrice())))
                throw new Conflict(Code.PLAN_INTEGRITY);
            SafeTextValidator.requireSafe(r.title());
            if(r.quantityDelta()==null){
                if(r.receiptKey()!=null)throw new Conflict(Code.PLAN_INTEGRITY);
            }else if(!validAmount(r.quantityDelta())||r.quantityDelta().signum()<=0||p.receipts()==0
                ||!Objects.equals(r.receiptKey(),receiptKey(p.tenant(),p.settings().warehouse(),p.settings().documentRef(),r.sku()))
                ||!keys.add(r.receiptKey()))throw new Conflict(Code.PLAN_INTEGRITY);
        }
        return p.rows().stream().sorted(Comparator.comparing(Row::sku)).toList();
    }
    private static String manifest(Payload p,List<Row> ordered){
        // SKU syntax cannot contain newlines or the separator; canonical decimal,
        // sorted SKU, independent of row ordering, actor, or workbook bytes.
        var b=new StringBuilder("RM-ONBOARD-DOCUMENT/v1\n");
        for(Row r:ordered)if(r.quantityDelta()!=null)b.append(r.sku()).append('|')
            .append(r.quantityDelta().stripTrailingZeros().toPlainString()).append('\n');
        return hash(b.toString().getBytes(StandardCharsets.UTF_8));
    }
}
