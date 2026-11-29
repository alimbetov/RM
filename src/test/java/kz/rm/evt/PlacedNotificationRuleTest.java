package kz.rm.evt;

import kz.rm.intelligence.CanonicalFactKey;
import org.junit.jupiter.api.Test;
import java.util.*;
import static kz.rm.evt.PlacedNotificationRule.*;
import static kz.rm.evt.PlacedNotificationRule.Access.*;
import static kz.rm.evt.PlacedNotificationRule.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;

class PlacedNotificationRuleTest {
    private static UUID id(long n) { return new UUID(0,n); }
    private static final UUID TENANT=id(1), USER=id(2), OTHER=id(3), ORDER=id(4);
    private static final Occurrence EVENT=event(TENANT,id(5),ORDER);
    private static Occurrence event(UUID tenant, UUID source, UUID order) {
        return new Occurrence(new CanonicalFactKey(tenant, CanonicalFactKey.Owner.SALES,
                CanonicalFactKey.Kind.ORDER_PLACED,source),order);
    }
    private static Draft draft(Condition condition, Set<UUID> users) {
        return new Draft(TENANT,id(6),1,condition,users);
    }
    private static Evidence allowed(Occurrence event, UUID user) {
        return new Evidence(event,user,ALLOWED,ALLOWED,ALLOWED,ALLOWED);
    }
    @Test void explicitAudienceIsImmutableAndDeterministic() {
        var audience=new HashSet<>(Set.of(OTHER,USER));
        var rule=draft(new AllPlaced(),audience);
        audience.clear();
        var expected=List.of(new Result(USER,CANDIDATE),new Result(OTHER,EVIDENCE_MISSING));
        assertEquals(expected,rule.evaluate(EVENT,List.of(allowed(EVENT,USER))));
        assertEquals(expected,rule.evaluate(EVENT,List.of(allowed(EVENT,USER))));
        assertThrows(UnsupportedOperationException.class,()->rule.audience().clear());
        assertThrows(UnsupportedOperationException.class,()->rule.evaluate(EVENT,List.of()).clear());
    }
    @Test void eachRequiredGateDeniesUnknownAndDenied() {
        var rule=draft(new AllPlaced(),Set.of(USER));
        for (var bad:List.of(DENIED,UNKNOWN)) for(int i=0;i<4;i++) {
            Access[] gates={ALLOWED,ALLOWED,ALLOWED,ALLOWED}; gates[i]=bad;
            var entry=new Evidence(EVENT,USER,gates[0],gates[1],gates[2],gates[3]);
            assertEquals(List.of(new Result(USER,INELIGIBLE)),rule.evaluate(EVENT,List.of(entry)));
        }
    }
    @Test void typedOrderConditionCannotMatchAnotherOrder() {
        assertEquals(CANDIDATE,draft(new ExactOrder(ORDER),Set.of(USER))
                .evaluate(EVENT,List.of(allowed(EVENT,USER))).getFirst().outcome());
        assertEquals(RULE_MISMATCH,draft(new ExactOrder(id(9)),Set.of(USER))
                .evaluate(EVENT,List.of(allowed(EVENT,USER))).getFirst().outcome());
        var cancelled=new Occurrence(new CanonicalFactKey(TENANT,CanonicalFactKey.Owner.SALES,CanonicalFactKey.Kind.ORDER_CANCELLED,id(5)),ORDER);
        assertEquals(RULE_MISMATCH,draft(new AllPlaced(),Set.of(USER)).evaluate(cancelled,List.of(allowed(cancelled,USER))).getFirst().outcome());
    }
    @Test void rejectsCrossTenantCrossEventCrossOrderAndUnlistedRecipients() {
        var rule=draft(new AllPlaced(),Set.of(USER));
        assertThrows(SecurityException.class,()->rule.evaluate(event(id(8),id(5),ORDER),List.of()));
        for(var wrong:List.of(event(id(8),id(5),ORDER),event(TENANT,id(8),ORDER),event(TENANT,id(5),id(8))))
            assertThrows(SecurityException.class,()->rule.evaluate(EVENT,List.of(allowed(wrong,USER))));
        assertThrows(SecurityException.class,()->rule.evaluate(EVENT,List.of(allowed(EVENT,OTHER))));
        assertThrows(IllegalArgumentException.class,()->rule.evaluate(EVENT,List.of(allowed(EVENT,USER),allowed(EVENT,USER))));
    }
    @Test void rejectsInvalidRevisionAndUnboundedAudience() {
        assertThrows(IllegalArgumentException.class,()->new Draft(TENANT,id(6),0,new AllPlaced(),Set.of(USER)));
        assertThrows(IllegalArgumentException.class,()->draft(new AllPlaced(),Set.of()));
        var users=new HashSet<UUID>();
        for(int i=0;i<MAX_RECIPIENTS;i++) users.add(id(100+i));
        assertEquals(MAX_RECIPIENTS,draft(new AllPlaced(),users).evaluate(EVENT,List.of()).size());
        users.add(id(999));
        assertThrows(IllegalArgumentException.class,()->draft(new AllPlaced(),users));
        assertThrows(IllegalArgumentException.class,()->draft(new AllPlaced(),Set.of(USER))
                .evaluate(EVENT,Collections.nCopies(MAX_RECIPIENTS+1,allowed(EVENT,USER))));
    }

