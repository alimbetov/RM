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
}
