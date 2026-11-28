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
        assertThrows(IllegalArgumentException.class,()->new Occurrence(new CanonicalFactKey(TENANT,
                CanonicalFactKey.Owner.SALES,CanonicalFactKey.Kind.ORDER_CANCELLED,id(5)),ORDER));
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
}
