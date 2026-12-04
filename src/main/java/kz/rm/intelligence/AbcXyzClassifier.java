package kz.rm.intelligence;

import java.math.*;
import java.util.*;

/** Method v1: positive observed fulfillment amount, tie groups, population CV. */
final class AbcXyzClassifier {
    static final int VERSION=1,WEEKS=12;
    enum Abc { A,B,C,UNKNOWN }
    enum Xyz { X,Y,Z,UNKNOWN }
    record Input(UUID sku,BigDecimal amount,List<BigDecimal> weeklyUnits){}
    record Row(UUID sku,BigDecimal observedAmount,Abc observedAbc,int observedWeeks,BigDecimal observedCv,Xyz xyz){}
    static List<Row> classify(List<Input> inputs,boolean completeHistory){
        var seen=new HashSet<UUID>();
        for(var input:inputs){
            if(input.sku()==null||!seen.add(input.sku())||input.amount()==null||input.amount().signum()<0||
                input.weeklyUnits().size()!=WEEKS||input.weeklyUnits().stream().anyMatch(v->v!=null&&v.signum()<0))
                throw new IllegalArgumentException("ABC_XYZ_INVALID_OBSERVATION");
        }
        var sorted=inputs.stream().sorted(Comparator.comparing(Input::amount).reversed().thenComparing(Input::sku)).toList();
        BigDecimal total=sorted.stream().map(Input::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
        BigDecimal cumulative=BigDecimal.ZERO,prior=null;
        Abc current=Abc.UNKNOWN;
        var rows=new ArrayList<Row>();
        for(var input:sorted){
            if(input.amount().signum()==0)current=Abc.UNKNOWN;
            else if(prior==null||prior.compareTo(input.amount())!=0){
                current=cumulative.compareTo(total.multiply(new BigDecimal("0.80")))<0?Abc.A:
                    cumulative.compareTo(total.multiply(new BigDecimal("0.95")))<0?Abc.B:Abc.C;
            }
            prior=input.amount();cumulative=cumulative.add(prior);
            int observed=(int)input.weeklyUnits().stream().filter(Objects::nonNull).count();
            BigDecimal cv=null;Xyz xyz=Xyz.UNKNOWN;
            if(observed==WEEKS){
                BigDecimal sum=input.weeklyUnits().stream().reduce(BigDecimal.ZERO,BigDecimal::add);
                if(sum.signum()>0){
                    BigDecimal squares=input.weeklyUnits().stream().map(v->v.multiply(v)).reduce(BigDecimal.ZERO,BigDecimal::add);
                    BigDecimal denominator=sum.multiply(sum);
                    BigDecimal numerator=squares.multiply(BigDecimal.valueOf(WEEKS)).subtract(denominator);
                    cv=numerator.divide(denominator,MathContext.DECIMAL128).sqrt(MathContext.DECIMAL128).setScale(8,RoundingMode.HALF_UP);
                    if(completeHistory)xyz=numerator.compareTo(denominator.multiply(new BigDecimal("0.01")))<=0?Xyz.X:
                        numerator.compareTo(denominator.multiply(new BigDecimal("0.0625")))<=0?Xyz.Y:Xyz.Z;
                }
            }
            rows.add(new Row(input.sku(),input.amount(),current,observed,cv,xyz));
        }
        return List.copyOf(rows);
    }
}
