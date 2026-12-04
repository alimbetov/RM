package kz.rm.iam;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.*;
import java.util.concurrent.Callable;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Independent PostgreSQL evidence for native HTTP journeys. Compare complete
 * row fingerprints within the fixed tenant-local table inventory, never live payloads, raw credentials or PII.
 * Session activity, global lock buckets and asynchronous delivery state are
 * intentionally outside the business snapshot.
 */
final class NativeBusinessInvariantEvidence {
    private NativeBusinessInvariantEvidence(){}
    private static final String MARKER="Q27_INJECTED_WRITE_FAILURE";
    private static final List<String> TASK_TABLES=List.of(
        "crm.task_item","crm.task_event","crm.task_crm_followup",
        "crm.customer_interaction","crm.customer_interaction_event");
    private static final List<String> SALES_TABLES=List.of(
        "crm.sales_order","crm.sales_order_line","crm.sales_order_status_event","crm.sales_checkout_receipt",
        "crm.sales_order_qr_reference","crm.sales_order_pick_confirmation","crm.sales_reverse_pick_line",
        "crm.sales_picking_assignment",
        "crm.inv_stocktake","crm.inv_stocktake_line",
        "crm.sales_preparation_receipt","crm.sales_pickup_credential","crm.sales_pickup_handover",
        "crm.sales_pickup_handover_line","crm.inv_stock_balance","crm.inv_stock_movement",
        "crm.inv_stock_reservation","crm.sales_return_request","crm.sales_return_line",
        "crm.sales_return_event","crm.sales_return_reception_proof","crm.sales_return_proof_key","crm.sales_return_reception",
        "crm.sales_return_inspection","crm.sales_return_posting","crm.sales_return_quarantine_resolution",
        "crm.inv_return_quarantine_balance","crm.inv_return_quarantine_movement","crm.int_canonical_fact");
    private static final List<String> IAM_TABLES=List.of(
        "public.iam_member_invitation","public.iam_rehire_receipt","public.iam_tenant_user_role",
        "public.iam_warehouse_staff_scope","public.iam_tenant_rbac_event",
        "public.iam_owner_transfer_request","public.iam_reporting_line");

    static boolean postgres(JdbcTemplate jdbc) throws Exception {
        try(var c=Objects.requireNonNull(jdbc.getDataSource()).getConnection()){
            return "PostgreSQL".equals(c.getMetaData().getDatabaseProductName());
        }
    }

    private static void outside(){
        assertThat(TransactionSynchronizationManager.isActualTransactionActive())
            .as("Independent committed-state evidence required").isFalse();
    }

    record Snapshot(UUID tenant,boolean commerce,Map<String,List<String>> fingerprints){}

    static Snapshot capture(JdbcTemplate jdbc,UUID tenant,boolean commerce) throws Exception {
        outside();
        if(!postgres(jdbc))return null; // H2 retains the ordinary HTTP/status assertions.
        Map<String,List<String>> result=new TreeMap<>();
        var tables=new ArrayList<>(commerce?SALES_TABLES:TASK_TABLES);
        tables.addAll(IAM_TABLES);
        for(String table:tables){
            // The table identifiers originate only from fixed test inventories.
            var hashes=jdbc.queryForList("SELECT md5(to_jsonb(t)::text) AS fingerprint FROM "+table+
                " t WHERE t.tenant_id=? ORDER BY fingerprint",String.class,tenant);
            result.put(table,List.copyOf(hashes));
        }
        result.put("public.iam_org_membership",List.copyOf(jdbc.queryForList("""
            SELECT md5(to_jsonb(m)::text) AS fingerprint
            FROM public.iam_org_membership m
            JOIN public.iam_workspace w ON w.organization_id=m.organization_id
            WHERE w.id=? ORDER BY fingerprint
            """,String.class,tenant)));
        return new Snapshot(tenant,commerce,Collections.unmodifiableMap(result));
    }

    static void unchanged(JdbcTemplate jdbc,Snapshot before,String label) throws Exception {
        if(before==null)return;
        var after=capture(jdbc,before.tenant(),before.commerce());
        assertThat(after.fingerprints().keySet()).isEqualTo(before.fingerprints().keySet());
        for(var table:before.fingerprints().keySet())
            assertThat(after.fingerprints().get(table)).as(label+" / "+table)
                .containsExactlyElementsOf(before.fingerprints().get(table));
    }

