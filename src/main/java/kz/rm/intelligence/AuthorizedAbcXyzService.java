package kz.rm.intelligence;

import kz.rm.iam.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/** Observed, currency-scoped owner facts, never certified demand or autonomous purchasing. */
@Service
public class AuthorizedAbcXyzService {
    private static final int CAPACITY=500;
    private final JdbcTemplate jdbc;
    private final TenantAuthorization authorization;
    private final L3DerivedSeriesService admission;
    AuthorizedAbcXyzService(JdbcTemplate jdbc,TenantAuthorization authorization,L3DerivedSeriesService admission){
        this.jdbc=jdbc;this.authorization=authorization;this.admission=admission;
    }
    public record Item(UUID sku,BigDecimal observedFulfilledAmount,String observedAbc,
        int observedWeeks,int missingWeeks,int observedZeroWeeks,BigDecimal observedCv,String xyz){}
    public record Cell(String abc,String xyz,int skuCount){}
    public record Result(int methodVersion,UUID warehouseId,String currency,Instant fromInclusive,Instant toExclusive,
        DataQuality quality,String reason,String timeBasis,List<Item> items,List<Cell> matrix){}
    private record Weekly(UUID sku,int week,BigDecimal amount,BigDecimal units,long facts,long amountFacts,long unitFacts){}
    @Transactional
    public Result read(VerifiedActor actor,UUID tenant,UUID warehouse,String currency,LocalDate endExclusive){
        if(actor==null||tenant==null||warehouse==null)throw new SecurityException("ABC_XYZ_SCOPE_REQUIRED");
        authorization.requireForCommand(actor.userId(),tenant,DomainPermission.ORGANIZATION_LOCATION_READ);
        if(currency==null||!currency.matches("[A-Z]{3}")||endExclusive==null||endExclusive.getDayOfWeek()!=DayOfWeek.MONDAY
            ||endExclusive.getYear()<1900||endExclusive.getYear()>9999)
            throw new IllegalArgumentException("ABC_XYZ_CLOSED_UTC_WEEK_REQUIRED");
        Currency.getInstance(currency);
        Instant end=endExclusive.atStartOfDay(ZoneOffset.UTC).toInstant(),start=end.minus(Duration.ofDays(84));
        if(end.isAfter(Instant.now()))throw new IllegalArgumentException("ABC_XYZ_OPEN_WINDOW");
        admission.admit(actor,tenant,L3DerivedSeriesService.Metric.FULFILLED_AMOUNT,
            new L3DerivedSeriesService.Filter(null,null,null,List.of(warehouse),currency));
        // Fixed 12 equal-length UTC weeks. A missing row is NOT a measured zero.
        var args=new ArrayList<Object>();
        var tuples=new ArrayList<String>();
        for(int i=0;i<12;i++){
            tuples.add("(CAST(? AS integer),CAST(? AS timestamp with time zone),CAST(? AS timestamp with time zone))");
            args.add(i);args.add(Timestamp.from(start.plus(Duration.ofDays(7L*i))));
            args.add(Timestamp.from(start.plus(Duration.ofDays(7L*(i+1)))));
        }
        args.add(tenant);args.add(warehouse);args.add(currency);args.add(CAPACITY*12+1);
        var rows=jdbc.query("""
            WITH weeks(ordinal,from_at,to_at) AS (VALUES %s)
            SELECT s.sku_id,w.ordinal,sum(s.amount),sum(s.product_order_units),
                   count(*),count(s.amount),count(s.product_order_units)
            FROM weeks w JOIN crm.int_l2_expected_source s ON s.event_at>=w.from_at AND s.event_at<w.to_at
            WHERE s.tenant_id=? AND s.warehouse_id=? AND s.currency=?
              AND s.stream_code='FULFILLED' AND s.item_kind='PRODUCT'
            GROUP BY s.sku_id,w.ordinal ORDER BY s.sku_id,w.ordinal LIMIT ?
            """.formatted(String.join(",",tuples)),(rs,n)->new Weekly(rs.getObject(1,UUID.class),rs.getInt(2),
                rs.getBigDecimal(3),rs.getBigDecimal(4),rs.getLong(5),rs.getLong(6),rs.getLong(7)),args.toArray());
        if(rows.isEmpty())return unavailable(warehouse,currency,start,end,"NO_OBSERVED_FULFILLMENT");
        if(rows.size()>CAPACITY*12)return unavailable(warehouse,currency,start,end,"POPULATION_CAPACITY");
        var amounts=new HashMap<UUID,BigDecimal>();
        var weeks=new HashMap<UUID,List<BigDecimal>>();
        for(var row:rows){
            if(row.sku()==null||row.amount()==null||row.amountFacts()!=row.facts()||row.amount().signum()<0
                ||row.units()!=null&&row.units().signum()<0)
                return unavailable(warehouse,currency,start,end,"INCOMPLETE_OR_INVALID_SOURCE");
            amounts.merge(row.sku(),row.amount(),BigDecimal::add);
            weeks.computeIfAbsent(row.sku(),id->new ArrayList<>(Collections.nCopies(12,null)))
                .set(row.week(),row.unitFacts()==row.facts()?row.units():null);
        }
        if(amounts.size()>CAPACITY)return unavailable(warehouse,currency,start,end,"POPULATION_CAPACITY");
        // Existing source parity is not historical coverage. Do not enable XYZ on a
        // caller assertion, number of rows, or elapsed weeks alone.
        var classified=AbcXyzClassifier.classify(amounts.entrySet().stream()
            .map(e->new AbcXyzClassifier.Input(e.getKey(),e.getValue(),weeks.get(e.getKey()))).toList(),false);
        var items=classified.stream().map(r->new Item(r.sku(),r.observedAmount(),r.observedAbc().name(),
            r.observedWeeks(),12-r.observedWeeks(),
            (int)weeks.get(r.sku()).stream().filter(v->v!=null&&v.signum()==0).count(),
            r.observedCv(),r.xyz().name())).toList();
        var matrix=new ArrayList<Cell>();
        for(var abc:AbcXyzClassifier.Abc.values())for(var xyz:AbcXyzClassifier.Xyz.values())
            matrix.add(new Cell(abc.name(),xyz.name(),(int)items.stream()
                .filter(i->i.observedAbc().equals(abc.name())&&i.xyz().equals(xyz.name())).count()));
        return new Result(AbcXyzClassifier.VERSION,warehouse,currency,start,end,DataQuality.PARTIAL,
            "OBSERVED_POPULATION_ONLY_HISTORICAL_DEMAND_UNQUALIFIED","UTC_FIXED_7_DAY_FULFILLMENT",items,List.copyOf(matrix));
    }
    private static Result unavailable(UUID warehouse,String currency,Instant start,Instant end,String reason){
        return new Result(AbcXyzClassifier.VERSION,warehouse,currency,start,end,DataQuality.MISSING,reason,
            "UTC_FIXED_7_DAY_FULFILLMENT",List.of(),List.of());
    }
}
