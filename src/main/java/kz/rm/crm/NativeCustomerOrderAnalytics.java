package kz.rm.crm;

import kz.rm.iam.NativeSessionService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.Duration;
import java.util.*;

/** Current confirmed buyer attribution; order creation cohort, not revenue or payment history. */
@Service
public class NativeCustomerOrderAnalytics {
    private final NativeSessionService sessions;
    private final CrmBuyerLinkService links;
    private final AuthenticatedCrmQueries crm;
    private final JdbcTemplate jdbc;
    public NativeCustomerOrderAnalytics(NativeSessionService sessions,CrmBuyerLinkService links,
            AuthenticatedCrmQueries crm,JdbcTemplate jdbc){
        this.sessions=sessions;this.links=links;this.crm=crm;this.jdbc=jdbc;
    }
    public enum Coverage { CURRENT_CONFIRMED_LINK, LINK_UNAVAILABLE }
    public record Bucket(String status,String currency,long orderCount,BigDecimal orderAmount,
                         BigDecimal averageOrderAmount,Instant lastOrderCreatedAt){}
    public record Summary(UUID customerId,Instant fromInclusive,Instant toExclusive,Instant observedAt,
                          Coverage coverage,List<Bucket> buckets){}
    public Summary read(String token,UUID tenant,UUID customer,Instant from,Instant to){
        if(from==null||to==null||!from.isBefore(to)||Duration.between(from,to).compareTo(Duration.ofDays(366))>0)
            throw new IllegalArgumentException("Order creation interval must be increasing and at most 366 days");
        UUID buyer=sessions.withActor(token,actor->{
            UUID observed=links.confirmedBuyerForHistory(actor,tenant,customer);
            crm.getCustomer(actor,tenant,customer);
            return observed;
        });
        if(buyer==null)return unavailable(customer,from,to);
        return sessions.withActorAndAccounts(token,Set.of(buyer),actor->{
            UUID current=links.confirmedBuyerForHistory(actor,tenant,customer);
            crm.getCustomer(actor,tenant,customer);
            if(!buyer.equals(current))return unavailable(customer,from,to);
            // Left join distinguishes an eligible link with zero orders from a disappeared link.
            // Both eligibility and aggregate are evaluated in the same SQL statement.
            var rows=jdbc.query("""
                SELECT o.status,o.currency,count(o.id),sum(o.total_amount),max(o.created_at)
                FROM crm.customer_buyer_link l
                JOIN crm.customer c ON c.tenant_id=l.tenant_id AND c.id=l.customer_id
                JOIN public.iam_user_account a ON a.id=l.buyer_user_id AND a.status='ACTIVE'
                LEFT JOIN crm.sales_order o ON o.tenant_id=l.tenant_id AND o.buyer_user_id=l.buyer_user_id
                  AND o.created_at>=? AND o.created_at<?
                WHERE l.tenant_id=? AND l.customer_id=? AND l.buyer_user_id=?
                  AND l.status='CONFIRMED' AND c.status='ACTIVE'
                GROUP BY o.status,o.currency ORDER BY o.status,o.currency
                """,(rs,n)->{
                    long count=rs.getLong(3);
                    BigDecimal amount=rs.getBigDecimal(4);
                    Timestamp last=rs.getTimestamp(5);
                    return new Bucket(rs.getString(1),rs.getString(2),count,amount,
                        count==0||amount==null?null:amount.divide(BigDecimal.valueOf(count),8,RoundingMode.HALF_UP),
                        last==null?null:last.toInstant());
                },Timestamp.from(from),Timestamp.from(to),tenant,customer,buyer);
            if(rows.isEmpty())return unavailable(customer,from,to);
            return new Summary(customer,from,to,Instant.now(),Coverage.CURRENT_CONFIRMED_LINK,
                rows.stream().filter(b->b.orderCount()>0).toList());
        });
    }
    private static Summary unavailable(UUID customer,Instant from,Instant to){
        return new Summary(customer,from,to,Instant.now(),Coverage.LINK_UNAVAILABLE,List.of());
    }
}