    static void failCrmLinkInsert(JdbcTemplate jdbc,UUID tenant,UUID interaction,
                                  Callable<MvcResult> command) throws Exception {
        if(!postgres(jdbc))return;
        String body="IF NEW.tenant_id='"+tenant+"'::uuid AND NEW.interaction_id='"+interaction+
            "'::uuid THEN IF NOT EXISTS (SELECT 1 FROM crm.task_item t JOIN crm.task_event e "+
            "ON e.tenant_id=t.tenant_id AND e.task_id=t.id WHERE t.tenant_id=NEW.tenant_id "+
            "AND t.id=NEW.task_id) THEN RAISE EXCEPTION 'Q27_PREDECESSOR_MISSING'; END IF; "+
            "RAISE EXCEPTION '"+MARKER+"'; END IF;";
        failAfterInsert(jdbc,"crm.task_crm_followup",body,command);
    }

    static void failReturnPostingInsert(JdbcTemplate jdbc,UUID tenant,UUID returnId,
                                        Callable<MvcResult> command) throws Exception {
        if(!postgres(jdbc))return;
        String body="IF NEW.tenant_id='"+tenant+"'::uuid AND NEW.return_id='"+returnId+
            "'::uuid THEN IF NEW.movement_id IS NULL OR NOT EXISTS "+
            "(SELECT 1 FROM crm.inv_stock_movement m WHERE m.tenant_id=NEW.tenant_id "+
            "AND m.id=NEW.movement_id) THEN RAISE EXCEPTION 'Q27_PREDECESSOR_MISSING'; END IF; "+
            "RAISE EXCEPTION '"+MARKER+"'; END IF;";
        failAfterInsert(jdbc,"crm.sales_return_posting",body,command);
    }

    static void failReturnReceptionInsert(JdbcTemplate jdbc,UUID tenant,UUID returnId,
                                          Callable<MvcResult> command) throws Exception {
        if(!postgres(jdbc))return;
        String body="IF NEW.tenant_id='"+tenant+"'::uuid AND NEW.return_id='"+returnId+
            "'::uuid THEN IF NOT EXISTS (SELECT 1 FROM crm.sales_return_reception_proof p "+
            "WHERE p.tenant_id=NEW.tenant_id AND p.return_id=NEW.return_id AND p.state='CONSUMED') "+
            "THEN RAISE EXCEPTION 'Q27_PREDECESSOR_MISSING'; END IF; "+
            "RAISE EXCEPTION '"+MARKER+"'; END IF;";
        failAfterInsert(jdbc,"crm.sales_return_reception",body,command);
    }

    private static void failAfterInsert(JdbcTemplate jdbc,String table,String body,
                                        Callable<MvcResult> command) throws Exception {
        outside();
        String suffix=UUID.randomUUID().toString().replace("-","");
        String fn="q27_fail_"+suffix,tr="q27_tr_"+suffix;
        jdbc.execute("CREATE FUNCTION crm."+fn+"() RETURNS trigger LANGUAGE plpgsql AS $q27$ "+
            "BEGIN "+body+" RETURN NEW; END; $q27$");
        try{
            jdbc.execute("CREATE TRIGGER "+tr+" AFTER INSERT ON "+table+
                " FOR EACH ROW EXECUTE FUNCTION crm."+fn+"()");
            try{
                MvcResult result=null;
                Exception thrown=null;
                try{result=command.call();}catch(Exception expected){thrown=expected;}
                if(thrown!=null){
                    assertInjected(thrown);
                }else{
                    assertThat(result).isNotNull();
                    assertThat(result.getResponse().getStatus()).isEqualTo(500);
                    assertInjected(result.getResolvedException());
                    assertThat(result.getResponse().getContentAsString()).doesNotContain(MARKER);
                }
            }finally{
                jdbc.execute("DROP TRIGGER IF EXISTS "+tr+" ON "+table);
            }
        }finally{
            jdbc.execute("DROP FUNCTION IF EXISTS crm."+fn+"()");
        }
    }

    private static void assertInjected(Throwable failure){
        boolean observed=false;
        for(Throwable cause=failure;cause!=null;cause=cause.getCause()){
            if(cause.getMessage()!=null&&cause.getMessage().contains(MARKER))observed=true;
        }
        assertThat(observed).as("The scoped PostgreSQL fault must actually be reached").isTrue();
    }
}
