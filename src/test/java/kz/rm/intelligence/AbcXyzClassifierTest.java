package kz.rm.intelligence;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

class AbcXyzClassifierTest {
    private static BigDecimal d(String v){return new BigDecimal(v);}
    private static AbcXyzClassifier.Input input(int id,String amount,List<BigDecimal> units){
        return new AbcXyzClassifier.Input(new UUID(0,id),d(amount),units);
    }
    @Test void stableTiesAndExactCumulativeBoundaries(){
        var units=Collections.nCopies(12,d("1"));
        var result=AbcXyzClassifier.classify(List.of(input(4,"5",units),input(2,"15",units),
            input(1,"80",units),input(3,"0",units)),true);
        assertThat(result.stream().map(r->r.observedAbc().name()).toList()).containsExactly("A","B","C","UNKNOWN");
        assertThat(result.stream().map(r->r.xyz().name()).toList()).containsOnly("X");
        var ties=AbcXyzClassifier.classify(List.of(input(2,"40",units),input(1,"40",units),input(3,"20",units)),true);
        assertThat(ties.stream().map(r->r.observedAbc().name()).toList()).containsExactly("A","A","B");
    }
    @Test void exactPopulationCvAndCoverageGate(){
        var units=new ArrayList<BigDecimal>();
        for(int i=0;i<12;i++)units.add(d(i%2==0?"9":"11"));
        var row=AbcXyzClassifier.classify(List.of(input(1,"10",units)),true).getFirst();
        assertThat(row.observedCv()).isEqualByComparingTo("0.1");
        assertThat(row.xyz()).isEqualTo(AbcXyzClassifier.Xyz.X);
        assertThat(AbcXyzClassifier.classify(List.of(input(1,"10",units)),false).getFirst().xyz())
            .isEqualTo(AbcXyzClassifier.Xyz.UNKNOWN);
        units.set(0,null);
        var missing=AbcXyzClassifier.classify(List.of(input(1,"10",units)),true).getFirst();
        assertThat(missing.observedWeeks()).isEqualTo(11);
        assertThat(missing.observedCv()).isNull();
        assertThat(missing.xyz()).isEqualTo(AbcXyzClassifier.Xyz.UNKNOWN);
    }
    @Test void yZAndZeroMean(){
        var y=new ArrayList<BigDecimal>();var z=new ArrayList<BigDecimal>();
        for(int i=0;i<12;i++){y.add(d(i%2==0?"3":"5"));z.add(d(i%2==0?"0":"2"));}
        var rows=AbcXyzClassifier.classify(List.of(input(1,"30",y),input(2,"20",z),
            input(3,"10",Collections.nCopies(12,BigDecimal.ZERO))),true);
        assertThat(rows.stream().map(r->r.xyz().name()).toList()).containsExactly("Y","Z","UNKNOWN");
    }

