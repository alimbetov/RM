package kz.rm.inventory;

import kz.rm.inventory.dto.StockBalanceDto;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.UUID;
import static kz.rm.inventory.InventorySignalEvaluator.*;
import static org.junit.jupiter.api.Assertions.*;

/** Independent interval truth table; no synthetic input is live owner admission. */
class InventorySignalEvaluatorTest {
    private final UUID tenant=UUID.randomUUID(), item=UUID.randomUUID(), location=UUID.randomUUID();
    private final Basis basis=new Basis(tenant,item,"TEST_UNIT",1);
    private final Policy policy=new Policy(basis,location,bd("30"),bd("100"),bd("110"));
    private static BigDecimal bd(String v){return new BigDecimal(v);}
    private Observation observation(BigDecimal available){
        return new Observation(new StockBalanceDto(tenant,location,item,available.add(BigDecimal.TEN),BigDecimal.TEN,available,0),basis,Quality.READY);
    }
    @Test void exactIntervalsAndInitialObservation(){
        Severity N=Severity.NORMAL,W=Severity.WARNING,C=Severity.CRITICAL;
        Severity[] previous={null,N,W,C};
        Severity[][] expected={{C,C,C,C},{W,W,W,C},{N,N,W,W},{N,N,N,N}};
        String[][] values={{"0","29.9999","30"},{"30.0001","99.9999","100"},{"100.0001","105","109.9999"},{"110","110.0001","9999999999999.9999"}};
        for(int i=0;i<values.length;i++)for(String value:values[i])for(int j=0;j<previous.length;j++){
            var r=evaluate(policy,observation(bd(value)),previous[j]);
            assertEquals(expected[i][j],r.severity());
            assertEquals(Quality.READY,r.quality());
            assertEquals(0,bd(value).compareTo(r.available()));
            assertEquals(previous[j]==null?expected[i][j]!=N:previous[j]!=expected[i][j],r.transition());
        }
    }
    @Test void exhaustiveTenthsAcrossAllPriorStates(){
        Severity N=Severity.NORMAL,W=Severity.WARNING,C=Severity.CRITICAL;
        Severity[] previous={null,N,W,C};
        Severity[][] expected={{C,C,C,C},{W,W,W,C},{N,N,W,W},{N,N,N,N}};
        for(int i=0;i<=1500;i++)for(int j=0;j<previous.length;j++){
            int band=i<=300?0:i<=1000?1:i<1100?2:3;
            assertEquals(expected[band][j],evaluate(policy,observation(BigDecimal.valueOf(i,1)),previous[j]).severity());
        }
    }
    @Test void absentStaleAndUnconfiguredDoNotRecover(){
        for(Quality q:Quality.values())if(q!=Quality.READY){
            var r=evaluate(policy,new Observation(null,null,q),Severity.CRITICAL);
            assertEquals(q,r.quality());assertEquals(Severity.CRITICAL,r.severity());
            assertFalse(r.transition());assertNull(r.available());
        }
        assertEquals(Quality.NOT_CONFIGURED,evaluate(null,observation(BigDecimal.ZERO),Severity.WARNING).quality());
        assertNull(evaluate(policy,null,null).severity());
    }
    @Test void missingOrDifferentBasisIsUnknown(){
        var b=observation(BigDecimal.ZERO).balance();
        for(Basis other:new Basis[]{null,new Basis(tenant,item,"OTHER",1),new Basis(tenant,item,"TEST_UNIT",2)}){
            var r=evaluate(policy,new Observation(b,other,Quality.READY),Severity.CRITICAL);
            assertEquals(Quality.UNKNOWN,r.quality());assertEquals(Reason.BASIS_MISMATCH,r.reason());
            assertEquals(Severity.CRITICAL,r.severity());assertFalse(r.transition());assertNull(r.available());
        }
    }
    @Test void foreignScopeRejected(){
        var b=observation(BigDecimal.ZERO).balance();
        for(var foreign:new StockBalanceDto[]{
            new StockBalanceDto(UUID.randomUUID(),location,item,b.onHand(),b.reserved(),b.available(),0),
            new StockBalanceDto(tenant,UUID.randomUUID(),item,b.onHand(),b.reserved(),b.available(),0),
            new StockBalanceDto(tenant,location,UUID.randomUUID(),b.onHand(),b.reserved(),b.available(),0)}){
            assertThrows(IllegalArgumentException.class,()->evaluate(policy,new Observation(foreign,basis,Quality.READY),null));
        }
        assertThrows(IllegalArgumentException.class,()->evaluate(policy,new Observation(b,new Basis(tenant,UUID.randomUUID(),"TEST_UNIT",1),Quality.READY),null));
    }
    @Test void invalidQuantityOrVersionCannotProduceTransition(){
        for(var bad:new StockBalanceDto[]{
            new StockBalanceDto(tenant,location,item,bd("10"),bd("1"),bd("0"),0),
            new StockBalanceDto(tenant,location,item,bd("1"),bd("2"),bd("0"),0),
            new StockBalanceDto(tenant,location,item,bd("-1"),bd("0"),bd("0"),0),
            new StockBalanceDto(tenant,location,item,bd("1.00001"),bd("0"),bd("1.00001"),0),
            new StockBalanceDto(tenant,location,item,bd("1"),bd("0"),bd("1"),-1),
            new StockBalanceDto(tenant,location,item,null,bd("0"),bd("0"),0)}){
            var r=evaluate(policy,new Observation(bad,basis,Quality.READY),Severity.CRITICAL);
            assertEquals(Reason.INVALID_BALANCE,r.reason());assertEquals(Quality.UNKNOWN,r.quality());
            assertEquals(Severity.CRITICAL,r.severity());assertFalse(r.transition());
        }
    }
    @Test void thresholdPrecisionAndOrderValidated(){
        for(String c:new String[]{"-1","100","0.00001","1000000000000000"}){
            assertThrows(IllegalArgumentException.class,()->new Policy(basis,location,bd(c),bd("100"),bd("110")));
        }
        assertThrows(IllegalArgumentException.class,()->new Policy(basis,location,bd("30"),bd("100"),bd("100")));
        assertDoesNotThrow(()->new Policy(basis,location,bd("0.00000"),bd("100.00000"),bd("110.00000")));
        assertThrows(IllegalArgumentException.class,()->new Basis(tenant,item," ",1));
        assertThrows(IllegalArgumentException.class,()->new Basis(tenant,item,"TEST_UNIT",0));
    }
    @Test void reservationOnlyChangesAndHysteresis(){
        var first=evaluate(policy,new Observation(new StockBalanceDto(tenant,location,item,bd("150"),bd("0"),bd("150"),1),basis,Quality.READY),null);
        assertEquals(Severity.NORMAL,first.severity());assertFalse(first.transition());
        var low=evaluate(policy,new Observation(new StockBalanceDto(tenant,location,item,bd("150"),bd("125"),bd("25"),2),basis,Quality.READY),first.severity());
        assertEquals(Severity.CRITICAL,low.severity());assertTrue(low.transition());
        var same=evaluate(policy,observation(bd("35")),low.severity());
        assertEquals(Severity.CRITICAL,same.severity());assertFalse(same.transition());
        var recovery=evaluate(policy,observation(bd("110")),same.severity());
        assertEquals(Severity.NORMAL,recovery.severity());assertTrue(recovery.transition());
    }
}
