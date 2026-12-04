package kz.rm.crm;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.*;
import kz.rm.http.BusinessHttpPage;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/intelligence/customers")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class CustomerIntelligenceController {
    private final NativeSessionService sessions;
    private final AuthenticatedCrmQueries crm;
    private final CrmInteractionService interactions;
    private final CrmBuyerLinkService links;
    private final NativeBuyerOrderHistory orderHistory;
    private final NativeCustomerOrderAnalytics analytics;
    private final CrmContractService contracts;
    private final NativeCustomerActivityTimeline timeline;
    private final kz.rm.tasks.TaskCrmFollowupService followups;
    public CustomerIntelligenceController(NativeSessionService sessions,AuthenticatedCrmQueries crm,
            CrmInteractionService interactions,CrmBuyerLinkService links, NativeBuyerOrderHistory orderHistory,NativeCustomerOrderAnalytics analytics,CrmContractService contracts,kz.rm.tasks.TaskCrmFollowupService followups,NativeCustomerActivityTimeline timeline){
        this.sessions=sessions;this.crm=crm;this.interactions=interactions;this.links=links;
        this.orderHistory=orderHistory;this.analytics=analytics;this.contracts=contracts;this.followups=followups;this.timeline=timeline;
    }
    public record Overview(CrmCustomerService.Customer customer,
        BusinessHttpPage<CrmInteractionService.Interaction> interactions,
        CrmBuyerLinkService.Link buyerLink) {}
    @GetMapping("/{customerId}/overview")
    public Overview overview(HttpServletRequest request,@PathVariable UUID tenantId,@PathVariable UUID customerId,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size){
        return sessions.withActor(NativeSessionCookie.require(request),actor->new Overview(
            crm.getCustomer(actor,tenantId,customerId),
            BusinessHttpPage.from(interactions.search(actor,tenantId,customerId,null,null,page,size)),
            links.linkForCustomer(actor,tenantId,customerId)));
    }
    // Explicit observed buyer is a lock hint only, never authority.
    @GetMapping("/{customerId}/orders")
    public List<CrmBuyerLinkService.BuyerOrder> orders(HttpServletRequest request,@PathVariable UUID tenantId,
            @PathVariable UUID customerId,@RequestParam UUID expectedBuyerUserId,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int limit){
        return orderHistory.read(NativeSessionCookie.require(request),tenantId,customerId,expectedBuyerUserId,limit);
    }
    @GetMapping("/{customerId}/order-summary")
    public NativeCustomerOrderAnalytics.Summary orderSummary(HttpServletRequest request,@PathVariable UUID tenantId,
            @PathVariable UUID customerId,@RequestParam java.time.Instant from,@RequestParam java.time.Instant to){
        return analytics.read(NativeSessionCookie.require(request),tenantId,customerId,from,to);
    }
    @GetMapping("/{customerId}/contracts")
    public BusinessHttpPage<CrmContractService.Contract> contracts(HttpServletRequest request,@PathVariable UUID tenantId,
            @PathVariable UUID customerId,@RequestParam java.time.LocalDate asOf,
            @RequestParam(defaultValue="0") @PositiveOrZero int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size){
        return sessions.withActor(NativeSessionCookie.require(request),actor->{
            crm.getCustomer(actor,tenantId,customerId);
            return BusinessHttpPage.from(contracts.list(actor,tenantId,customerId,asOf,30,page,size));
        });
    }
    @GetMapping("/{customerId}/tasks")
    public kz.rm.tasks.TaskCrmFollowupService.CustomerTaskPage customerTasks(HttpServletRequest request,
            @PathVariable UUID tenantId,@PathVariable UUID customerId,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int limit,
            @RequestParam(required=false) UUID afterTaskId){
        return sessions.withActor(NativeSessionCookie.require(request),actor->{
            crm.getCustomer(actor,tenantId,customerId);
            return followups.listCustomerMine(actor,tenantId,customerId,limit,afterTaskId);
        });
    }
    @GetMapping("/{customerId}/activity")
    public NativeCustomerActivityTimeline.Page activity(HttpServletRequest request,@PathVariable UUID tenantId,
            @PathVariable UUID customerId,@RequestParam java.time.Instant from,@RequestParam java.time.Instant to,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int limit,
            @RequestParam(required=false) java.time.Instant afterAt,
            @RequestParam(required=false) NativeCustomerActivityTimeline.Source afterSource,
            @RequestParam(required=false) UUID afterId){
        return timeline.read(NativeSessionCookie.require(request),tenantId,customerId,from,to,limit,afterAt,afterSource,afterId);
    }
}