    @Test void historicalCoverageLifecycleRejectsGapsStaleAndForeignEvidence(){
        var scope=new FulfillmentCoverageLifecycle.Scope(new UUID(0,11),new UUID(0,12),"KZT",
            java.time.LocalDate.of(2026,11,30));
        var revision=new FulfillmentCoverageLifecycle.Revision(17,3);
        var epoch=new UUID(0,13);
        var sku=new UUID(0,14);var inactive=new UUID(0,15);
        var capture=new FulfillmentCoverageLifecycle.Capture(epoch,scope,scope.from(),scope.until());
        var weeks=new ArrayList<FulfillmentCoverageLifecycle.Week>();
        for(int i=0;i<12;i++)weeks.add(new FulfillmentCoverageLifecycle.Week(epoch,scope,revision,
            scope.week(i),scope.week(i+1),Set.of(sku,inactive),
            i==0?Map.of():Map.of(sku,d("3")),0,0));
        var now=scope.until().plusSeconds(1);
        var ready=FulfillmentCoverageLifecycle.evaluate(scope,revision,now,capture,weeks);
        assertThat(ready.state()).isEqualTo(FulfillmentCoverageLifecycle.State.CURRENT_CANDIDATE);
        assertThat(ready.units().get(sku)).containsExactly(d("0"),d("3"),d("3"),d("3"),d("3"),d("3"),
            d("3"),d("3"),d("3"),d("3"),d("3"),d("3"));
        assertThat(ready.units().get(inactive)).hasSize(12).containsOnly(BigDecimal.ZERO);
        assertThat(FulfillmentCoverageLifecycle.evaluate(scope,revision,now,null,weeks).state())
            .isEqualTo(FulfillmentCoverageLifecycle.State.UNPROVEN);
        var lateStart=new FulfillmentCoverageLifecycle.Capture(epoch,scope,scope.from().plusSeconds(1),scope.until());
        assertThat(FulfillmentCoverageLifecycle.evaluate(scope,revision,now,lateStart,weeks).state())
            .isEqualTo(FulfillmentCoverageLifecycle.State.CAPTURE_GAP);
        assertThat(FulfillmentCoverageLifecycle.evaluate(scope,revision,scope.until().minusSeconds(1),capture,weeks).state())
            .isEqualTo(FulfillmentCoverageLifecycle.State.CAPTURE_GAP);
        for(var stale:List.of(new FulfillmentCoverageLifecycle.Revision(18,3),
            new FulfillmentCoverageLifecycle.Revision(17,4))){
            var rejected=FulfillmentCoverageLifecycle.evaluate(scope,stale,now,capture,weeks);
            assertThat(rejected.state()).isEqualTo(FulfillmentCoverageLifecycle.State.STALE);
            assertThat(rejected.units()).isEmpty();
        }
        assertThat(FulfillmentCoverageLifecycle.evaluate(scope,revision,now,capture,weeks.subList(1,12)).state())
            .isEqualTo(FulfillmentCoverageLifecycle.State.WEEK_GAP);
        var changed=new ArrayList<>(weeks);changed.set(0,weeks.get(1));
        assertThat(FulfillmentCoverageLifecycle.evaluate(scope,revision,now,capture,changed).state())
            .isEqualTo(FulfillmentCoverageLifecycle.State.WEEK_GAP);
        var foreign=new FulfillmentCoverageLifecycle.Scope(new UUID(0,99),scope.warehouse(),"KZT",scope.endExclusive());
        changed.set(0,new FulfillmentCoverageLifecycle.Week(epoch,foreign,revision,scope.week(0),scope.week(1),
            Set.of(sku,inactive),Map.of(),0,0));
        assertThat(FulfillmentCoverageLifecycle.evaluate(scope,revision,now,capture,changed).state())
            .isEqualTo(FulfillmentCoverageLifecycle.State.SCOPE_MISMATCH);
        changed.set(0,new FulfillmentCoverageLifecycle.Week(epoch,scope,revision,scope.week(0),scope.week(1),
            Set.of(sku,inactive),Map.of(),1,0));
        assertThat(FulfillmentCoverageLifecycle.evaluate(scope,revision,now,capture,changed).state())
            .isEqualTo(FulfillmentCoverageLifecycle.State.SOURCE_MISMATCH);
        changed.set(0,new FulfillmentCoverageLifecycle.Week(epoch,scope,revision,scope.week(0),scope.week(1),
            Set.of(sku),Map.of(),0,0));
        var incomplete=FulfillmentCoverageLifecycle.evaluate(scope,revision,now,capture,changed);
        assertThat(incomplete.state()).isEqualTo(FulfillmentCoverageLifecycle.State.POPULATION_INCOMPLETE);
        assertThat(incomplete.units()).isEmpty();
        // A proof is bound to the whole scope, not merely tenant and time.
        for(var wrongScope:List.of(
            new FulfillmentCoverageLifecycle.Scope(scope.tenant(),new UUID(0,98),"KZT",scope.endExclusive()),
            new FulfillmentCoverageLifecycle.Scope(scope.tenant(),scope.warehouse(),"USD",scope.endExclusive()),
            new FulfillmentCoverageLifecycle.Scope(scope.tenant(),scope.warehouse(),"KZT",scope.endExclusive().plusWeeks(1)))){
            var wrongCapture=new FulfillmentCoverageLifecycle.Capture(epoch,wrongScope,scope.from(),scope.until());
            var denied=FulfillmentCoverageLifecycle.evaluate(scope,revision,now,wrongCapture,weeks);
            assertThat(denied.state()).isEqualTo(FulfillmentCoverageLifecycle.State.SCOPE_MISMATCH);
            assertThat(denied.units()).isEmpty();
        }
        changed=new ArrayList<>(weeks);
        changed.set(0,new FulfillmentCoverageLifecycle.Week(new UUID(0,97),scope,revision,
            scope.week(0),scope.week(1),Set.of(sku,inactive),Map.of(),0,0));
        var mixedEpoch=FulfillmentCoverageLifecycle.evaluate(scope,revision,now,capture,changed);
        assertThat(mixedEpoch.state()).isEqualTo(FulfillmentCoverageLifecycle.State.SCOPE_MISMATCH);
        assertThat(mixedEpoch.units()).isEmpty();
        changed.set(0,new FulfillmentCoverageLifecycle.Week(epoch,scope,revision,
            scope.week(0),scope.week(1),Set.of(sku,inactive),Map.of(),0,1));
        var populationMismatch=FulfillmentCoverageLifecycle.evaluate(scope,revision,now,capture,changed);
        assertThat(populationMismatch.state()).isEqualTo(FulfillmentCoverageLifecycle.State.POPULATION_INCOMPLETE);
        assertThat(populationMismatch.units()).isEmpty();
        var shortCapture=new FulfillmentCoverageLifecycle.Capture(epoch,scope,scope.from(),scope.until().minusSeconds(1));
        var shortProof=FulfillmentCoverageLifecycle.evaluate(scope,revision,now,shortCapture,weeks);
        assertThat(shortProof.state()).isEqualTo(FulfillmentCoverageLifecycle.State.CAPTURE_GAP);
        assertThat(shortProof.units()).isEmpty();
    }
}