    @Test void typedCatalogMatchesCanonicalOwnerAndAdmitsSalesDrafts(){
        var catalog=EventFieldCatalog.events();
        assertEquals(CanonicalFactKey.Kind.values().length,catalog.size());
        assertEquals(5L,catalog.stream().filter(EventFieldCatalog.Event::ruleSupported).count());
        for(var event:catalog){
            new CanonicalFactKey(TENANT,event.owner(),event.kind(),id(7));
            if(event.ruleSupported()){
                assertEquals(event.kind()==CanonicalFactKey.Kind.STOCK_MOVEMENT?CanonicalFactKey.Owner.INVENTORY:CanonicalFactKey.Owner.SALES,event.owner());
                assertEquals(2,event.schemaVersion());
                assertEquals(event.kind()==CanonicalFactKey.Kind.STOCK_MOVEMENT?4:5,event.fields().size());
            }else assertTrue(event.fields().isEmpty());
        }
    }
    @Test void typedConditionsUseExactDecimalAndThreeValuedLogic(){
        var facts=new TypedEventCondition.Facts(ORDER,new java.math.BigDecimal("100.00"),"KZT",2);
        var t=TypedEventCondition.Truth.TRUE;var f=TypedEventCondition.Truth.FALSE;var u=TypedEventCondition.Truth.UNKNOWN;
        assertEquals(t,TypedEventCondition.compile("AND GE order.booked_total 100 KZT EQ order.status PLACED").evaluate(facts));
        assertEquals(f,TypedEventCondition.compile("GT order.booked_total 100.000001 KZT").evaluate(facts));
        assertEquals(t,TypedEventCondition.compile("OR LT order.booked_line_count 2 EQ order.id "+ORDER).evaluate(facts));
        assertEquals(u,TypedEventCondition.compile("NOT GE order.booked_total 100 USD").evaluate(facts));
        assertEquals(f,TypedEventCondition.compile("AND EQ order.status CANCELLED GE order.booked_total 100 USD").evaluate(facts));
        assertEquals(t,TypedEventCondition.compile("OR EQ order.status PLACED GE order.booked_total 100 USD").evaluate(facts));
        assertEquals(u,TypedEventCondition.compile("NOT EQ order.status PLACED").evaluate(null));
        var typed=draft(new Typed(TypedEventCondition.compile("NOT EQ order.booked_total 100 USD")),Set.of(USER));
        var occurrence=new Occurrence(EVENT.key(),ORDER,facts);
        assertEquals(RULE_MISMATCH,typed.evaluate(occurrence,List.of(allowed(occurrence,USER))).getFirst().outcome());
        assertEquals(RULE_MISMATCH,typed.evaluate(EVENT,List.of(allowed(EVENT,USER))).getFirst().outcome());
    }
    @Test void typedCompilerRejectsUnsupportedTypesFieldsAndBounds(){
        for(String bad:List.of("GT order.status PLACED","EQ buyer.email PRIVATE","EQ order.id 1-1-1-1-1",
            "GE order.booked_total 100","GE order.booked_total 1e9 KZT","GE order.booked_total 100 usd",
            "EQ order.booked_line_count 1.2","NOT","EQ order.status PLACED trailing",
            "NOT ".repeat(8)+"EQ order.status PLACED","EQ order.status PLACED; DROP TABLE",
            " ".repeat(4097))){
            assertThrows(IllegalArgumentException.class,()->TypedEventCondition.compile(bad),bad.substring(0,Math.min(80,bad.length())));
        }
    }


    @Test void lifecycleRuleRequiresExactKindAndHistoricalStatus(){
        var kind=CanonicalFactKey.Kind.ORDER_CANCELLED;
        var key=new CanonicalFactKey(TENANT,CanonicalFactKey.Owner.SALES,kind,id(8));
        var facts=new TypedEventCondition.Facts(ORDER,new java.math.BigDecimal("100"),"KZT",1,"CANCELLED");
        var event=new Occurrence(key,ORDER,facts);
        var rule=new Draft(TENANT,id(6),2,new Typed(TypedEventCondition.compile("EQ order.status CANCELLED")),Set.of(USER),kind);
        assertEquals(CANDIDATE,rule.evaluate(event,List.of(allowed(event,USER))).getFirst().outcome());
        assertEquals(RULE_MISMATCH,rule.evaluate(EVENT,List.of(allowed(EVENT,USER))).getFirst().outcome());
        assertThrows(IllegalArgumentException.class,()->new Occurrence(key,ORDER,new TypedEventCondition.Facts(ORDER,
            new java.math.BigDecimal("100"),"KZT",1)));
    }
    @Test void inventoryConditionsAndTemplatesAreDomainBound(){
        var kind=CanonicalFactKey.Kind.STOCK_MOVEMENT;
        var facts=new TypedEventCondition.MovementFacts(id(1),id(2),"IN",3);
        assertEquals(TypedEventCondition.Truth.TRUE,TypedEventCondition.compile("AND EQ movement.direction IN GE movement.posting_version 3",kind).evaluate(facts));
        assertEquals(TypedEventCondition.Truth.FALSE,TypedEventCondition.compile("EQ movement.direction OUT",kind).evaluate(facts));
        assertThrows(IllegalArgumentException.class,()->TypedEventCondition.compile("EQ order.status PLACED",kind));
        assertThrows(IllegalArgumentException.class,()->TypedEventCondition.compile("EQ movement.direction IN"));
        assertThrows(IllegalArgumentException.class,()->TypedEventCondition.compile("GT movement.quantity 1",kind));
        assertThrows(IllegalArgumentException.class,()->TypedEventCondition.compile("EQ movement.direction SIDEWAYS",kind));
        assertEquals("IN "+id(1),PlacedNotificationTemplate.compile(id(9),1,"{{movement.direction}} {{movement.warehouse_id}}",true).previewMovement(facts).plainText());
        assertThrows(IllegalArgumentException.class,()->PlacedNotificationTemplate.compile(id(9),1,"{{order.id}}",true));
        assertThrows(IllegalArgumentException.class,()->PlacedNotificationTemplate.compile(id(9),1,"{{movement.item_id}}"));
    }
}
