package kz.rm.inventory;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

class WarehouseHistoricalAnalyticsTest {
    private static final UUID W=UUID.randomUUID(),I=UUID.randomUUID();
    private static final Instant T=Instant.parse("2026-01-01T00:00:00Z");
    private static BigDecimal d(String v){return new BigDecimal(v);}
    private static WarehouseHistoricalAnalytics.Leg leg(long version,long offset,String before,String after,String delta,String reason){
        return new WarehouseHistoricalAnalytics.Leg(version,T.plusSeconds(offset),d(before),d(after),d(delta),reason);
    }
    @Test void timeWeightedAverageAndFulfillmentOnlyWithVersionGaps(){
        var legs=List.of(leg(1,0,"0","10","10","RECEIPT"),leg(3,10,"10","6","-4","ORDER_FULFILLMENT"),
            leg(5,20,"6","4","-2","WRITE_OFF"),leg(7,30,"4","9","5","RECEIPT"));
        var result=WarehouseHistoricalAnalytics.calculate(W,I,T.plusSeconds(5),T.plusSeconds(30),d("9"),7,legs);
        assertThat(result.quality()).isEqualTo(WarehouseHistoricalAnalytics.Quality.RECONCILED_RECORDED_LEDGER);
        assertThat(result.openingOnHand()).isEqualByComparingTo("10");
        assertThat(result.closingOnHand()).isEqualByComparingTo("4");
        // independent arithmetic: (10*5+6*10+4*10)/25 = 6; fulfilled 4 / 6.
        assertThat(result.averageOnHand()).isEqualByComparingTo("6");
        assertThat(result.fulfilledQuantity()).isEqualByComparingTo("4");
        assertThat(result.fulfillmentTurnover()).isEqualByComparingTo("0.66666667");
    }
    @Test void missingBaselineAndBrokenChainDoNotInventTurnover(){
        var legs=List.of(leg(1,0,"0","10","10","RECEIPT"));
        assertThat(WarehouseHistoricalAnalytics.calculate(W,I,T.minusSeconds(1),T.plusSeconds(10),d("10"),1,legs).quality())
            .isEqualTo(WarehouseHistoricalAnalytics.Quality.NO_BASELINE);
        var broken=WarehouseHistoricalAnalytics.calculate(W,I,T,T.plusSeconds(10),d("11"),1,legs);
        assertThat(broken.quality()).isEqualTo(WarehouseHistoricalAnalytics.Quality.CHAIN_BREAK);
        assertThat(broken.fulfillmentTurnover()).isNull();
    }
}
