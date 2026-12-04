package kz.rm.onboard;

import kz.rm.catalog.CatalogGroupService;
import kz.rm.iam.DomainPermission;
import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import java.util.Objects;
import java.util.UUID;

/** Development-only, explicitly constructed owner adapter. No Spring bean or
 * controller. Context never grants authority; future persisted intent binds
 * tenant, actor, locale, marker, expiry and settings, and re-admits on use. */
public final class AuthorizedProductWorkbookContext {
    private final TenantAuthorization authorization;
    private final CatalogGroupService groups;
    private final ProductWorkbookR1a codec;
    public AuthorizedProductWorkbookContext(TenantAuthorization authorization,CatalogGroupService groups){
        this.authorization=Objects.requireNonNull(authorization);
        this.groups=Objects.requireNonNull(groups);
        this.codec=new ProductWorkbookR1a();
    }
    /** Immutable server-only metadata. Do not deserialize from a client. */
    public static final class Issued {
        private final UUID tenant,actor;
        private final ProductWorkbookR1a.TemplateContext context;
        private Issued(UUID tenant,UUID actor,ProductWorkbookR1a.TemplateContext context){
            this.tenant=tenant;this.actor=actor;this.context=context;
        }
        public String marker(){return context.marker();}
        public String locale(){return context.locale();}
    }
    public Issued issue(VerifiedActor actor,UUID tenant,String locale){
        UUID user=admit(actor,tenant);
        if(!java.util.Set.of("ru","kk","en").contains(Objects.requireNonNull(locale)))
            throw new IllegalArgumentException("Invalid locale");
        return new Issued(tenant,user,context(actor,tenant,locale,UUID.randomUUID().toString()));
    }
    public byte[] template(VerifiedActor actor,UUID tenant,Issued issued){
        check(actor,tenant,issued);
        // Always fetch current tenant dictionary after current admission.
        return codec.template(context(actor,tenant,issued.locale(),issued.marker()));
    }
    public byte[] errors(VerifiedActor actor,UUID tenant,Issued issued,byte[] structurallyAdmittedInput){
        check(actor,tenant,issued);
        return codec.errorWorkbook(structurallyAdmittedInput,
            context(actor,tenant,issued.locale(),issued.marker()));
    }
    private UUID admit(VerifiedActor actor,UUID tenant){
        if(actor==null||tenant==null||!actor.isNativeSession())
            throw new SecurityException("Native admitted transaction required");
        UUID user=actor.userId();
        // Both permissions are denied by legacy fallback; no implicit OWNER grant.
        authorization.requireForCommand(user,tenant,DomainPermission.CATALOG_READ);
        authorization.requireForCommand(user,tenant,DomainPermission.CATALOG_WRITE);
        return user;
    }
    private void check(VerifiedActor actor,UUID tenant,Issued issued){
        UUID user=admit(actor,tenant);
        if(issued==null||!tenant.equals(issued.tenant)||!user.equals(issued.actor))
            throw new SecurityException("Template context unavailable");
    }
    private ProductWorkbookR1a.TemplateContext context(VerifiedActor actor,UUID tenant,String locale,String marker){
        var nodes=groups.currentProductDictionary(actor,tenant,ProductWorkbookR1a.MAX_ROWS);
        var dictionary=nodes.stream().map(n->new ProductWorkbookR1a.Group(n.code(),n.label())).toList();
        actor.userId();
        return new ProductWorkbookR1a.TemplateContext(locale,marker,dictionary);
    }
}
