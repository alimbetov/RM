package kz.rm.evt;

import kz.rm.iam.JourneySignedActorFixture;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/** Explicitly selected by the isolated two-phase PostgreSQL upgrade job only. */
class EvtRecipientPopulatedUpgradeIT extends AuthorizedPlacedPreviewQualificationTest {
    private Path fixture() {
        return Path.of(System.getProperty("rm.evt.upgrade.fixture"));
    }

    @Test void seedBefore0294Pg() throws Exception {
        pgOnly();
        assertEquals(0L,jdbc.queryForObject("""
            SELECT count(*) FROM information_schema.columns
            WHERE table_schema='crm' AND table_name='evt_delivery_intent'
              AND column_name IN ('recipient_membership_version','recipient_account_version')
            """,Long.class));
        var rows=new ArrayList<String>();
        for(boolean leased:List.of(false,true)){
            var x=simulationFixture();var f=x.f();
            UUID token=UUID.randomUUID();
            if(leased){
                // Populate the exact pre-0294 durable lease representation;
                // current Claim requires the not-yet-installed columns.
                assertEquals(1,jdbc.update("""
                    UPDATE crm.evt_delivery_intent SET state='LEASED',attempt_count=1,
                      lease_token=?,lease_actor=?,leased_until=clock_timestamp()+interval '1 hour'
                    WHERE tenant_id=? AND id=?
                    """,token,f.operator().userId(),f.tenant(),x.intent()));
                assertEquals(1,jdbc.update("""
                    INSERT INTO crm.evt_delivery_attempt(tenant_id,intent_id,attempt_no,lease_token,actor_id)
                    VALUES (?,?,1,?,?)
                    """,f.tenant(),x.intent(),token,f.operator().userId()));
            }
            rows.add(f.tenant()+","+x.intent()+","+f.operator().userId()+","+token+","+leased);
        }
        Files.write(fixture(),rows);
    }

    @Test void historicalIntentsFailClosedAfter0294Pg() throws Exception {
        pgOnly();
        var rows=Files.readAllLines(fixture());
        assertEquals(2,rows.size());
        try(var issuer=new JourneySignedActorFixture()){
            for(String row:rows){
                var fields=row.split(",");
                UUID tenant=UUID.fromString(fields[0]),id=UUID.fromString(fields[1]),
                    operator=UUID.fromString(fields[2]),token=UUID.fromString(fields[3]);
                boolean leased=Boolean.parseBoolean(fields[4]);
                assertEquals(1L,jdbc.queryForObject("""
                    SELECT count(*) FROM crm.evt_delivery_intent WHERE tenant_id=? AND id=?
                      AND state=? AND recipient_membership_version IS NULL AND recipient_account_version IS NULL
                    """,Long.class,tenant,id,leased?"LEASED":"PENDING"));
                var actor=issuer.resolve(jdbc,users,operator);
                var claim=new EvtSimulationService.Claim(tenant,id,token,1);
                if(leased)assertFalse(simulation.complete(actor,tenant,claim,EvtSimulationService.Result.ACCEPTED));
                else assertTrue(simulation.claim(actor,tenant).isEmpty());
                assertEquals(1L,jdbc.queryForObject("""
                    SELECT count(*) FROM crm.evt_delivery_intent WHERE tenant_id=? AND id=?
                      AND state='DEAD' AND lease_token IS NULL AND lease_actor IS NULL AND leased_until IS NULL
                      AND recipient_membership_version IS NULL AND recipient_account_version IS NULL
                      AND attempt_count=?
                    """,Long.class,tenant,id,leased?1:0));
                assertEquals(leased?List.of("PERMANENT"):List.of(),jdbc.queryForList("""
                    SELECT result FROM crm.evt_delivery_attempt WHERE tenant_id=? AND intent_id=? ORDER BY attempt_no
                    """,String.class,tenant,id));
                assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.evt_notification WHERE tenant_id=?",Long.class,tenant));
                if(leased)assertFalse(simulation.complete(actor,tenant,claim,EvtSimulationService.Result.ACCEPTED));
                assertTrue(simulation.claim(actor,tenant).isEmpty());
            }
        }
    }
}
