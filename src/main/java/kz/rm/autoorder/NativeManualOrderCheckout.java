package kz.rm.autoorder;

import kz.rm.crm.AuthenticatedCrmQueries;
import kz.rm.iam.EmailIdentityService;
import kz.rm.iam.NativeSessionService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Native seller composition. The first transaction is an authorized hint only.
 * No CRM workspace lock survives into the second transaction. The final
 * transaction acquires email stripe, sorted accounts, checkout stripe and
 * exclusive workspace before fresh RBAC/CRM admission and owner writes.
 */
@Service
public class NativeManualOrderCheckout {
    public record Line(UUID offerId,int quantity,long expectedOfferVersion) {}
    private final NativeSessionService sessions;
    private final AuthenticatedCrmQueries crm;
    private final EmailIdentityService emails;
    private final AutoOrderService orders;
    private final TransactionTemplate transactions;

    public NativeManualOrderCheckout(NativeSessionService sessions,AuthenticatedCrmQueries crm,
            EmailIdentityService emails,AutoOrderService orders,PlatformTransactionManager manager){
        this.sessions=sessions;this.crm=crm;this.emails=emails;this.orders=orders;
        this.transactions=new TransactionTemplate(manager);
    }

    @Transactional(propagation=Propagation.NEVER)
    public AutoOrderService.CheckoutResult create(String token,UUID tenant,UUID customer,UUID contact,
            long expectedContactVersion,String requestKey,List<Line> lines){
        if(tenant==null||customer==null||contact==null||expectedContactVersion<0||lines==null||lines.isEmpty()
                ||lines.size()>100||requestKey==null||!requestKey.matches("[A-Za-z0-9_-]{8,100}"))
            throw new IllegalArgumentException("Invalid manual order");
        var unique=new java.util.HashSet<UUID>();
        for(Line line:lines){
            if(line==null||line.offerId()==null||line.quantity()<1||line.quantity()>1000
                    ||line.expectedOfferVersion()<0||!unique.add(line.offerId()))
                throw new IllegalArgumentException("Invalid or duplicate manual offer");
        }
        var snapshot=List.copyOf(lines);
        String email=sessions.withActor(token,actor->{
            var selected=crm.manualOrderContact(actor,tenant,customer,contact);
            if(selected.rowVersion()!=expectedContactVersion)
                throw new IllegalArgumentException("Manual order contact changed");
            return emails.normalize(selected.email());
        });
        return transactions.execute(status->{
            UUID hint=emails.lockManualCheckoutAccountHint(email);
            return sessions.withActorAndAccounts(token,hint==null?Set.of():Set.of(hint),actor->
                orders.checkoutManual(actor,tenant,customer,contact,expectedContactVersion,
                    email,hint,requestKey,snapshot,crm));
        });
    }
}
