package kz.rm.intelligence;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/**
 * Internal candidate evidence evaluator for FF-03. No persistence, writer,
 * HTTP admission or production trust is implied by these value objects.
 * Only a future qualified owner-side writer may construct authoritative
 * evidence; caller assertions and projection parity alone are insufficient.
 */
final class FulfillmentCoverageLifecycle {
    static final int WEEKS=12, CAPACITY=500;
    enum State {
        UNPROVEN, SCOPE_MISMATCH, CAPTURE_GAP, STALE, WEEK_GAP,
        SOURCE_MISMATCH, POPULATION_INCOMPLETE, CURRENT_CANDIDATE
    }

    record Scope(UUID tenant,UUID warehouse,String currency,LocalDate endExclusive) {
        Scope {
            Objects.requireNonNull(tenant);Objects.requireNonNull(warehouse);
            Objects.requireNonNull(endExclusive);
            if(currency==null||!currency.matches("[A-Z]{3}")||
                endExclusive.getDayOfWeek()!=DayOfWeek.MONDAY||
                endExclusive.getYear()<1900||endExclusive.getYear()>9999)
                throw new IllegalArgumentException("FULFILLMENT_COVERAGE_SCOPE");
            Currency.getInstance(currency);
        }
        Instant until(){return endExclusive.atStartOfDay(ZoneOffset.UTC).toInstant();}
        Instant from(){return until().minus(Duration.ofDays(7L*WEEKS));}
        Instant week(int ordinal){return from().plus(Duration.ofDays(7L*ordinal));}
    }

    // Assortment revision is independent of the existing owner-source journal.
    // It must come from a separately qualified historical population authority.
    record Revision(long source,long assortment) {
        Revision {
            if(source<0||assortment<0)throw new IllegalArgumentException("FULFILLMENT_COVERAGE_REVISION");
        }
    }

    record Capture(UUID epoch,Scope scope,Instant startedAt,Instant coveredUntil) {
        Capture {
            Objects.requireNonNull(epoch);Objects.requireNonNull(scope);
            Objects.requireNonNull(startedAt);Objects.requireNonNull(coveredUntil);
            if(!startedAt.isBefore(coveredUntil))throw new IllegalArgumentException("FULFILLMENT_CAPTURE_INTERVAL");
        }
    }

    record Week(UUID epoch,Scope scope,Revision revision,Instant from,Instant until,
                Set<UUID> eligible,Map<UUID,BigDecimal> observed,long sourceMismatches,
                long populationMismatches) {
        Week {
            Objects.requireNonNull(epoch);Objects.requireNonNull(scope);Objects.requireNonNull(revision);
            Objects.requireNonNull(from);Objects.requireNonNull(until);
            eligible=Set.copyOf(eligible);observed=Map.copyOf(observed);
            if(sourceMismatches<0||populationMismatches<0||!from.isBefore(until)
                ||eligible.size()>CAPACITY||observed.size()>CAPACITY
                ||observed.values().stream().anyMatch(v->v.signum()<0))
                throw new IllegalArgumentException("FULFILLMENT_WEEK_EVIDENCE");
        }
    }

    record Assessment(State state,Map<UUID,List<BigDecimal>> units) {
        Assessment {
            Objects.requireNonNull(state);
            var copy=new HashMap<UUID,List<BigDecimal>>();
            units.forEach((sku,series)->copy.put(sku,List.copyOf(series)));
            units=Map.copyOf(copy);
            if(state!=State.CURRENT_CANDIDATE&&!units.isEmpty())
                throw new IllegalArgumentException("FULFILLMENT_UNPROVEN_UNITS");
        }
    }

    /**
     * Conservative first version: all admitted SKUs must be eligible for all
     * twelve complete weeks. No manufactured history for a newly listed item.
     * A missing observation becomes zero only inside a complete candidate.
     * Any revision change invalidates the whole window, even an unrelated late
     * commit. This is a candidate check, not an authority or admission permit.
     */
    static Assessment evaluate(Scope scope,Revision current,Instant snapshotAt,
                               Capture capture,List<Week> weeks) {
        Objects.requireNonNull(scope);Objects.requireNonNull(current);Objects.requireNonNull(snapshotAt);
        if(capture==null||weeks==null)return denied(State.UNPROVEN);
        if(!scope.equals(capture.scope()))return denied(State.SCOPE_MISMATCH);
        if(capture.startedAt().isAfter(scope.from())||capture.coveredUntil().isBefore(scope.until())
            ||capture.coveredUntil().isAfter(snapshotAt)||scope.until().isAfter(snapshotAt))
            return denied(State.CAPTURE_GAP);
        if(weeks.size()!=WEEKS)return denied(State.WEEK_GAP);
        var byStart=new HashMap<Instant,Week>();
        for(var week:weeks){
            if(week==null)return denied(State.WEEK_GAP);
            if(!scope.equals(week.scope())||!capture.epoch().equals(week.epoch()))
                return denied(State.SCOPE_MISMATCH);
            if(!current.equals(week.revision()))return denied(State.STALE);
            if(week.sourceMismatches()!=0)return denied(State.SOURCE_MISMATCH);
            if(week.populationMismatches()!=0||!week.eligible().containsAll(week.observed().keySet()))
                return denied(State.POPULATION_INCOMPLETE);
            if(byStart.putIfAbsent(week.from(),week)!=null)return denied(State.WEEK_GAP);
        }
        Set<UUID> population=null;
        var series=new HashMap<UUID,List<BigDecimal>>();
        for(int i=0;i<WEEKS;i++){
            var week=byStart.get(scope.week(i));
            if(week==null||!week.until().equals(scope.week(i+1)))return denied(State.WEEK_GAP);
            if(population==null)population=week.eligible();
            else if(!population.equals(week.eligible()))return denied(State.POPULATION_INCOMPLETE);
            for(UUID sku:population)
                series.computeIfAbsent(sku,k->new ArrayList<>())
                    .add(week.observed().getOrDefault(sku,BigDecimal.ZERO));
        }
        return new Assessment(State.CURRENT_CANDIDATE,series);
    }

    private static Assessment denied(State state){return new Assessment(state,Map.of());}
}
