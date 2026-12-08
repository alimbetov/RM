package kz.rm.inventory;

import kz.rm.inventory.dto.InventoryMovementDto;
import kz.rm.inventory.dto.StockTransferDto;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InventoryTransferJournalQualificationTest {
    private final UUID tenant=UUID.randomUUID(), transfer=UUID.randomUUID(), from=UUID.randomUUID(),
        to=UUID.randomUUID(), item=UUID.randomUUID(), actor=UUID.randomUUID();
    private final Instant at=Instant.parse("2026-01-01T00:00:00Z");
    private final StockTransferDto header=new StockTransferDto(transfer,tenant,from,to,item,number("3"),actor,at);

    private static BigDecimal number(String value){return new BigDecimal(value);}
    private InventoryMovementDto leg(UUID id,UUID owner,UUID location,UUID sku,UUID source,UUID author,
            String sourceType,String reason,String delta,String before,String after,UUID reservation){
        return new InventoryMovementDto(id,owner,location,sku,number(delta),number(before),number(after),
            "TRANSFER",reason,null,author,sourceType,source,reservation,at);
    }
    private InventoryMovementDto out(){
        return leg(UUID.randomUUID(),tenant,from,item,transfer,actor,"TRANSFER","TRANSFER_OUT","-3","10","7",null);
    }
    private InventoryMovementDto in(){
        return leg(UUID.randomUUID(),tenant,to,item,transfer,actor,"TRANSFER","TRANSFER_IN","3","0","3",null);
    }
    private void rejects(List<InventoryMovementDto> legs){
        assertThatThrownBy(()->InventoryHistoryQueryService.qualifyTransferJournal(header,legs))
            .isInstanceOf(IllegalStateException.class).hasMessage("Invalid transfer journal evidence");
    }

    @Test void reconstructsOriginalSnapshotsIndependentOfQueryOrder(){
        var out=out();var in=in();
        var detail=InventoryHistoryQueryService.qualifyTransferJournal(header,List.of(in,out));
        assertThat(detail.status()).isEqualTo("POSTED");
        assertThat(detail.id()).isEqualTo(transfer);
        assertThat(detail.transferOut()).isEqualTo(out);
        assertThat(detail.transferIn()).isEqualTo(in);
        assertThat(detail.transferOut().delta().add(detail.transferIn().delta())).isEqualByComparingTo("0");
    }
    @Test void rejectsMissingDuplicateAndExtraLegs(){
        rejects(List.of());rejects(List.of(out()));rejects(List.of(out(),in(),in()));
        rejects(List.of(out(),out()));rejects(List.of(in(),in()));
        var out=out();
        rejects(List.of(out,leg(out.id(),tenant,to,item,transfer,actor,"TRANSFER","TRANSFER_IN","3","0","3",null)));
    }
    @Test void rejectsWrongScopeAndProvenance(){
        for(var bad:List.of(
            leg(UUID.randomUUID(),UUID.randomUUID(),to,item,transfer,actor,"TRANSFER","TRANSFER_IN","3","0","3",null),
            leg(UUID.randomUUID(),tenant,from,item,transfer,actor,"TRANSFER","TRANSFER_IN","3","0","3",null),
            leg(UUID.randomUUID(),tenant,to,UUID.randomUUID(),transfer,actor,"TRANSFER","TRANSFER_IN","3","0","3",null),
            leg(UUID.randomUUID(),tenant,to,item,UUID.randomUUID(),actor,"TRANSFER","TRANSFER_IN","3","0","3",null),
            leg(UUID.randomUUID(),tenant,to,item,transfer,UUID.randomUUID(),"TRANSFER","TRANSFER_IN","3","0","3",null),
            leg(UUID.randomUUID(),tenant,to,item,transfer,actor,"ORDER","TRANSFER_IN","3","0","3",null),
            leg(UUID.randomUUID(),tenant,to,item,transfer,actor,"TRANSFER","TRANSFER_IN","3","0","3",UUID.randomUUID())))
            rejects(List.of(out(),bad));
    }
    @Test void rejectsInvalidQuantityAndHistoricalArithmetic(){
        for(var bad:List.of(
            leg(UUID.randomUUID(),tenant,to,item,transfer,actor,"TRANSFER","TRANSFER_IN","4","0","4",null),
            leg(UUID.randomUUID(),tenant,to,item,transfer,actor,"TRANSFER","TRANSFER_IN","-3","3","0",null),
            leg(UUID.randomUUID(),tenant,to,item,transfer,actor,"TRANSFER","TRANSFER_IN","3","0","4",null),
            leg(UUID.randomUUID(),tenant,to,item,transfer,actor,"TRANSFER","TRANSFER_IN","3","-1","2",null)))
            rejects(List.of(out(),bad));
        rejects(List.of(leg(UUID.randomUUID(),tenant,from,item,transfer,actor,"TRANSFER","TRANSFER_OUT","-3","2","-1",null),in()));
    }
}
