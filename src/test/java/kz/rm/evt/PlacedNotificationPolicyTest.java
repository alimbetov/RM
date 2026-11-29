package kz.rm.evt;

import kz.rm.intelligence.CanonicalFactKey;
import org.junit.jupiter.api.Test;
import java.util.Set;
import java.util.UUID;
import static kz.rm.evt.PlacedNotificationRule.*;
import static kz.rm.evt.PlacedNotificationRule.Access.*;
import static org.junit.jupiter.api.Assertions.*;

class PlacedNotificationPolicyTest {
    private static UUID id(long n) { return new UUID(0, n); }
    private static final UUID TENANT=id(1), USER=id(2), ORDER=id(3), RULE=id(4), TEMPLATE=id(5);
    private static final Occurrence EVENT=event(TENANT,id(6),ORDER);
    private static Occurrence event(UUID tenant, UUID source, UUID order) {
        return new Occurrence(new CanonicalFactKey(tenant, CanonicalFactKey.Owner.SALES,
                CanonicalFactKey.Kind.ORDER_PLACED,source),order);
    }
    private static Draft rule(long revision, Condition condition) {
        return new Draft(TENANT,RULE,revision,condition,Set.of(USER));
    }
    private static Evidence allowed(Occurrence event, UUID user) {
        return new Evidence(event,user,ALLOWED,ALLOWED,ALLOWED,ALLOWED);
    }
    private static PlacedNotificationPolicy policy(long ruleRevision, long templateRevision, String body) {
        return new PlacedNotificationPolicy(rule(ruleRevision,new AllPlaced()),
                PlacedNotificationPolicy.TemplateRevision.compile(TENANT,TEMPLATE,templateRevision,body));
    }
    @Test void immutablePolicyPinsTemplateAndRuleRevisions() {
        var old=policy(1,3,"Order {{order.id}}: {{order.status}}");
        var first=old.preview(EVENT,allowed(EVENT,USER)).orElseThrow();
        assertEquals(EVENT.key(),first.eventKey());
        assertEquals(ORDER,first.orderId());
        assertEquals(RULE,first.ruleId());
        assertEquals(1L,first.ruleRevision());
        assertEquals(USER,first.recipientId());
        assertEquals(TEMPLATE,first.templateId());
        assertEquals(3L,first.templateRevision());
        assertEquals("Order "+ORDER+": PLACED",first.plainText());
        var next=policy(2,4,"New {{order.status}}").preview(EVENT,allowed(EVENT,USER)).orElseThrow();
        assertEquals(2L,next.ruleRevision());
        assertEquals(4L,next.templateRevision());
        assertEquals("New PLACED",next.plainText());
        assertEquals(first,old.preview(EVENT,allowed(EVENT,USER)).orElseThrow());
    }
    @Test void noRenderingWithoutCandidateEvidence() {
        var policy=policy(1,1,"{{order.id}}");
        assertTrue(policy.preview(EVENT,null).isEmpty());
        for (var bad: new Access[]{DENIED,UNKNOWN}) for (int i=0;i<4;i++) {
            Access[] gates={ALLOWED,ALLOWED,ALLOWED,ALLOWED}; gates[i]=bad;
            assertTrue(policy.preview(EVENT,new Evidence(EVENT,USER,gates[0],gates[1],gates[2],gates[3])).isEmpty());
        }
        var mismatch=new PlacedNotificationPolicy(rule(1,new ExactOrder(id(99))),
                PlacedNotificationPolicy.TemplateRevision.compile(TENANT,TEMPLATE,1,"{{order.id}}"));
        assertTrue(mismatch.preview(EVENT,allowed(EVENT,USER)).isEmpty());
    }
    @Test void rejectsForeignTemplateAndSubstitutedOccurrenceOrRecipient() {
        assertThrows(SecurityException.class,()->new PlacedNotificationPolicy(rule(1,new AllPlaced()),
                PlacedNotificationPolicy.TemplateRevision.compile(id(99),TEMPLATE,1,"{{order.id}}")));
        var policy=policy(1,1,"{{order.id}}");
        assertThrows(SecurityException.class,()->policy.preview(event(id(99),id(6),ORDER),null));
        for(var wrong: new Occurrence[]{event(id(99),id(6),ORDER),event(TENANT,id(99),ORDER),event(TENANT,id(6),id(99))})
            assertThrows(SecurityException.class,()->policy.preview(EVENT,allowed(wrong,USER)));
        assertThrows(SecurityException.class,()->policy.preview(EVENT,allowed(EVENT,id(99))));
    }
    @Test void rejectsInvalidTemplateAtPolicyConstructionBoundary() {
        assertThrows(IllegalArgumentException.class,()->policy(1,0,"text"));
        assertThrows(IllegalArgumentException.class,()->policy(1,1,"{{buyer.email}}"));
        assertThrows(IllegalArgumentException.class,()->policy(1,1,"<b>order</b>"));
    }
}
