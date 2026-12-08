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
        "crm.sales_manual_order_origin",
        "crm.sales_order_qr_reference","crm.sales_order_pick_confirmation","crm.sales_reverse_pick_line",
        "crm.sales_picking_assignment",
        "crm.inv_stocktake","crm.inv_stocktake_line",
        "crm.sales_preparation_receipt","crm.sales_pickup_credential","crm.sales_pickup_handover",
        "crm.sales_pickup_handover_line","crm.inv_stock_balance","crm.inv_stock_movement",
        "crm.inv_stock_reservation","crm.inv_reservation_event","crm.inv_stock_transfer",
        "crm.sales_return_request","crm.sales_return_line",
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
        if(!commerce&&Boolean.getBoolean("rm.radar.r5.native"))tables.add("crm.task_timing_projection");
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

    // The order lifecycle legitimately changes status, version and warehouse.
    // The accepted monetary and buyer identity projection must not change.
    record FinancialSnapshot(List<String> header,List<String> lines){}
    static FinancialSnapshot financial(JdbcTemplate jdbc,UUID tenant,UUID order) throws Exception {
        outside();
        if(!postgres(jdbc))return null;
        var header=jdbc.queryForList("""
            SELECT md5(jsonb_build_array(id,pending_email_identity_id,buyer_user_id,total_amount,currency,
                fulfillment_mode,created_at)::text) FROM crm.sales_order WHERE tenant_id=? AND id=?
            """,String.class,tenant,order);
        var lines=jdbc.queryForList("""
            SELECT md5(to_jsonb(l)::text) AS fingerprint FROM crm.sales_order_line l
            WHERE tenant_id=? AND order_id=? ORDER BY fingerprint
            """,String.class,tenant,order);
        assertThat(header).hasSize(1);
        assertThat(lines).isNotEmpty();
        return new FinancialSnapshot(List.copyOf(header),List.copyOf(lines));
    }

    static void financialUnchanged(JdbcTemplate jdbc,UUID tenant,UUID order,FinancialSnapshot before,String phase) throws Exception {
        if(before!=null)assertThat(financial(jdbc,tenant,order)).as(phase+" / accepted order terms").isEqualTo(before);
    }

    // Independent committed-state oracle on a fresh test position with zero
    // initial stock: ledger sum and active reservations must equal projections.
    // Quarantine credits and resolutions are separate from sellable movements.
    static void stockConservation(JdbcTemplate jdbc,UUID tenant,UUID warehouse,UUID item,
                                  int onHand,int reserved,int quarantine,String phase) throws Exception {
        outside();
        if(!postgres(jdbc))return;
        var n=java.math.BigDecimal.class;
        assertThat(jdbc.queryForObject("SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
            n,tenant,warehouse,item)).as(phase+" / on hand").isEqualByComparingTo(Integer.toString(onHand));
        assertThat(jdbc.queryForObject("SELECT reserved FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?",
            n,tenant,warehouse,item)).as(phase+" / reserved").isEqualByComparingTo(Integer.toString(reserved));
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(delta_quantity),0) FROM crm.inv_stock_movement WHERE tenant_id=? AND location_id=? AND item_id=?",
            n,tenant,warehouse,item)).as(phase+" / sellable ledger").isEqualByComparingTo(Integer.toString(onHand));
        assertThat(jdbc.queryForObject("""
            SELECT COALESCE(SUM(quantity),0) FROM crm.inv_stock_reservation
            WHERE tenant_id=? AND location_id=? AND item_id=? AND state='ACTIVE'
            """,n,tenant,warehouse,item)).as(phase+" / active reservation ledger").isEqualByComparingTo(Integer.toString(reserved));
        assertThat(jdbc.queryForObject("""
            SELECT COALESCE(SUM(quantity),0) FROM crm.inv_return_quarantine_balance
            WHERE tenant_id=? AND warehouse_id=? AND item_id=?
            """,n,tenant,warehouse,item)).as(phase+" / quarantine projection").isEqualByComparingTo(Integer.toString(quarantine));
        assertThat(jdbc.queryForObject("""
            SELECT (SELECT COALESCE(SUM(delta_quantity),0) FROM crm.inv_return_quarantine_movement
                    WHERE tenant_id=? AND warehouse_id=? AND item_id=?)
                 - (SELECT COALESCE(SUM(quantity),0) FROM crm.sales_return_quarantine_resolution
                    WHERE tenant_id=? AND warehouse_id=? AND item_id=?)
            """,n,tenant,warehouse,item,tenant,warehouse,item)).as(phase+" / quarantine ledger").isEqualByComparingTo(Integer.toString(quarantine));
    }

    static void handoverLinkedDebit(JdbcTemplate jdbc,UUID tenant,UUID order,UUID warehouse,UUID item,boolean reverse) throws Exception {
        outside();
        if(!postgres(jdbc))return;
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.inv_stock_reservation r JOIN crm.sales_order_line l
              ON l.tenant_id=r.tenant_id AND l.order_id=r.order_id AND l.id=r.order_line_id
            WHERE r.tenant_id=? AND r.order_id=? AND r.location_id=? AND r.item_id=?
              AND r.state=? AND r.quantity=l.quantity AND r.quantity=2
            """,Integer.class,tenant,order,warehouse,item,reverse?"RELEASED":"FULFILLED")).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.sales_pickup_handover h
            JOIN crm.sales_pickup_handover_line hl ON hl.tenant_id=h.tenant_id AND hl.handover_id=h.id
            JOIN crm.inv_stock_reservation r ON r.tenant_id=hl.tenant_id AND r.id=hl.reservation_id
            JOIN crm.inv_stock_movement m ON m.tenant_id=hl.tenant_id AND m.id=hl.movement_id
            JOIN crm.sales_order_status_event e ON e.tenant_id=h.tenant_id AND e.id=h.status_event_id
            WHERE h.tenant_id=? AND h.order_id=? AND h.warehouse_id=?
              AND r.order_id=h.order_id AND r.location_id=h.warehouse_id AND r.item_id=?
              AND m.location_id=r.location_id AND m.item_id=r.item_id AND m.delta_quantity=-hl.quantity
              AND hl.quantity=r.quantity AND r.state='FULFILLED'
              AND e.order_id=h.order_id AND e.event_type='COMPLETED'
            """,Integer.class,tenant,order,warehouse,item)).isEqualTo(reverse?0:1);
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

    static void failManualOrderFinalQrInsert(JdbcTemplate jdbc,UUID tenant,Callable<MvcResult> command) throws Exception {
        if(!postgres(jdbc))return;
        String body="IF NEW.tenant_id='"+tenant+"'::uuid THEN "+
            "IF NOT EXISTS (SELECT 1 FROM crm.sales_manual_order_origin m "+
            "JOIN crm.sales_checkout_receipt r ON r.tenant_id=m.tenant_id AND r.order_id=m.order_id "+
            "JOIN crm.sales_order o ON o.tenant_id=m.tenant_id AND o.id=m.order_id "+
            "JOIN public.iam_email_delivery_outbox d ON d.email_identity_id=o.pending_email_identity_id "+
            "WHERE m.tenant_id=NEW.tenant_id AND m.order_id=NEW.order_id) "+
            "THEN RAISE EXCEPTION 'Q27_PREDECESSOR_MISSING'; END IF; "+
            "RAISE EXCEPTION '"+MARKER+"'; END IF;";
        failAfterInsert(jdbc,"crm.sales_order_qr_reference",body,command);
    }

    /** Force equal persisted sort keys at insertion in a disposable PG fixture.
     * No historical row is updated; each real HTTP command still writes its own
     * balance, receipt, legs and canonical facts. Only the named tenant/SKU is affected.
     */
    static void withInventoryInsertTimestampTie(JdbcTemplate jdbc,UUID tenant,UUID item,UUID receipt,
            UUID transfer,Callable<Void> commands) throws Exception {
        outside();
        assertThat(postgres(jdbc)).isTrue();
        String scope="NEW.tenant_id='"+tenant+"'::uuid AND NEW.item_id='"+item+"'::uuid";
        String receiptTime="(SELECT recorded_at FROM crm.inv_stock_movement WHERE tenant_id=NEW.tenant_id AND id='"+receipt+"'::uuid AND reason_code='RECEIPT')";
        String transferTime="(SELECT posted_at FROM crm.inv_stock_transfer WHERE tenant_id=NEW.tenant_id AND id='"+transfer+"'::uuid)";
        String header="IF "+scope+" THEN NEW.posted_at := "+transferTime+"; END IF;";
        String movement="IF "+scope+" THEN "+
            "IF NEW.reason_code='RECEIPT' THEN NEW.recorded_at := "+receiptTime+"; NEW.occurred_at := NEW.recorded_at; "+
            "ELSIF NEW.source_type='TRANSFER' THEN NEW.recorded_at := (SELECT posted_at FROM crm.inv_stock_transfer WHERE tenant_id=NEW.tenant_id AND id=NEW.source_id); NEW.occurred_at := NEW.recorded_at; "+
            "END IF; END IF;";
        withBeforeInsert(jdbc,"crm.inv_stock_transfer",header,()->{
            withBeforeInsert(jdbc,"crm.inv_stock_movement",movement,commands);
            return null;
        });
    }

    private static void withBeforeInsert(JdbcTemplate jdbc,String table,String body,Callable<Void> commands) throws Exception {
        String suffix=UUID.randomUUID().toString().replace("-","");
        String fn="gaz_tie_"+suffix,tr="gaz_tr_"+suffix;
        jdbc.execute("CREATE FUNCTION crm."+fn+"() RETURNS trigger LANGUAGE plpgsql AS $gaz$ "+
            "BEGIN "+body+" RETURN NEW; END; $gaz$");
        try{
            jdbc.execute("CREATE TRIGGER "+tr+" BEFORE INSERT ON "+table+" FOR EACH ROW EXECUTE FUNCTION crm."+fn+"()");
            try{commands.call();}
            finally{jdbc.execute("DROP TRIGGER IF EXISTS "+tr+" ON "+table);}
        }finally{jdbc.execute("DROP FUNCTION IF EXISTS crm."+fn+"()");}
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
