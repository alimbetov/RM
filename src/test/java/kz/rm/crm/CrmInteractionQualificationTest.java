package kz.rm.crm;

import kz.rm.iam.*;
import kz.rm.security.kms.TenantKeyService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import java.time.Instant;
import java.time.LocalDate;
import kz.rm.crm.dto.CustomerSearch;
import kz.rm.crm.dto.ContactSearch;
import kz.rm.crm.dto.CustomerSummary;
import kz.rm.crm.dto.ContactSummary;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

/** Two-tenant lifecycle and idempotency tests; no free-text/PII stored in interaction rows. */
@SpringBootTest
@TestPropertySource(properties={"RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
class CrmInteractionQualificationTest {
    @Autowired CrmInteractionService interactions;
    @Autowired TenantAuthorization t00TenantAuthorization;
    @Autowired CrmCancellationReviewIntentPort cancellationIntentPort;
    @Autowired AuthenticatedCrmCommands customers;
    @Autowired AuthenticatedCrmQueries queries;
    @Autowired CrmContractService contracts;
    @Autowired CrmHistoryService history;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired UserAccountRepository users;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired TenantKeyService keys;
    @Autowired JdbcTemplate jdbc;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired TenantAccessStatusService tenantAccess;
    @Autowired TenantEmployeeSeparationService separation;
    @Autowired EmployeeResponsibilityRecoveryService recovery;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;

    private record Tenant(UUID tenantId,UUID actorId,UUID orgId) {}
    private Tenant tenant() {
        var user=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "interaction-"+UUID.randomUUID(),"CRM owner"));
        var org=organizations.saveAndFlush(new OrganizationEntity(UUID.randomUUID(),
                "Interaction LLP","Interaction","KZ"));
        var workspace=workspaces.saveAndFlush(WorkspaceEntity.organization(UUID.randomUUID(),org.getId()));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org.getId(),
                user.getId(),OrganizationMembershipEntity.Role.OWNER));
        jdbc.update("UPDATE iam_workspace SET status='ACTIVE' WHERE id=?",workspace.getId());
        keys.provision(workspace.getId());
        return new Tenant(workspace.getId(),user.getId(),org.getId());
    }
    private VerifiedActor verified(UUID user) {
        String subject=jdbc.queryForObject(
                "SELECT external_subject FROM public.iam_user_account WHERE id=?",
                String.class,user);
        org.springframework.security.oauth2.jwt.JwtDecoder decoder=token->
                org.springframework.security.oauth2.jwt.Jwt.withTokenValue(token)
                .header("alg","RS256").subject(subject).issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300)).build();
        return new OidcActorResolver(decoder,users).resolve("synthetic-only");
    }


    /**
     * Dedicated PostgreSQL rehearsal only: actual schema and service SQL, populated
     * copy/swap, then transaction rollback. No persistent partition migration.
     */
    @Test void perfR36PopulatedInteractionEventHash16Rehearsal() {
        org.junit.jupiter.api.Assumptions.assumeTrue(Boolean.getBoolean("rm.perf.r36.required"),
            "dedicated populated migration rehearsal");
        assertThat(jdbc.queryForObject("SHOW server_version_num",Integer.class)).isBetween(170000,179999);
        var a=tenant();var b=tenant();
        var actor=verified(a.actorId());var other=verified(b.actorId());
        var ca=customers.createCompany(actor,a.tenantId(),"Partition A",null);
        var cb=customers.createCompany(other,b.tenantId(),"Partition B",null);
        var when=Instant.parse("2026-11-21T10:00:00Z");
        var live=interactions.record(actor,a.tenantId(),ca.id(),null,
            CrmInteractionService.Kind.NOTE,null,when,null,"perf-live-"+UUID.randomUUID());
        var bulkA=interactions.record(actor,a.tenantId(),ca.id(),null,
            CrmInteractionService.Kind.NOTE,null,when,null,"perf-bulk-"+UUID.randomUUID());
        var bulkB=interactions.record(other,b.tenantId(),cb.id(),null,
            CrmInteractionService.Kind.NOTE,null,when,null,"perf-bulk-"+UUID.randomUUID());
        long original=eventCount("crm.customer_interaction_event");
        var originalHistory=interactions.history(actor,a.tenantId(),live.id(),100);
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status->{
            // Dedicated CI database, no external callers. Access-exclusive lock
            // ensures the copy cannot miss an event during the rehearsal.
            jdbc.execute("LOCK TABLE crm.customer_interaction_event IN ACCESS EXCLUSIVE MODE");
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM pg_constraint WHERE contype='f'
                AND confrelid='crm.customer_interaction_event'::regclass
                """,Long.class)).as("inbound FK must be explicitly migrated").isZero();
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM pg_depend d JOIN pg_rewrite r ON r.oid=d.objid
                WHERE d.classid='pg_rewrite'::regclass
                  AND d.refobjid='crm.customer_interaction_event'::regclass
                  AND d.refclassid='pg_class'::regclass
                """,Long.class)).as("dependent views must be explicitly migrated").isZero();
            // Synthetic storage stress, not a claim of 100k real lifecycle transitions.
            seedHistory(a,bulkA.id(),75000);
            seedHistory(b,bulkB.id(),25000);
            long populated=eventCount("crm.customer_interaction_event");
            assertThat(populated).isEqualTo(original+100000);
            jdbc.execute("ANALYZE crm.customer_interaction_event");
            var before=interactions.history(actor,a.tenantId(),bulkA.id(),100);
            assertThat(before).hasSize(100);
            measureHistory("ordinary",a.tenantId(),bulkA.id());
            var fks=jdbc.queryForList("""
                SELECT conname,pg_get_constraintdef(oid) AS definition FROM pg_constraint
                WHERE conrelid='crm.customer_interaction_event'::regclass AND contype='f'
                ORDER BY conname
                """);
            assertThat(fks).hasSize(2);
            var triggers=jdbc.queryForList("""
                SELECT pg_get_triggerdef(oid) FROM pg_trigger
                WHERE tgrelid='crm.customer_interaction_event'::regclass AND NOT tgisinternal
                ORDER BY tgname
                """,String.class);
            assertThat(triggers).hasSize(1);
            // LIKE copies PK, UNIQUE, CHECK and ordinary/partial indexes, but
            // deliberately does not copy FKs or triggers. Recreate these explicitly.
            jdbc.execute("""
                CREATE TABLE crm.rm_perf_interaction_event_candidate
                (LIKE crm.customer_interaction_event INCLUDING ALL) PARTITION BY HASH(tenant_id)
                """);
            for(int i=0;i<16;i++)jdbc.execute("CREATE TABLE crm.rm_perf_interaction_event_p"+i+
                " PARTITION OF crm.rm_perf_interaction_event_candidate FOR VALUES WITH (MODULUS 16, REMAINDER "+i+")");
            for(var fk:fks){
                String name=(String)fk.get("conname");
                assertThat(name).matches("[a-z_][a-z0-9_]*");
                jdbc.execute("ALTER TABLE crm.rm_perf_interaction_event_candidate ADD CONSTRAINT "+name+" "+fk.get("definition"));
            }
            jdbc.update("INSERT INTO crm.rm_perf_interaction_event_candidate SELECT * FROM crm.customer_interaction_event");
            assertThat(eventCount("crm.rm_perf_interaction_event_candidate")).isEqualTo(populated);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM (
                    (SELECT * FROM crm.customer_interaction_event EXCEPT ALL
                     SELECT * FROM crm.rm_perf_interaction_event_candidate)
                    UNION ALL
                    (SELECT * FROM crm.rm_perf_interaction_event_candidate EXCEPT ALL
                     SELECT * FROM crm.customer_interaction_event)
                ) diff
                """,Long.class)).as("exact bidirectional row equality").isZero();
            jdbc.execute("ALTER TABLE crm.customer_interaction_event RENAME TO rm_perf_interaction_event_original");
            jdbc.execute("ALTER TABLE crm.rm_perf_interaction_event_candidate RENAME TO customer_interaction_event");
            for(String trigger:triggers)jdbc.execute(trigger);
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM pg_partition_tree('crm.customer_interaction_event'::regclass) WHERE isleaf
                """,Integer.class)).isEqualTo(16);
            assertThat(jdbc.queryForList("""
                SELECT contype::text||':'||pg_get_constraintdef(oid) FROM pg_constraint
                WHERE conrelid='crm.customer_interaction_event'::regclass ORDER BY 1
                """,String.class)).containsExactlyElementsOf(jdbc.queryForList("""
                SELECT contype::text||':'||pg_get_constraintdef(oid) FROM pg_constraint
                WHERE conrelid='crm.rm_perf_interaction_event_original'::regclass ORDER BY 1
                """,String.class));
            // Compare index definitions independent of generated names and table names.
            String indexShape="""
                SELECT substring(pg_get_indexdef(indexrelid) from ' USING .*') FROM pg_index
                WHERE indrelid=?::regclass ORDER BY 1
                """;
            assertThat(jdbc.queryForList(indexShape,String.class,"crm.customer_interaction_event"))
                .containsExactlyElementsOf(jdbc.queryForList(indexShape,String.class,"crm.rm_perf_interaction_event_original"));
            jdbc.execute("ANALYZE crm.customer_interaction_event");
            assertThat(interactions.history(actor,a.tenantId(),bulkA.id(),100)).isEqualTo(before);
            assertThat(interactions.history(actor,a.tenantId(),bulkB.id(),100)).isEmpty();
            measureHistory("hash16",a.tenantId(),bulkA.id());
            jdbc.execute("SET LOCAL plan_cache_mode=force_generic_plan");
            jdbc.execute("SET LOCAL enable_partition_pruning=on");
            jdbc.execute("""
                PREPARE rm_perf_r36_history(uuid,uuid) AS
                SELECT id,interaction_id,actor_id,action_code,previous_version,new_version,occurred_at
                FROM crm.customer_interaction_event WHERE tenant_id=$1 AND interaction_id=$2
                ORDER BY occurred_at DESC,id DESC LIMIT 100
                """);
            try{
                var plan=String.join("\n",jdbc.queryForList("EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE rm_perf_r36_history('"+
                    a.tenantId()+"','"+bulkA.id()+"')",String.class));
                assertThat(plan).contains("Subplans Removed: 15");
                System.out.println("PERF-R36-PRUNING\n"+plan);
            }finally{jdbc.execute("DEALLOCATE rm_perf_r36_history");}
            // Assert each original invariant with its own savepoint, so the
            // negative statement cannot abort the enclosing rehearsal.
            String base="INSERT INTO crm.customer_interaction_event(tenant_id,id,interaction_id,actor_id,action_code,previous_version,new_version,occurred_at) VALUES (?,?,?,?,?,?,?,CURRENT_TIMESTAMP)";
            var first=originalHistory.getFirst();
            rejectEventSql("23505",base,a.tenantId(),first.id(),live.id(),a.actorId(),"CREATED",null,900000L);
            rejectEventSql("23505",base,a.tenantId(),UUID.randomUUID(),live.id(),a.actorId(),"CREATED",null,0L);
            rejectEventSql("23503",base,a.tenantId(),UUID.randomUUID(),bulkB.id(),a.actorId(),"CREATED",null,900000L);
            rejectEventSql("23503",base,a.tenantId(),UUID.randomUUID(),live.id(),UUID.randomUUID(),"CREATED",null,900000L);
            rejectEventSql("23514",base,a.tenantId(),UUID.randomUUID(),live.id(),a.actorId(),"INVALID",null,900000L);
            rejectEventSql("P0001","UPDATE crm.customer_interaction_event SET action_code='CANCELLED' WHERE tenant_id=? AND id=?",a.tenantId(),first.id());
            rejectEventSql("P0001","DELETE FROM crm.customer_interaction_event WHERE tenant_id=? AND id=?",a.tenantId(),first.id());
            // Real business writer and real history read against swapped table.
            var completed=interactions.complete(actor,a.tenantId(),live.id(),0);
            assertThat(completed.rowVersion()).isEqualTo(1);
            assertThat(interactions.history(actor,a.tenantId(),live.id(),100))
                .extracting(CrmInteractionService.Event::action).containsExactlyInAnyOrder("CREATED","COMPLETED");
            assertThat(eventCount("crm.customer_interaction_event")).isEqualTo(populated+1);
            System.out.printf("PERF-R36-REHEARSAL rows=%d partitions=16 exactRows=true constraints=true realWriter=true%n",populated);
            status.setRollbackOnly();
        });
        assertThat(eventCount("crm.customer_interaction_event")).isEqualTo(original);
        assertThat(interactions.get(actor,a.tenantId(),live.id()).rowVersion()).isZero();
        assertThat(interactions.history(actor,a.tenantId(),live.id(),100)).isEqualTo(originalHistory);
        assertThat(jdbc.queryForObject("SELECT relkind::text FROM pg_class WHERE oid='crm.customer_interaction_event'::regclass",String.class)).isEqualTo("r");
        assertThat(jdbc.queryForObject("SELECT to_regclass('crm.rm_perf_interaction_event_original')::text",String.class)).isNull();
        System.out.println("PERF-R36-ROLLBACK restored=true");
    }

    private long eventCount(String table){
        return jdbc.queryForObject("SELECT count(*) FROM "+table,Long.class);
    }
    private void seedHistory(Tenant t,UUID interaction,int count){
        jdbc.update("""
            INSERT INTO crm.customer_interaction_event
            (tenant_id,id,interaction_id,actor_id,action_code,previous_version,new_version,occurred_at)
            SELECT ?,md5(?::text||':'||g)::uuid,?,?,'NEXT_ACTION_SET',g+999,g+1000,
                   TIMESTAMP WITH TIME ZONE '2026-11-21 12:00:00+00'+g*INTERVAL '1 second'
            FROM generate_series(1,?) g
            """,t.tenantId(),interaction,interaction,t.actorId(),count);
    }
    private void measureHistory(String layout,UUID tenant,UUID interaction){
        String sql="""
            SELECT id,interaction_id,actor_id,action_code,previous_version,new_version,occurred_at
            FROM crm.customer_interaction_event WHERE tenant_id=? AND interaction_id=?
            ORDER BY occurred_at DESC,id DESC LIMIT 100
            """;
        var times=new java.util.ArrayList<Long>();
        for(int i=0;i<35;i++){
            long start=System.nanoTime();
            assertThat(jdbc.queryForList(sql,tenant,interaction)).hasSize(100);
            if(i>=5)times.add(System.nanoTime()-start);
        }
        times.sort(Long::compare);
        System.out.printf(java.util.Locale.ROOT,"PERF-R36-BENCH layout=%s p50Ms=%.3f p95Ms=%.3f%n",layout,times.get(14)/1e6,times.get(28)/1e6);
        System.out.println("PERF-R36-PLAN "+layout+"\n"+String.join("\n",
            jdbc.queryForList("EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) "+sql,String.class,tenant,interaction)));
    }
    private void rejectEventSql(String state,String sql,Object... args){
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) c->{
            var save=c.setSavepoint();
            try(var stmt=c.prepareStatement(sql)){
                for(int i=0;i<args.length;i++)stmt.setObject(i+1,args[i]);
                try{
                    stmt.executeUpdate();
                    throw new AssertionError("Expected SQLSTATE "+state);
                }catch(java.sql.SQLException ex){
                    assertThat(ex.getSQLState()).isEqualTo(state);
                }
            }finally{c.rollback(save);c.releaseSavepoint(save);}
            return null;
        });
    }


    @Autowired javax.sql.DataSource perfDataSource;

    @Test void perfR37SecurityConcurrentWriterAndDisconnectQualification() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Boolean.getBoolean("rm.perf.r37.required"),
            "dedicated PostgreSQL DDL rehearsal");
        assertThat(jdbc.queryForObject("SHOW server_version_num",Integer.class)).isBetween(170000,179999);
        String schema="rm_perf_"+UUID.randomUUID().toString().replace("-","");
        String table=schema+".events";
        String role="rm_perf_reader_"+UUID.randomUUID().toString().replace("-","");
        try {
            jdbc.execute("CREATE SCHEMA "+schema);
            jdbc.execute("CREATE ROLE "+role+" NOLOGIN");
            jdbc.execute("GRANT USAGE ON SCHEMA "+schema+" TO "+role);
            jdbc.execute("CREATE TABLE "+table+" (tenant_id uuid NOT NULL,id bigint NOT NULL,revision bigint NOT NULL, PRIMARY KEY(tenant_id,id), UNIQUE(tenant_id,revision))");
            jdbc.execute("GRANT SELECT ON "+table+" TO "+role);
            UUID tenant=UUID.randomUUID(),other=UUID.randomUUID();
            jdbc.update("INSERT INTO "+table+" VALUES (?,?,?)",tenant,1L,1L);
            String owner=jdbc.queryForObject("SELECT pg_get_userbyid(relowner) FROM pg_class WHERE oid=?::regclass",String.class,table);
            // Preflight rejects unsupported RLS, column grants, inbound FK,
            // views and publication membership rather than silently dropping them.
            jdbc.execute("ALTER TABLE "+table+" ENABLE ROW LEVEL SECURITY");
            assertThatThrownBy(()->perfR37Preflight(table)).isInstanceOf(IllegalStateException.class);
            jdbc.execute("ALTER TABLE "+table+" DISABLE ROW LEVEL SECURITY");
            perfR37Preflight(table);
            // Writer commits BEFORE the exclusive lock is granted.
            try(var writer=perfDataSource.getConnection();var migration=perfDataSource.getConnection();
                var pool=java.util.concurrent.Executors.newSingleThreadExecutor()){
                writer.setAutoCommit(false);migration.setAutoCommit(false);
                perfR37Insert(writer,table,tenant,2);
                int writerPid=perfR37Pid(writer),migrationPid=perfR37Pid(migration);
                var waiting=pool.submit(()->{
                    try(var st=migration.createStatement()){
                        st.execute("SET LOCAL lock_timeout='15s'");
                        st.execute("LOCK TABLE "+table+" IN ACCESS EXCLUSIVE MODE");
                    }
                    return true;
                });
                try{
                    perfR37AwaitBlocked(migrationPid,writerPid);
                    writer.commit();
                    assertThat(waiting.get(20,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                    perfR37Swap(migration,schema,role,owner);
                    // Simulate loss of the migration database session before COMMIT.
                    assertThat(jdbc.queryForObject("SELECT pg_terminate_backend(?)",Boolean.class,migrationPid)).isTrue();
                    perfR37AwaitGone(migrationPid);
                    perfR37AssertDisconnected(migration);
                }finally{if(!writer.isClosed())writer.rollback();}
            }
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+table,Long.class)).isEqualTo(2L);
            assertThat(jdbc.queryForObject("SELECT relkind::text FROM pg_class WHERE oid=?::regclass",String.class,table)).isEqualTo("r");
            assertThat(jdbc.queryForObject("SELECT to_regclass(?)::text",String.class,schema+".events_old")).isNull();
            System.out.println("PERF-R37-PRECOMMIT-DISCONNECT restored=true");
            // A writer that starts before migration and executes a previously
            // prepared statement after COMMIT must resolve the new parent.
            try(var migration=perfDataSource.getConnection();var writer=perfDataSource.getConnection();
                var pool=java.util.concurrent.Executors.newSingleThreadExecutor()){
                migration.setAutoCommit(false);writer.setAutoCommit(false);
                try(var st=writer.createStatement()){
                    st.execute("PREPARE rm_perf_r37_write(uuid,bigint,bigint) AS INSERT INTO "+table+" VALUES ($1,$2,$3)");
                }
                writer.commit();
                int migrationPid=perfR37Pid(migration),writerPid=perfR37Pid(writer);
                try(var st=migration.createStatement()){
                    st.execute("SET LOCAL lock_timeout='15s'");
                    st.execute("LOCK TABLE "+table+" IN ACCESS EXCLUSIVE MODE");
                }
                perfR37Swap(migration,schema,role,owner);
                var pending=pool.submit(()->{
                    try(var st=writer.createStatement()){
                        st.execute("SET LOCAL lock_timeout='15s'");
                        st.execute("EXECUTE rm_perf_r37_write('"+other+"',3,3)");
                        writer.commit();
                    }
                    return true;
                });
                try{
                    perfR37AwaitBlocked(writerPid,migrationPid);
                    migration.commit();
                    assertThat(pending.get(20,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                    assertThat(jdbc.queryForObject("SELECT pg_terminate_backend(?)",Boolean.class,migrationPid)).isTrue();
                    perfR37AwaitGone(migrationPid);
                    perfR37AssertDisconnected(migration);
                }finally{
                    if(!migration.isClosed())migration.rollback();
                    if(!writer.isClosed())try(var st=writer.createStatement()){st.execute("DEALLOCATE rm_perf_r37_write");writer.commit();}
                }
            }
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+table,Long.class)).isEqualTo(3L);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM "+schema+".events_old",Long.class)).isEqualTo(2L);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_partition_tree(?::regclass) WHERE isleaf",Integer.class,table)).isEqualTo(16);
            assertThat(jdbc.queryForObject("SELECT pg_get_userbyid(relowner) FROM pg_class WHERE oid=?::regclass",String.class,table)).isEqualTo(owner);
            assertThat(jdbc.queryForObject("SELECT has_table_privilege(?,?,'SELECT')",Boolean.class,role,table)).isTrue();
            assertThat(jdbc.queryForObject("SELECT has_table_privilege(?,?,'INSERT')",Boolean.class,role,table)).isFalse();
            // Verify effective role access, not just a catalog ACL string.
            try(var c=perfDataSource.getConnection();var st=c.createStatement()){
                c.setAutoCommit(false);
                try{
                    st.execute("SET LOCAL ROLE "+role);
                    try(var rs=st.executeQuery("SELECT count(*) FROM "+table)){
                        assertThat(rs.next()).isTrue();assertThat(rs.getLong(1)).isEqualTo(3L);
                    }
                    assertThatThrownBy(()->st.executeUpdate("INSERT INTO "+table+" VALUES ('"+tenant+"',4,4)"))
                        .isInstanceOfSatisfying(java.sql.SQLException.class,e->assertThat(e.getSQLState()).isEqualTo("42501"));
                }finally{c.rollback();}
            }
            System.out.println("PERF-R37-POSTCOMMIT-DISCONNECT retained=true");
            System.out.println("PERF-R37-CONCURRENT-WRITER beforeAndAfter=true prepared=true acl=true");
        }finally{
            jdbc.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");
            jdbc.execute("DROP ROLE IF EXISTS "+role);
        }
    }

    private void perfR37Preflight(String table){
        Boolean supported=jdbc.queryForObject("""
            SELECT c.relkind='r' AND NOT c.relrowsecurity AND NOT c.relforcerowsecurity
              AND NOT EXISTS (SELECT 1 FROM pg_policy WHERE polrelid=c.oid)
              AND NOT EXISTS (SELECT 1 FROM pg_attribute WHERE attrelid=c.oid AND attacl IS NOT NULL)
              AND NOT EXISTS (SELECT 1 FROM pg_constraint WHERE confrelid=c.oid AND contype='f')
              AND NOT EXISTS (SELECT 1 FROM pg_depend d WHERE d.refobjid=c.oid
                  AND d.refclassid='pg_class'::regclass AND d.classid='pg_rewrite'::regclass)
              AND NOT EXISTS (SELECT 1 FROM pg_publication_tables p JOIN pg_namespace n ON n.oid=c.relnamespace
                  WHERE p.schemaname=n.nspname AND p.tablename=c.relname)
            FROM pg_class c WHERE c.oid=?::regclass
            """,Boolean.class,table);
        if(!Boolean.TRUE.equals(supported))throw new IllegalStateException("Unsupported partition dependency");
    }
    private void perfR37AssertDisconnected(java.sql.Connection c){
        assertThatThrownBy(()->{try(var st=c.createStatement()){st.execute("SELECT 1");}})
            .isInstanceOfSatisfying(java.sql.SQLException.class,e->assertThat(e.getSQLState()).isIn("57P01","08006","08003"));
    }
    private int perfR37Pid(java.sql.Connection c)throws java.sql.SQLException{
        try(var st=c.createStatement();var rs=st.executeQuery("SELECT pg_backend_pid()")){rs.next();return rs.getInt(1);}
    }
    private void perfR37Insert(java.sql.Connection c,String table,UUID tenant,long id)throws java.sql.SQLException{
        try(var st=c.prepareStatement("INSERT INTO "+table+" VALUES (?,?,?)")){
            st.setObject(1,tenant);st.setLong(2,id);st.setLong(3,id);st.executeUpdate();
        }
    }
    private void perfR37AwaitBlocked(int waiting,int blocker)throws InterruptedException{
        long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while(System.nanoTime()<until){
            if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT ?=ANY(pg_blocking_pids(?))",Boolean.class,blocker,waiting)))return;
            Thread.sleep(25);
        }
        throw new AssertionError("Expected PostgreSQL blocker "+blocker+" for "+waiting);
    }
    private void perfR37AwaitGone(int pid)throws InterruptedException{
        long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while(System.nanoTime()<until){
            if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT NOT EXISTS(SELECT 1 FROM pg_stat_activity WHERE pid=?)",Boolean.class,pid)))return;
            Thread.sleep(25);
        }
        throw new AssertionError("Backend did not terminate: "+pid);
    }
    private void perfR37Swap(java.sql.Connection c,String schema,String role,String owner)throws java.sql.SQLException{
        String table=schema+".events",candidate=schema+".candidate";
        // Fixture-specific ACL policy: exactly one explicit reader and owner.
        // Not a general-purpose migration utility.
        try(var st=c.createStatement()){
            st.execute("CREATE TABLE "+candidate+" (LIKE "+table+" INCLUDING ALL) PARTITION BY HASH(tenant_id)");
            for(int i=0;i<16;i++)st.execute("CREATE TABLE "+schema+".p"+i+" PARTITION OF "+candidate+
                " FOR VALUES WITH (MODULUS 16, REMAINDER "+i+")");
            st.execute("INSERT INTO "+candidate+" SELECT * FROM "+table);
            st.execute("ALTER TABLE "+candidate+" OWNER TO \""+owner.replace("\"","\"\"")+"\"");
            st.execute("GRANT SELECT ON "+candidate+" TO "+role);
            st.execute("ALTER TABLE "+table+" RENAME TO events_old");
            st.execute("ALTER TABLE "+candidate+" RENAME TO events");
        }
    }


    /** Destructive only to the disposable CI database, never run in normal suites. */
    @Test void perfR37qCommittedCrmSwapAndConcurrentBusinessCommands() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Boolean.getBoolean("rm.perf.r37q.required"),
            "dedicated disposable CI database");
        assertThat(System.getenv("GITHUB_ACTIONS")).isEqualTo("true");
        assertThat(jdbc.queryForObject("SELECT current_database()",String.class)).isEqualTo("rm_test");
        assertThat(jdbc.queryForObject("SHOW server_version_num",Integer.class)).isBetween(170000,179999);
        String table="crm.customer_interaction_event";
        var a=tenant();var b=tenant();
        var actor=verified(a.actorId());var other=verified(b.actorId());
        var ca=customers.createCompany(actor,a.tenantId(),"Committed A",null);
        var cb=customers.createCompany(other,b.tenantId(),"Committed B",null);
        Instant when=Instant.parse("2026-11-21T10:00:00Z");
        String request="perf-q-"+UUID.randomUUID();
        var first=interactions.record(actor,a.tenantId(),ca.id(),null,CrmInteractionService.Kind.NOTE,null,when,null,request);
        var second=interactions.record(other,b.tenantId(),cb.id(),null,CrmInteractionService.Kind.NOTE,null,when,null,request);
        var historyA=interactions.history(actor,a.tenantId(),first.id(),100);
        long count=eventCount(table);
        String owner=jdbc.queryForObject("SELECT pg_get_userbyid(relowner) FROM pg_class WHERE oid=?::regclass",String.class,table);
        String role="rm_perf_q_"+UUID.randomUUID().toString().replace("-","");
        String delegate=role+"_d";
        try {
            jdbc.execute("CREATE ROLE "+role+" NOLOGIN");
            jdbc.execute("CREATE ROLE "+delegate+" NOLOGIN");
            jdbc.execute("GRANT USAGE ON SCHEMA crm TO "+role+","+delegate);
            jdbc.execute("GRANT SELECT ON "+table+" TO "+role+" WITH GRANT OPTION");
            jdbc.execute("GRANT INSERT ON "+table+" TO "+delegate);
            var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
            tx.executeWithoutResult(status->{
                jdbc.execute("SET LOCAL lock_timeout='10s'");
                // Aggregate before history: service transitions lock the aggregate first.
                jdbc.execute("LOCK TABLE crm.customer_interaction IN ACCESS EXCLUSIVE MODE");
                jdbc.execute("LOCK TABLE "+table+" IN ACCESS EXCLUSIVE MODE");
                perfR37Preflight(table);
                assertThat(jdbc.queryForObject("SELECT current_user",String.class)).isEqualTo(owner);
                var grants=perfR37qAcl(table);
                // Fail closed for grant chains: replay only grants issued by the table owner.
                assertThat(grants).allSatisfy(g->assertThat(g.get("grantor_name")).isEqualTo(owner));
                var fks=jdbc.queryForList("SELECT conname,pg_get_constraintdef(oid) AS definition FROM pg_constraint WHERE conrelid=?::regclass AND contype='f'",table);
                var triggers=jdbc.queryForList("SELECT pg_get_triggerdef(oid) FROM pg_trigger WHERE tgrelid=?::regclass AND NOT tgisinternal",String.class,table);
                assertThat(fks).hasSize(2);assertThat(triggers).hasSize(1);
                String candidate="crm.rm_perf_q_candidate";
                jdbc.execute("CREATE TABLE "+candidate+" (LIKE "+table+" INCLUDING ALL) PARTITION BY HASH(tenant_id)");
                for(int i=0;i<16;i++)jdbc.execute("CREATE TABLE crm.rm_perf_q_p"+i+" PARTITION OF "+candidate+
                    " FOR VALUES WITH (MODULUS 16, REMAINDER "+i+")");
                for(var fk:fks)jdbc.execute("ALTER TABLE "+candidate+" ADD CONSTRAINT "+
                    perfR37qQuote((String)fk.get("conname"))+" "+fk.get("definition"));
                jdbc.update("INSERT INTO "+candidate+" SELECT * FROM "+table);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM ((SELECT * FROM "+table+" EXCEPT ALL SELECT * FROM "+candidate+
                    ") UNION ALL (SELECT * FROM "+candidate+" EXCEPT ALL SELECT * FROM "+table+")) diff",Long.class)).isZero();
                // Default privileges must not leak into any new relation.
                for(String relation:java.util.stream.Stream.concat(java.util.stream.Stream.of(candidate),
                        java.util.stream.IntStream.range(0,16).mapToObj(i->"crm.rm_perf_q_p"+i)).toList()){
                    var initial=perfR37qAcl(relation);
                    for(var g:initial){
                        if(!owner.equals(g.get("grantee_name")))
                            jdbc.execute("REVOKE ALL PRIVILEGES ON "+relation+" FROM "+perfR37qGrantee(g));
                    }
                    assertThat(jdbc.queryForObject("SELECT pg_get_userbyid(relowner) FROM pg_class WHERE oid=?::regclass",String.class,relation)).isEqualTo(owner);
                }
                // Parent privileges apply to routed operations. Direct leaf access
                // is deliberately not granted, to avoid introducing a new access path.
                for(var g:grants){
                    if(owner.equals(g.get("grantee_name")))continue;
                    String privilege=(String)g.get("privilege_type");
                    assertThat(privilege).isIn("SELECT","INSERT","UPDATE","DELETE","TRUNCATE","REFERENCES","TRIGGER","MAINTAIN");
                    jdbc.execute("GRANT "+privilege+" ON "+candidate+" TO "+perfR37qGrantee(g)+
                        (Boolean.TRUE.equals(g.get("is_grantable"))?" WITH GRANT OPTION":""));
                }
                assertThat(perfR37qAcl(candidate)).containsExactlyInAnyOrderElementsOf(grants);
                jdbc.execute("ALTER TABLE "+table+" RENAME TO rm_perf_q_old");
                jdbc.execute("ALTER TABLE "+candidate+" RENAME TO customer_interaction_event");
                for(String trigger:triggers)jdbc.execute(trigger);
                // RESTRICT is the final dependency fence. Never retain writable old OID.
                jdbc.execute("DROP TABLE crm.rm_perf_q_old RESTRICT");
            });
            assertThat(eventCount(table)).isEqualTo(count);
            assertThat(interactions.history(actor,a.tenantId(),first.id(),100)).isEqualTo(historyA);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_partition_tree(?::regclass) WHERE isleaf",Integer.class,table)).isEqualTo(16);
            assertThat(jdbc.queryForObject("SELECT has_table_privilege(?,?,'SELECT WITH GRANT OPTION')",Boolean.class,role,table)).isTrue();
            assertThat(jdbc.queryForObject("SELECT has_table_privilege(?,?,'INSERT')",Boolean.class,delegate,table)).isTrue();
            for(int i=0;i<16;i++){
                String leaf="crm.rm_perf_q_p"+i;
                assertThat(jdbc.queryForObject("SELECT has_table_privilege(?,?,'SELECT')",Boolean.class,role,leaf)).isFalse();
                assertThat(jdbc.queryForObject("SELECT has_table_privilege(?,?,'INSERT')",Boolean.class,delegate,leaf)).isFalse();
            }
            // Real independent transactions in the existing service. One CAS
            // winner for the same aggregate; unrelated tenant also commits.
            var start=new java.util.concurrent.CountDownLatch(1);
            try(var pool=java.util.concurrent.Executors.newFixedThreadPool(3)){
                java.util.concurrent.Callable<Boolean> same=()->{
                    if(!start.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("start timeout");
                    try{interactions.complete(actor,a.tenantId(),first.id(),0);return true;}
                    catch(CrmConflictException expected){return false;}
                };
                var x=pool.submit(same);var y=pool.submit(same);
                var z=pool.submit(()->{if(!start.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("start timeout");
                    return interactions.complete(other,b.tenantId(),second.id(),0);});
                start.countDown();
                assertThat(java.util.List.of(x.get(30,java.util.concurrent.TimeUnit.SECONDS),y.get(30,java.util.concurrent.TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true,false);
                assertThat(z.get(30,java.util.concurrent.TimeUnit.SECONDS).rowVersion()).isEqualTo(1);
            }
            assertThat(interactions.record(actor,a.tenantId(),ca.id(),null,CrmInteractionService.Kind.NOTE,null,when,null,request).id()).isEqualTo(first.id());
            assertThat(eventCount(table)).isEqualTo(count+2);
            assertThat(interactions.history(actor,a.tenantId(),second.id(),100)).isEmpty();
            assertThat(interactions.history(actor,a.tenantId(),first.id(),100)).extracting(CrmInteractionService.Event::action)
                .containsExactlyInAnyOrder("CREATED","COMPLETED");
            System.out.println("PERF-R37Q-COMMITTED realCrm=true acl=true children=true concurrentCas=true replay=true");
        }finally{
            jdbc.execute("REVOKE ALL PRIVILEGES ON "+table+" FROM "+role+","+delegate);
            jdbc.execute("REVOKE USAGE ON SCHEMA crm FROM "+role+","+delegate);
            jdbc.execute("DROP ROLE IF EXISTS "+role+","+delegate);
        }
    }

    private java.util.List<java.util.Map<String,Object>> perfR37qAcl(String relation){
        return jdbc.queryForList("""
            SELECT pg_get_userbyid(a.grantor) AS grantor_name,
                   CASE WHEN a.grantee=0 THEN 'PUBLIC' ELSE pg_get_userbyid(a.grantee) END AS grantee_name,
                   a.grantee=0 AS is_public,a.privilege_type,a.is_grantable
            FROM pg_class c CROSS JOIN LATERAL aclexplode(COALESCE(c.relacl,acldefault('r',c.relowner))) a
            WHERE c.oid=?::regclass
            """,relation);
    }
    private static String perfR37qQuote(String name){return "\""+name.replace("\"","\"\"")+"\"";}
    private static String perfR37qGrantee(java.util.Map<String,Object> grant){
        return Boolean.TRUE.equals(grant.get("is_public"))?"PUBLIC":perfR37qQuote((String)grant.get("grantee_name"));
    }

    @Test void interactionLifecycleIsIdempotentTenantScopedAndHistoryImmutable() {
        var a=tenant();var b=tenant();
        var actorA=verified(a.actorId());var actorB=verified(b.actorId());
        var ca=customers.createCompany(actorA,a.tenantId(),"Same label",null);
        var cb=customers.createCompany(actorB,b.tenantId(),"Same label",null);
        var contactA=customers.addContact(actorA,a.tenantId(),ca.id(),
                "Private A","a@example.kz",null);
        var contactB=customers.addContact(actorB,b.tenantId(),cb.id(),
                "Private B","b@example.kz",null);
        Instant occurred=Instant.parse("2026-11-20T12:00:00Z");
        Instant due=occurred.plusSeconds(86400);
        assertThatThrownBy(()->interactions.record(actorA,a.tenantId(),cb.id(),contactB.id(),
                CrmInteractionService.Kind.CALL,a.actorId(),occurred,due,"foreignCust001"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->interactions.record(actorA,a.tenantId(),ca.id(),contactB.id(),
                CrmInteractionService.Kind.CALL,a.actorId(),occurred,due,"foreignCon001"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->interactions.record(actorA,a.tenantId(),ca.id(),contactA.id(),
                CrmInteractionService.Kind.CALL,b.actorId(),occurred,due,"foreignEmp001"))
                .isInstanceOf(SecurityException.class);

        var created=interactions.record(actorA,a.tenantId(),ca.id(),contactA.id(),
                CrmInteractionService.Kind.CALL,a.actorId(),occurred,due,"request001");
        assertThat(created.status()).isEqualTo(CrmInteractionService.Status.OPEN);
        assertThat(created.rowVersion()).isZero();
        assertThat(interactions.record(actorA,a.tenantId(),ca.id(),contactA.id(),
                CrmInteractionService.Kind.CALL,a.actorId(),occurred,due,"request001").id())
                .isEqualTo(created.id());
        assertThatThrownBy(()->interactions.record(actorA,a.tenantId(),ca.id(),contactA.id(),
                CrmInteractionService.Kind.MEETING,a.actorId(),occurred,due,"request001"))
                .isInstanceOf(IllegalArgumentException.class);

        var createdB=interactions.record(actorB,b.tenantId(),cb.id(),contactB.id(),
                CrmInteractionService.Kind.MEETING,b.actorId(),occurred,due,"request001");
        assertThat(createdB.id()).isNotEqualTo(created.id());
        assertThat(interactions.search(actorA,a.tenantId(),null,null,null,0,1)
                .getTotalElements()).isEqualTo(1L);
        assertThat(interactions.search(actorB,b.tenantId(),null,null,null,0,10)
                .getContent()).extracting(CrmInteractionService.Interaction::id)
                .containsExactly(createdB.id()).doesNotContain(created.id());
        assertThatThrownBy(()->interactions.get(actorA,a.tenantId(),createdB.id()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->interactions.get(actorA,b.tenantId(),createdB.id()))
                .isInstanceOf(SecurityException.class);

        UUID staff=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "interaction-staff-"+UUID.randomUUID(),"Employee")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),a.orgId(),
                staff,OrganizationMembershipEntity.Role.MEMBER));
        var assigned=interactions.assignResponsible(actorA,a.tenantId(),created.id(),staff,0);
        assertThat(assigned.responsibleUserId()).isEqualTo(staff);
        assertThat(assigned.rowVersion()).isEqualTo(1L);
        assertThatThrownBy(()->interactions.complete(actorA,a.tenantId(),created.id(),0))
                .isInstanceOf(IllegalStateException.class);
        var rescheduled=interactions.setNextAction(actorA,a.tenantId(),created.id(),due.plusSeconds(3600),1);
        assertThat(rescheduled.rowVersion()).isEqualTo(2L);
        var done=interactions.complete(actorA,a.tenantId(),created.id(),2);
        assertThat(done.status()).isEqualTo(CrmInteractionService.Status.COMPLETED);
        assertThat(done.rowVersion()).isEqualTo(3L);
        assertThatThrownBy(()->interactions.cancel(actorA,a.tenantId(),created.id(),3))
                .isInstanceOf(IllegalStateException.class);
        assertThat(interactions.history(actorA,a.tenantId(),created.id(),10))
                .extracting(CrmInteractionService.Event::action)
                .containsExactlyInAnyOrder("CREATED","RESPONSIBLE_ASSIGNED","NEXT_ACTION_SET","COMPLETED");
        assertThat(interactions.history(actorA,a.tenantId(),createdB.id(),10)).isEmpty();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,a.tenantId(),created.id())).isEqualTo(4);
        // CORE-CRM-04: independently verify exact owner row and ordered event chain.
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction
                WHERE tenant_id=? AND id=? AND customer_id=? AND contact_id=?
                  AND responsible_user_id=? AND created_by=? AND status='COMPLETED'
                  AND row_version=3 AND request_key='request001' AND next_action_at=?
                """,Integer.class,a.tenantId(),created.id(),ca.id(),contactA.id(),staff,a.actorId(),
                java.sql.Timestamp.from(due.plusSeconds(3600)))).isEqualTo(1);
        assertThat(jdbc.queryForList("""
                SELECT action_code FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=? ORDER BY new_version
                """,String.class,a.tenantId(),created.id()))
                .containsExactly("CREATED","RESPONSIBLE_ASSIGNED","NEXT_ACTION_SET","COMPLETED");
        assertThat(jdbc.queryForList("""
                SELECT new_version FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=? ORDER BY new_version
                """,Long.class,a.tenantId(),created.id())).containsExactly(0L,1L,2L,3L);
        assertThat(jdbc.queryForList("""
                SELECT previous_version FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=? ORDER BY new_version
                """,Long.class,a.tenantId(),created.id())).containsExactly((Long)null,0L,1L,2L);
        assertThat(jdbc.queryForList("""
                SELECT actor_id FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=? ORDER BY new_version
                """,UUID.class,a.tenantId(),created.id()))
                .containsExactly(a.actorId(),a.actorId(),a.actorId(),a.actorId());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction
                WHERE tenant_id=? AND id=? AND row_version=0 AND status='OPEN'
                  AND responsible_user_id=? AND request_key='request001'
                """,Integer.class,b.tenantId(),createdB.id(),b.actorId())).isEqualTo(1);
    }

    @Test void interactionsAreReadOnlyForTenantCrmReaderAndArchivedCustomerCannotCreate() {
        var t=tenant();var owner=verified(t.actorId());
        var customer=customers.createCompany(owner,t.tenantId(),"Active",null);
        var interaction=interactions.record(owner,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.NOTE,null,Instant.parse("2026-11-20T00:00:00Z"),
                null,"recordNotes001");

        UUID viewer=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "interaction-read-"+UUID.randomUUID(),"Viewer")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),t.orgId(),
                viewer,OrganizationMembershipEntity.Role.MEMBER));
        var role=roles.createRole(owner,t.tenantId(),
                "INTERACTION_READER","Reader");
        roles.grant(owner,t.tenantId(),role.id(),DomainPermission.CRM_READ);
        roles.assign(owner,t.tenantId(),viewer,role.id());
        roles.enable(owner,t.tenantId());
        assertThat(interactions.get(verified(viewer),t.tenantId(),interaction.id()).id())
                .isEqualTo(interaction.id());
        assertThatThrownBy(()->interactions.complete(verified(viewer),t.tenantId(),
                interaction.id(),0)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->interactions.record(verified(viewer),t.tenantId(),
                customer.id(),null,CrmInteractionService.Kind.CALL,null,
                Instant.parse("2026-11-20T00:00:00Z"),null,"viewerCreate01"))
                .isInstanceOf(SecurityException.class);
        // An OWNER with enforced RBAC is not a wildcard operational actor.
        assertThatThrownBy(()->interactions.record(owner,t.tenantId(),customer.id(),
                null,CrmInteractionService.Kind.CALL,null,
                Instant.parse("2026-11-20T00:00:00Z"),null,"ownerDenied001"))
                .isInstanceOf(SecurityException.class);
    }

    /**
     * CRM-U02/U04/U07: a single CRM employee journey through persisted
     * customer, contact, interaction, follow-up, contract and history.
     * No simulated HTTP, and no unowned order/payment projection.
     */
    @Test void crmSvc01CustomerContactInteractionAndContractJourneyPersistsAcrossReads() {
        var a=tenant();
        var b=tenant();
        var owner=verified(a.actorId());
        var outsider=verified(b.actorId());
        var company=customers.createCompany(owner,a.tenantId(),"Journey Logistics",null);
        var person=customers.addContact(owner,a.tenantId(),company.id(),
                "Journey Contact","journey-"+UUID.randomUUID()+"@example.kz",null);
        // Mutation response intentionally does not expose contact PII.
        assertThat(person.name()).isNull();
        assertThat(person.email()).isNull();
        assertThat(queries.getContact(owner,a.tenantId(),person.id()).name())
                .isEqualTo("Journey Contact");
        assertThat(queries.customers(owner,a.tenantId(),
                new CustomerSearch("COMPANY","ACTIVE",null,"Journey Logistics"),0,10)
                .getContent()).extracting(CustomerSummary::id).contains(company.id());
        assertThat(queries.contacts(owner,a.tenantId(),
                new ContactSearch(company.id(),"ACTIVE",null),0,10)
                .getContent()).extracting(ContactSummary::id).contains(person.id());

        Instant when=Instant.parse("2026-11-21T10:00:00Z");
        var entry=interactions.record(owner,a.tenantId(),company.id(),person.id(),
                CrmInteractionService.Kind.CALL,a.actorId(),when,when.plusSeconds(86400),
                "journey-"+UUID.randomUUID());
        assertThat(interactions.record(owner,a.tenantId(),company.id(),person.id(),
                CrmInteractionService.Kind.CALL,a.actorId(),when,when.plusSeconds(86400),
                jdbc.queryForObject("""
                    SELECT request_key FROM crm.customer_interaction
                    WHERE tenant_id=? AND id=?
                    """,String.class,a.tenantId(),entry.id())).id()).isEqualTo(entry.id());
        assertThat(interactions.get(owner,a.tenantId(),entry.id()).status())
                .isEqualTo(CrmInteractionService.Status.OPEN);
        var followup=interactions.setNextAction(owner,a.tenantId(),entry.id(),
                when.plusSeconds(172800),0);
        var finished=interactions.complete(owner,a.tenantId(),entry.id(),followup.rowVersion());
        assertThat(finished.status()).isEqualTo(CrmInteractionService.Status.COMPLETED);
        assertThat(interactions.search(owner,a.tenantId(),company.id(),null,
                CrmInteractionService.Status.COMPLETED,0,10).getContent())
                .extracting(CrmInteractionService.Interaction::id).containsExactly(entry.id());
        assertThat(interactions.history(owner,a.tenantId(),entry.id(),10))
                .extracting(CrmInteractionService.Event::action)
                .containsExactlyInAnyOrder("CREATED","NEXT_ACTION_SET","COMPLETED");

        LocalDate today=LocalDate.of(2026,11,22);
        var contract=contracts.create(owner,a.tenantId(),company.id(),"JOURNEY-"+UUID.randomUUID(),
                today,today.plusDays(45),today);
        var activated=contracts.changeStatus(owner,a.tenantId(),contract.id(),
                CustomerContractEntity.Status.ACTIVE,contract.rowVersion(),today);
        assertThat(contracts.get(owner,a.tenantId(),contract.id(),today,30).status())
                .isEqualTo(CustomerContractEntity.Status.ACTIVE);
        assertThat(activated.rowVersion()).isGreaterThan(contract.rowVersion());
        assertThat(history.contractHistory(owner,a.tenantId(),contract.id(),10))
                .isNotEmpty();
        assertThatThrownBy(()->queries.getContact(outsider,a.tenantId(),person.id()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->interactions.get(owner,b.tenantId(),entry.id()))
                .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction WHERE tenant_id=? AND id=?
                """,Integer.class,b.tenantId(),entry.id())).isZero();
    }

    /**
     * CRM-U04 negative journey: a read-only employee can review an activity
     * but cannot mutate it, and role revocation removes further read access.
     */
    @Test void crmSvc03ReadonlyEmployeeCannotCompleteOrReadAfterPermissionRevoke() {
        var t=tenant();
        var owner=verified(t.actorId());
        var company=customers.createCompany(owner,t.tenantId(),"Read-only Journey",null);
        var entry=interactions.record(owner,t.tenantId(),company.id(),null,
                CrmInteractionService.Kind.MEETING,t.actorId(),
                Instant.parse("2026-11-21T11:00:00Z"),null,"reader-"+UUID.randomUUID());
        UUID viewer=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "crm-journey-viewer-"+UUID.randomUUID(),"CRM reader")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(
                UUID.randomUUID(),t.orgId(),viewer,OrganizationMembershipEntity.Role.MEMBER));
        var r=roles.createRole(owner,t.tenantId(),
                "CRM_JOURNEY_READER","Read only journey");
        roles.grant(owner,t.tenantId(),r.id(),DomainPermission.CRM_READ);
        roles.assign(owner,t.tenantId(),viewer,r.id());
        roles.enable(owner,t.tenantId());
        var reader=verified(viewer);
        assertThat(interactions.get(reader,t.tenantId(),entry.id()).id()).isEqualTo(entry.id());
        int events=jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,t.tenantId(),entry.id());
        assertThatThrownBy(()->interactions.complete(reader,t.tenantId(),entry.id(),0))
                .isInstanceOf(SecurityException.class);
        assertThat(interactions.get(reader,t.tenantId(),entry.id()).status())
                .isEqualTo(CrmInteractionService.Status.OPEN);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,t.tenantId(),entry.id())).isEqualTo(events);
        roles.revoke(owner,t.tenantId(),r.id(),DomainPermission.CRM_READ);
        assertThatThrownBy(()->interactions.get(reader,t.tenantId(),entry.id()))
                .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,t.tenantId(),entry.id())).isEqualTo(events);
    }

    /**
     * CRM-U03: an employee must not infer consent from contact existence;
     * purpose-scoped grant/revoke events stay immutable and are idempotent.
     * This is NOT marketing dispatch qualification.
     */
    @Test void crmSvc04ConsentLifecycleRevocationOverridesGrantWithoutDuplicateEvents() {
        var a=tenant();
        var b=tenant();
        var actor=verified(a.actorId());
        var foreign=verified(b.actorId());
        var customer=customers.createCompany(actor,a.tenantId(),"Consent Journey",null);
        var contact=customers.addContact(actor,a.tenantId(),customer.id(),
                "Private contact","journey-"+UUID.randomUUID()+"@example.kz",null);
        assertThat(queries.hasEmailConsent(actor,a.tenantId(),contact.id(),"updates")).isFalse();
        String grantKey="crm-grant-"+UUID.randomUUID();
        UUID grant=customers.recordEmailConsentOnce(actor,a.tenantId(),contact.id(),true,
                "updates","v1","EMPLOYEE",grantKey);
        assertThat(customers.recordEmailConsentOnce(actor,a.tenantId(),contact.id(),true,
                "updates","v1","EMPLOYEE",grantKey)).isEqualTo(grant);
        assertThat(queries.hasEmailConsent(actor,a.tenantId(),contact.id(),"updates")).isTrue();
        assertThat(queries.hasEmailConsent(actor,a.tenantId(),contact.id(),"marketing")).isFalse();
        assertThatThrownBy(()->customers.recordEmailConsentOnce(actor,a.tenantId(),contact.id(),
                false,"updates","v1","EMPLOYEE",grantKey))
                .isInstanceOf(IllegalArgumentException.class);
        UUID revoked=customers.recordEmailConsentOnce(actor,a.tenantId(),contact.id(),false,
                "updates","v1","EMPLOYEE","crm-revoke-"+UUID.randomUUID());
        assertThat(revoked).isNotEqualTo(grant);
        assertThat(queries.hasEmailConsent(actor,a.tenantId(),contact.id(),"updates")).isFalse();
        assertThatThrownBy(()->queries.hasEmailConsent(foreign,a.tenantId(),
                contact.id(),"updates")).isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.email_consent_event
                WHERE tenant_id=? AND contact_id=? AND purpose='updates'
                """,Integer.class,a.tenantId(),contact.id())).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.email_consent_event
                WHERE tenant_id=? AND contact_id=? AND purpose='updates'
                """,Integer.class,b.tenantId(),contact.id())).isZero();
    }

    /**
     * CRM-U11: active contracts fence archive; rejected archive has zero
     * customer-history delta. Restoring a legitimately archived client
     * preserves its contacts and interaction timeline.
     */
    @Test void crmSvc05CustomerArchiveContractGuardAndRestorePreserveTimeline() {
        var a=tenant();
        var actor=verified(a.actorId());
        var customer=customers.createCompany(actor,a.tenantId(),"Lifecycle Journey",null);
        var contact=customers.addContact(actor,a.tenantId(),customer.id(),
                "Lifecycle Contact",null,null);
        var interaction=interactions.record(actor,a.tenantId(),customer.id(),contact.id(),
                CrmInteractionService.Kind.CALL,a.actorId(),
                Instant.parse("2026-11-20T12:00:00Z"),null,
                "lifecycle-"+UUID.randomUUID());
        LocalDate today=LocalDate.of(2026,11,22);
        var contract=contracts.create(actor,a.tenantId(),customer.id(),
                "LC-"+UUID.randomUUID(),today,today.plusDays(45),today);
        contracts.changeStatus(actor,a.tenantId(),contract.id(),
                CustomerContractEntity.Status.ACTIVE,contract.rowVersion(),today);
        int before=jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_change_event
                WHERE tenant_id=? AND customer_id=?
                """,Integer.class,a.tenantId(),customer.id());
        assertThatThrownBy(()->customers.archiveCustomer(actor,a.tenantId(),
                customer.id(),0)).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_change_event
                WHERE tenant_id=? AND customer_id=?
                """,Integer.class,a.tenantId(),customer.id())).isEqualTo(before);
        assertThat(queries.customerStatus(actor,a.tenantId(),customer.id()))
                .isEqualTo(CrmCustomerEntity.Status.ACTIVE);

        var withoutContract=customers.createCompany(actor,a.tenantId(),
                "Archive Allowed",null);
        var retainedContact=customers.addContact(actor,a.tenantId(),withoutContract.id(),
                "Retained PII",null,null);
        customers.archiveCustomer(actor,a.tenantId(),withoutContract.id(),0);
        assertThat(queries.customerStatus(actor,a.tenantId(),withoutContract.id()))
                .isEqualTo(CrmCustomerEntity.Status.ARCHIVED);
        assertThatThrownBy(()->queries.getContact(actor,a.tenantId(),retainedContact.id()))
                .isInstanceOf(IllegalArgumentException.class);
        customers.restoreCustomer(actor,a.tenantId(),withoutContract.id(),1);
        assertThat(queries.getContact(actor,a.tenantId(),retainedContact.id()).name())
                .isEqualTo("Retained PII");
        assertThat(history.customerHistory(actor,a.tenantId(),withoutContract.id(),10))
                .extracting(CrmHistoryService.CustomerChange::action)
                .containsExactly("RESTORED","ARCHIVED");
        assertThat(interactions.get(actor,a.tenantId(),interaction.id()).customerId())
                .isEqualTo(customer.id());
    }

    /**
     * CRM-99 P0 consent safety: a previously consented contact or parent
     * cannot remain eligible for communications after archival.
     */
    @Test void crm99ArchivedContactAndParentNeverRemainCommunicationEligible() {
        var t=tenant();
        var owner=verified(t.actorId());
        var customer=customers.createCompany(owner,t.tenantId(),
                "Archive Consent Safety",null);
        var contact=customers.addContact(owner,t.tenantId(),customer.id(),
                "Consent Subject",null,null);
        UUID grant=customers.recordEmailConsentOnce(owner,t.tenantId(),contact.id(),
                true,"transactional","v1","CUSTOMER_FORM",
                "c99-grant-"+UUID.randomUUID());
        assertThat(grant).isNotNull();
        assertThat(queries.hasEmailConsent(owner,t.tenantId(),
                contact.id(),"transactional")).isTrue();
        customers.archiveContact(owner,t.tenantId(),contact.id(),0);
        assertThat(queries.hasEmailConsent(owner,t.tenantId(),
                contact.id(),"transactional")).isFalse();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.email_consent_event
                WHERE tenant_id=? AND contact_id=?
                """,Integer.class,t.tenantId(),contact.id())).isEqualTo(1);

        var second=customers.addContact(owner,t.tenantId(),customer.id(),
                "Second Subject",null,null);
        customers.recordEmailConsentOnce(owner,t.tenantId(),second.id(),true,
                "transactional","v1","CUSTOMER_FORM",
                "c99-parent-"+UUID.randomUUID());
        assertThat(queries.hasEmailConsent(owner,t.tenantId(),
                second.id(),"transactional")).isTrue();
        customers.archiveCustomer(owner,t.tenantId(),customer.id(),0);
        assertThat(queries.hasEmailConsent(owner,t.tenantId(),
                second.id(),"transactional")).isFalse();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.email_consent_event
                WHERE tenant_id=? AND contact_id=?
                """,Integer.class,t.tenantId(),second.id())).isEqualTo(1);
    }

    /**
     * CRM-99 / human behavior: an operator may not assign responsibility
     * to a suspended or foreign employee, and a failed assignment must not
     * advance revision or create an immutable audit event.
     */
    @Test void crm99ForeignAndSuspendedAssigneeProduceZeroInteractionSideEffects() {
        var a=tenant();
        var b=tenant();
        var owner=verified(a.actorId());
        var company=customers.createCompany(owner,a.tenantId(),"Assignment Safety",null);
        var interaction=interactions.record(owner,a.tenantId(),company.id(),null,
                CrmInteractionService.Kind.MEETING,a.actorId(),
                Instant.parse("2026-11-22T09:00:00Z"),null,
                "c99-assign-"+UUID.randomUUID());
        int before=jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,a.tenantId(),interaction.id());
        assertThatThrownBy(()->interactions.assignResponsible(owner,a.tenantId(),
                interaction.id(),b.actorId(),0)).isInstanceOf(SecurityException.class);

        UUID member=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "c99-inactive-"+UUID.randomUUID(),"Suspended agent")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),
                a.orgId(),member,OrganizationMembershipEntity.Role.MEMBER));
        jdbc.update("UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=?",member);
        assertThatThrownBy(()->interactions.assignResponsible(owner,a.tenantId(),
                interaction.id(),member,0)).isInstanceOf(SecurityException.class);
        var persisted=interactions.get(owner,a.tenantId(),interaction.id());
        assertThat(persisted.rowVersion()).isZero();
        assertThat(persisted.responsibleUserId()).isEqualTo(a.actorId());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,a.tenantId(),interaction.id())).isEqualTo(before);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,b.tenantId(),interaction.id())).isZero();
    }

    @Test void postgresInteractionEventsAreImmutableAndContactOwnershipIsTenantQualified()
            throws Exception {
        try(var connection=java.util.Objects.requireNonNull(jdbc.getDataSource()).getConnection()){
            org.junit.jupiter.api.Assumptions.assumeTrue(
                    connection.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
        var t=tenant();var actor=verified(t.actorId());
        var a=customers.createCompany(actor,t.tenantId(),"Client A",null);
        var b=customers.createCompany(actor,t.tenantId(),"Client B",null);
        var contactB=customers.addContact(actor,t.tenantId(),b.id(),
                "Private contact","private@example.kz",null);
        Instant at=Instant.parse("2026-11-22T12:00:00Z");
        assertThatThrownBy(()->interactions.record(actor,t.tenantId(),a.id(),contactB.id(),
                CrmInteractionService.Kind.CALL,null,at,null,"wrongOwner001"))
                .isInstanceOf(IllegalArgumentException.class);
        var interaction=interactions.record(actor,t.tenantId(),a.id(),null,
                CrmInteractionService.Kind.CALL,null,at,null,"goodOwner001");
        assertThatThrownBy(()->jdbc.update("""
                UPDATE crm.customer_interaction_event SET action_code='CANCELLED'
                WHERE tenant_id=? AND interaction_id=?
                """,t.tenantId(),interaction.id()))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->jdbc.update("""
                DELETE FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,t.tenantId(),interaction.id()))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(interactions.history(actor,t.tenantId(),interaction.id(),10))
                .extracting(CrmInteractionService.Event::action).containsExactly("CREATED");
    }

    /**
     * CRM-R2-A03/A07: archived parent denies new work and rescheduling,
     * while an already committed identical request remains replayable.
     * Failed commands must preserve row version and immutable event count.
     */
    @Test void crmR2ArchivedCustomerFencesNewAndChangedInteractionsButKeepsReplay() {
        var t=tenant();
        var actor=verified(t.actorId());
        var customer=customers.createCompany(actor,t.tenantId(),"R2 Parent Archive",null);
        Instant at=Instant.parse("2026-11-21T11:00:00Z");
        Instant followup=at.plusSeconds(86400);
        String key="r2-parent-"+UUID.randomUUID();
        var created=interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.CALL,t.actorId(),at,followup,key);
        int before=jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,t.tenantId(),created.id());

        customers.archiveCustomer(actor,t.tenantId(),customer.id(),0);
        assertThat(interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.CALL,t.actorId(),at,followup,key).id())
                .isEqualTo(created.id());
        assertThatThrownBy(()->interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.CALL,t.actorId(),at,followup,
                "r2-new-"+UUID.randomUUID()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->interactions.assignResponsible(actor,t.tenantId(),
                created.id(),t.actorId(),0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->interactions.setNextAction(actor,t.tenantId(),
                created.id(),followup.plusSeconds(3600),0))
                .isInstanceOf(IllegalArgumentException.class);

        var persisted=interactions.get(actor,t.tenantId(),created.id());
        assertThat(persisted.rowVersion()).isZero();
        assertThat(persisted.status()).isEqualTo(CrmInteractionService.Status.OPEN);
        assertThat(persisted.nextActionAt()).isEqualTo(followup);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,t.tenantId(),created.id())).isEqualTo(before);
    }

    /** CRM-R2-D02: a duplicate idempotency key with changed intent must not mutate state. */
    @Test void crmR2ChangedReplayPayloadKeepsSingleInteractionAndEvent() {
        var t=tenant();
        var actor=verified(t.actorId());
        var customer=customers.createCompany(actor,t.tenantId(),"Replay Boundary",null);
        Instant at=Instant.parse("2026-11-21T10:00:00Z");
        String key="r2-conflict-"+UUID.randomUUID();
        var original=interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.CALL,t.actorId(),at,null,key);
        assertThatThrownBy(()->interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.EMAIL,t.actorId(),at,null,key))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.CALL,t.actorId(),at,null,key).id())
                .isEqualTo(original.id());
        assertThat(interactions.get(actor,t.tenantId(),original.id()).rowVersion()).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction
                WHERE tenant_id=? AND request_key=?
                """,Integer.class,t.tenantId(),key)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,t.tenantId(),original.id())).isEqualTo(1);
    }

    /** CRM-R2-D04/D05: final states are mutually exclusive and cannot add events on retry. */
    @Test void crmR2TerminalTransitionRejectsOppositeAndDuplicateWithoutSideEffects() {
        var t=tenant();
        var actor=verified(t.actorId());
        var customer=customers.createCompany(actor,t.tenantId(),"Terminal Boundary",null);
        var interaction=interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.MEETING,t.actorId(),
                Instant.parse("2026-11-21T09:00:00Z"),null,
                "r2-terminal-"+UUID.randomUUID());
        var cancelled=interactions.cancel(actor,t.tenantId(),interaction.id(),0);
        assertThat(cancelled.status()).isEqualTo(CrmInteractionService.Status.CANCELLED);
        assertThat(cancelled.rowVersion()).isEqualTo(1);
        int before=jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,t.tenantId(),interaction.id());
        assertThatThrownBy(()->interactions.complete(actor,t.tenantId(),interaction.id(),1))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->interactions.cancel(actor,t.tenantId(),interaction.id(),1))
                .isInstanceOf(IllegalStateException.class);
        assertThat(interactions.get(actor,t.tenantId(),interaction.id()).rowVersion()).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,t.tenantId(),interaction.id())).isEqualTo(before);
    }

    /** CRM-R2-D06/D07: invalid revision and stale follow-up do not change deadline or audit. */
    @Test void crmR2InvalidAndStaleMutationPreservesFollowupAndAudit() {
        var t=tenant();
        var actor=verified(t.actorId());
        var customer=customers.createCompany(actor,t.tenantId(),"Stale Boundary",null);
        Instant at=Instant.parse("2026-11-20T09:00:00Z");
        Instant due=at.plusSeconds(86400);
        var interaction=interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.CALL,t.actorId(),at,due,
                "r2-stale-"+UUID.randomUUID());
        var moved=interactions.setNextAction(actor,t.tenantId(),interaction.id(),
                due.plusSeconds(3600),0);
        int before=jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,t.tenantId(),interaction.id());
        assertThatThrownBy(()->interactions.assignResponsible(actor,t.tenantId(),
                interaction.id(),t.actorId(),-1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->interactions.setNextAction(actor,t.tenantId(),
                interaction.id(),due.plusSeconds(7200),0))
                .isInstanceOf(IllegalStateException.class);
        var latest=interactions.get(actor,t.tenantId(),interaction.id());
        assertThat(latest.rowVersion()).isEqualTo(moved.rowVersion());
        assertThat(latest.nextActionAt()).isEqualTo(moved.nextActionAt());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,t.tenantId(),interaction.id())).isEqualTo(before);
    }

    /**
     * CRM-R2.1B / D04: real PostgreSQL threads compete for the same row version.
     * Exactly one terminal command commits, with exactly one additional audit event.
     */
    @Test void crmR21bPostgresConcurrentCompleteAndCancelAreSingleWinner() throws Exception {
        try (var cn=java.util.Objects.requireNonNull(jdbc.getDataSource()).getConnection()) {
            org.junit.jupiter.api.Assumptions.assumeTrue(
                    cn.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
        var t=tenant(); var actor=verified(t.actorId());
        var customer=customers.createCompany(actor,t.tenantId(),"Parallel Terminal",null);
        var created=interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.CALL,t.actorId(),
                Instant.parse("2026-11-21T10:00:00Z"),null,
                "parallel-terminal-"+UUID.randomUUID());
        var begin=new java.util.concurrent.CountDownLatch(1);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Boolean> complete=()->{
                if(!begin.await(10,java.util.concurrent.TimeUnit.SECONDS))
                    throw new AssertionError("Concurrent barrier timeout");
                try { interactions.complete(actor,t.tenantId(),created.id(),0); return true; }
                catch(IllegalStateException expected) { return false; }
            };
            java.util.concurrent.Callable<Boolean> cancel=()->{
                if(!begin.await(10,java.util.concurrent.TimeUnit.SECONDS))
                    throw new AssertionError("Concurrent barrier timeout");
                try { interactions.cancel(actor,t.tenantId(),created.id(),0); return true; }
                catch(IllegalStateException expected) { return false; }
            };
            var first=pool.submit(complete);
            var second=pool.submit(cancel);
            begin.countDown();
            boolean a=first.get(20,java.util.concurrent.TimeUnit.SECONDS);
            boolean b=second.get(20,java.util.concurrent.TimeUnit.SECONDS);
            assertThat(a ^ b).isTrue();
            var persisted=interactions.get(actor,t.tenantId(),created.id());
            assertThat(persisted.rowVersion()).isEqualTo(1);
            assertThat(persisted.status()).isIn(
                    CrmInteractionService.Status.COMPLETED,
                    CrmInteractionService.Status.CANCELLED);
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.customer_interaction_event
                    WHERE tenant_id=? AND interaction_id=?
                    """,Integer.class,t.tenantId(),created.id())).isEqualTo(2);
            assertThat(interactions.history(actor,t.tenantId(),created.id(),10))
                    .extracting(CrmInteractionService.Event::action)
                    .containsExactlyInAnyOrder("CREATED",
                            persisted.status()==CrmInteractionService.Status.COMPLETED
                                    ?"COMPLETED":"CANCELLED");
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * CRM-R2.1B / A07: archive and creation run in distinct PostgreSQL
     * transactions. The archive must commit; a concurrent record can either
     * precede it or fail, but subsequent new interactions always fail.
     */
    @Test void crmR21bPostgresConcurrentArchiveAndRecordFenceNewActivity() throws Exception {
        try (var cn=java.util.Objects.requireNonNull(jdbc.getDataSource()).getConnection()) {
            org.junit.jupiter.api.Assumptions.assumeTrue(
                    cn.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
        var t=tenant();var actor=verified(t.actorId());
        var customer=customers.createCompany(actor,t.tenantId(),"Archive Race",null);
        var started=new java.util.concurrent.CountDownLatch(1);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        String requestKey="parallel-archive-"+UUID.randomUUID();
        try {
            var archive=pool.submit(()->{
                if(!started.await(10,java.util.concurrent.TimeUnit.SECONDS))
                    throw new AssertionError("Concurrent barrier timeout");
                customers.archiveCustomer(actor,t.tenantId(),customer.id(),0);
                return true;
            });
            var record=pool.submit(()->{
                if(!started.await(10,java.util.concurrent.TimeUnit.SECONDS))
                    throw new AssertionError("Concurrent barrier timeout");
                try {
                    return interactions.record(actor,t.tenantId(),customer.id(),null,
                            CrmInteractionService.Kind.CALL,t.actorId(),
                            Instant.parse("2026-11-21T12:00:00Z"),null,requestKey).id();
                } catch(IllegalArgumentException expected) {
                    return (UUID)null;
                }
            });
            started.countDown();
            assertThat(archive.get(20,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            UUID created=record.get(20,java.util.concurrent.TimeUnit.SECONDS);
            assertThat(queries.customerStatus(actor,t.tenantId(),customer.id()))
                    .isEqualTo(CrmCustomerEntity.Status.ARCHIVED);
            int count=jdbc.queryForObject("""
                    SELECT count(*) FROM crm.customer_interaction
                    WHERE tenant_id=? AND customer_id=? AND request_key=?
                    """,Integer.class,t.tenantId(),customer.id(),requestKey);
            assertThat(count).isEqualTo(created==null?0:1);
            assertThatThrownBy(()->interactions.record(actor,t.tenantId(),customer.id(),null,
                    CrmInteractionService.Kind.CALL,t.actorId(),
                    Instant.parse("2026-11-21T12:00:00Z"),null,
                    "new-after-archive-"+UUID.randomUUID()))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.customer_interaction_event e
                    JOIN crm.customer_interaction i
                      ON i.tenant_id=e.tenant_id AND i.id=e.interaction_id
                    WHERE i.tenant_id=? AND i.customer_id=?
                    """,Integer.class,t.tenantId(),customer.id())).isEqualTo(count);
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * CRM-R2.1B / E03: an already-admitted CRM assignment commits first.
     * Genuine owner-only IAM suspension must wait for the open CRM transaction.
     */
    @Test void crmR21bPostgresAssignmentCommitsBeforeTrustedSuspension() throws Exception {
        try (var connection=java.util.Objects.requireNonNull(jdbc.getDataSource()).getConnection()) {
            org.junit.jupiter.api.Assumptions.assumeTrue(
                    connection.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
        var t=tenant();
        var actor=verified(t.actorId());
        UUID employee=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "fenced-staff-"+UUID.randomUUID(),"Fenced employee")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),
                t.orgId(),employee,OrganizationMembershipEntity.Role.MEMBER));
        var customer=customers.createCompany(actor,t.tenantId(),"Admission First",null);
        var interaction=interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.CALL,t.actorId(),
                Instant.parse("2026-11-21T08:00:00Z"),null,
                "fenced-admit-"+UUID.randomUUID());

        var admitted=new java.util.concurrent.CountDownLatch(1);
        var allowCommit=new java.util.concurrent.CountDownLatch(1);
        var suspendStarted=new java.util.concurrent.CountDownLatch(1);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        try (var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var command=pool.submit(()->tx.execute(status->{
                interactions.assignResponsible(actor,t.tenantId(),interaction.id(),employee,0);
                admitted.countDown();
                try {
                    if(!allowCommit.await(15,java.util.concurrent.TimeUnit.SECONDS))
                        throw new IllegalStateException("Assignment release timed out");
                } catch(InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return true;
            }));
            assertThat(admitted.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var suspension=pool.submit(()->{
                suspendStarted.countDown();
                tenantAccess.suspendMember(actor,t.tenantId(),employee);
                return true;
            });
            assertThat(suspendStarted.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            try {
                assertThatThrownBy(()->suspension.get(300,java.util.concurrent.TimeUnit.MILLISECONDS))
                        .isInstanceOf(java.util.concurrent.TimeoutException.class);
            } finally {
                allowCommit.countDown();
            }
            assertThat(command.get(20,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(suspension.get(20,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        }
        var after=interactions.get(actor,t.tenantId(),interaction.id());
        assertThat(after.rowVersion()).isEqualTo(1);
        assertThat(after.responsibleUserId()).isEqualTo(employee);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,t.tenantId(),interaction.id())).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND target_user_id=? AND action_code='MEMBER_SUSPENDED'
                """,Integer.class,t.tenantId(),employee)).isEqualTo(1);
        assertThatThrownBy(()->interactions.assignResponsible(
                actor,t.tenantId(),interaction.id(),employee,1))
                .isInstanceOf(SecurityException.class);
        assertThat(interactions.get(actor,t.tenantId(),interaction.id()).rowVersion()).isEqualTo(1);
        assertOffboardCreateOrder(true);
        assertOffboardCreateOrder(false);
    }

    private void assertOffboardCreateOrder(boolean creationFirst) throws Exception {
        var t=tenant();var owner=verified(t.actorId());
        UUID employee=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
            "crm-offboard-"+UUID.randomUUID(),"CRM employee")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),t.orgId(),employee,
            OrganizationMembershipEntity.Role.MEMBER));
        var customer=customers.createCompany(owner,t.tenantId(),"Offboard CRM",null);
        long version=jdbc.queryForObject("SELECT row_version FROM public.iam_org_membership WHERE organization_id=? AND user_id=?",
            Long.class,t.orgId(),employee);
        String key="crm-offboard-"+UUID.randomUUID();
        Instant occurred=Instant.parse("2026-11-21T08:00:00Z");
        Runnable create=()->interactions.record(owner,t.tenantId(),customer.id(),null,
            CrmInteractionService.Kind.CALL,employee,occurred,null,key);
        Runnable offboard=()->separation.offboard(owner,t.tenantId(),employee,version);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        var held=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var holderPid=new java.util.concurrent.CompletableFuture<Integer>();
        var waiterPid=new java.util.concurrent.CompletableFuture<Integer>();
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
            try{
                var first=pool.submit(()->tx.execute(status->{
                    holderPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    (creationFirst?create:offboard).run();
                    held.countDown();
                    try{
                        if(!release.await(20,java.util.concurrent.TimeUnit.SECONDS))
                            throw new IllegalStateException("CRM offboard race timeout");
                    }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
                    return true;
                }));
                assertThat(held.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                var second=pool.submit(()->tx.execute(status->{
                    waiterPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    (creationFirst?offboard:create).run();
                    return true;
                }));
                int holder=holderPid.get(5,java.util.concurrent.TimeUnit.SECONDS);
                int waiter=waiterPid.get(5,java.util.concurrent.TimeUnit.SECONDS);
                long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
                boolean blocked=false;
                while(System.nanoTime()<deadline){
                    blocked=Boolean.TRUE.equals(jdbc.queryForObject(
                        "SELECT CAST(? AS INTEGER)=ANY(pg_blocking_pids(?))",Boolean.class,holder,waiter));
                    if(blocked)break;
                    Thread.sleep(20);
                }
                assertThat(blocked).as("actual CRM/offboard PostgreSQL lock wait").isTrue();
                release.countDown();
                assertThat(first.get(15,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                if(creationFirst)assertThat(second.get(15,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                else assertThatThrownBy(()->second.get(15,java.util.concurrent.TimeUnit.SECONDS))
                    .isInstanceOf(java.util.concurrent.ExecutionException.class).hasRootCauseInstanceOf(SecurityException.class);
            }finally{release.countDown();}
        }
        int count=creationFirst?1:0;
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.customer_interaction WHERE tenant_id=?",Integer.class,t.tenantId()))
            .isEqualTo(count);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.customer_interaction_event WHERE tenant_id=?",Integer.class,t.tenantId()))
            .isEqualTo(count);
        assertThat(recovery.review(owner,t.tenantId(),employee).pending().get(EmployeeResponsibilityProbe.Domain.CRM))
            .isEqualTo((long)count);
        assertThatThrownBy(create::run).isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.customer_interaction_event WHERE tenant_id=?",Integer.class,t.tenantId()))
            .isEqualTo(count);
    }

    /**
     * CRM-R2.1B / E03: owner commits member suspension first; a waiting
     * assignment must fail without changing the interaction or its audit.
     */
    @Test void crmR21bPostgresTrustedSuspensionCommitsBeforeAssignment() throws Exception {
        try (var connection=java.util.Objects.requireNonNull(jdbc.getDataSource()).getConnection()) {
            org.junit.jupiter.api.Assumptions.assumeTrue(
                    connection.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
        var t=tenant();
        var actor=verified(t.actorId());
        UUID employee=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "suspend-first-"+UUID.randomUUID(),"Suspend first employee")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),
                t.orgId(),employee,OrganizationMembershipEntity.Role.MEMBER));
        var customer=customers.createCompany(actor,t.tenantId(),"Suspension First",null);
        var interaction=interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.CALL,t.actorId(),
                Instant.parse("2026-11-21T09:00:00Z"),null,
                "fenced-suspend-"+UUID.randomUUID());
        var suspended=new java.util.concurrent.CountDownLatch(1);
        var allowCommit=new java.util.concurrent.CountDownLatch(1);
        var commandStarted=new java.util.concurrent.CountDownLatch(1);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        try (var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var suspension=pool.submit(()->tx.execute(status->{
                tenantAccess.suspendMember(actor,t.tenantId(),employee);
                suspended.countDown();
                try {
                    if(!allowCommit.await(15,java.util.concurrent.TimeUnit.SECONDS))
                        throw new IllegalStateException("Suspension release timed out");
                } catch(InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return true;
            }));
            assertThat(suspended.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var command=pool.submit(()->{
                commandStarted.countDown();
                try {
                    interactions.assignResponsible(actor,t.tenantId(),interaction.id(),employee,0);
                    return true;
                } catch(SecurityException expected) {
                    return false;
                }
            });
            assertThat(commandStarted.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            try {
                assertThatThrownBy(()->command.get(300,java.util.concurrent.TimeUnit.MILLISECONDS))
                        .isInstanceOf(java.util.concurrent.TimeoutException.class);
            } finally {
                allowCommit.countDown();
            }
            assertThat(suspension.get(20,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(command.get(20,java.util.concurrent.TimeUnit.SECONDS)).isFalse();
        }
        var after=interactions.get(actor,t.tenantId(),interaction.id());
        assertThat(after.rowVersion()).isZero();
        assertThat(after.responsibleUserId()).isEqualTo(t.actorId());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,t.tenantId(),interaction.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM public.iam_tenant_rbac_event
                WHERE tenant_id=? AND target_user_id=? AND action_code='MEMBER_SUSPENDED'
                """,Integer.class,t.tenantId(),employee)).isEqualTo(1);
    }

    /** CRM-R2.1B: force both terminal commit orders with two real PG transactions. */
    @Test void crmR21bPostgresBothTerminalCommitOrdersAreLinearizable() throws Exception {
        requirePostgresR21b();
        assertTerminalOrderR21b(true);
        assertTerminalOrderR21b(false);
    }

    private void assertTerminalOrderR21b(boolean completeFirst) throws Exception {
        var t=tenant();var actor=verified(t.actorId());
        var customer=customers.createCompany(actor,t.tenantId(),"Ordered Terminal",null);
        var item=interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.CALL,t.actorId(),
                Instant.parse("2026-11-21T12:00:00Z"),null,
                "ordered-terminal-"+UUID.randomUUID());
        var firstChanged=new java.util.concurrent.CountDownLatch(1);
        var releaseFirst=new java.util.concurrent.CountDownLatch(1);
        var secondStarted=new java.util.concurrent.CountDownLatch(1);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->tx.execute(status->{
                if(completeFirst) interactions.complete(actor,t.tenantId(),item.id(),0);
                else interactions.cancel(actor,t.tenantId(),item.id(),0);
                firstChanged.countDown();
                try {
                    if(!releaseFirst.await(15,java.util.concurrent.TimeUnit.SECONDS))
                        throw new IllegalStateException("First terminal commit timeout");
                } catch(InterruptedException e) {
                    Thread.currentThread().interrupt();throw new IllegalStateException(e);
                }
                return true;
            }));
            assertThat(firstChanged.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var second=pool.submit(()->{
                secondStarted.countDown();
                try {
                    if(completeFirst) interactions.cancel(actor,t.tenantId(),item.id(),0);
                    else interactions.complete(actor,t.tenantId(),item.id(),0);
                    return true;
                } catch(IllegalStateException expected) { return false; }
            });
            assertThat(secondStarted.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            try {
                assertThatThrownBy(()->second.get(300,java.util.concurrent.TimeUnit.MILLISECONDS))
                        .isInstanceOf(java.util.concurrent.TimeoutException.class);
            } finally { releaseFirst.countDown(); }
            assertThat(first.get(20,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(second.get(20,java.util.concurrent.TimeUnit.SECONDS)).isFalse();
        }
        var persisted=interactions.get(actor,t.tenantId(),item.id());
        assertThat(persisted.status()).isEqualTo(completeFirst
                ?CrmInteractionService.Status.COMPLETED:CrmInteractionService.Status.CANCELLED);
        assertThat(persisted.rowVersion()).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=?
                """,Integer.class,t.tenantId(),item.id())).isEqualTo(2);
    }

    /** CRM-R2.1B: archive-first denies new record; record-first preserves history. */
    @Test void crmR21bPostgresBothArchiveRecordCommitOrdersPreserveHistory() throws Exception {
        requirePostgresR21b();
        assertArchiveOrderR21b(true);
        assertArchiveOrderR21b(false);
    }

    private void assertArchiveOrderR21b(boolean archiveFirst) throws Exception {
        var t=tenant();var actor=verified(t.actorId());
        var customer=customers.createCompany(actor,t.tenantId(),"Ordered Archive",null);
        String key="ordered-archive-"+UUID.randomUUID();
        Instant occurred=Instant.parse("2026-11-21T10:00:00Z");
        var firstChanged=new java.util.concurrent.CountDownLatch(1);
        var releaseFirst=new java.util.concurrent.CountDownLatch(1);
        var secondStarted=new java.util.concurrent.CountDownLatch(1);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->tx.execute(status->{
                if(archiveFirst) customers.archiveCustomer(actor,t.tenantId(),customer.id(),0);
                else interactions.record(actor,t.tenantId(),customer.id(),null,
                        CrmInteractionService.Kind.CALL,t.actorId(),occurred,null,key);
                firstChanged.countDown();
                try {
                    if(!releaseFirst.await(15,java.util.concurrent.TimeUnit.SECONDS))
                        throw new IllegalStateException("First CRM commit timeout");
                } catch(InterruptedException e) {
                    Thread.currentThread().interrupt();throw new IllegalStateException(e);
                }
                return true;
            }));
            assertThat(firstChanged.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var second=pool.submit(()->{
                secondStarted.countDown();
                try {
                    if(archiveFirst) interactions.record(actor,t.tenantId(),customer.id(),null,
                            CrmInteractionService.Kind.CALL,t.actorId(),occurred,null,key);
                    else customers.archiveCustomer(actor,t.tenantId(),customer.id(),0);
                    return true;
                } catch(IllegalArgumentException expected) { return false; }
            });
            assertThat(secondStarted.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            try {
                assertThatThrownBy(()->second.get(300,java.util.concurrent.TimeUnit.MILLISECONDS))
                        .isInstanceOf(java.util.concurrent.TimeoutException.class);
            } finally { releaseFirst.countDown(); }
            assertThat(first.get(20,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(second.get(20,java.util.concurrent.TimeUnit.SECONDS))
                    .isEqualTo(!archiveFirst);
        }
        assertThat(queries.customerStatus(actor,t.tenantId(),customer.id()))
                .isEqualTo(CrmCustomerEntity.Status.ARCHIVED);
        int rows=jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction
                WHERE tenant_id=? AND customer_id=? AND request_key=?
                """,Integer.class,t.tenantId(),customer.id(),key);
        assertThat(rows).isEqualTo(archiveFirst?0:1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event e
                JOIN crm.customer_interaction i
                  ON i.tenant_id=e.tenant_id AND i.id=e.interaction_id
                WHERE i.tenant_id=? AND i.customer_id=?
                """,Integer.class,t.tenantId(),customer.id())).isEqualTo(rows);
    }

    private void requirePostgresR21b() throws Exception {
        try(var connection=java.util.Objects.requireNonNull(jdbc.getDataSource()).getConnection()){
            org.junit.jupiter.api.Assumptions.assumeTrue(
                    connection.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
    }

    @Test void t00CancellationEventHasCanonicalIdentityAndSingleRevision() {
        var t=tenant();
        var actor=verified(t.actorId());
        var customer=customers.createCompany(actor,t.tenantId(),"T00 Customer",null);
        var interaction=interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.CALL,null,
                Instant.parse("2026-11-20T12:00:00Z"),null,"t00-create-single-001");
        var changed=interactions.cancel(actor,t.tenantId(),interaction.id(),0);
        assertThat(changed.status()).isEqualTo(CrmInteractionService.Status.CANCELLED);
        var row=jdbc.queryForMap("""
                SELECT id, interaction_id, action_code, new_version, occurred_at
                FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=? AND action_code='CANCELLED'
                """,t.tenantId(),interaction.id());
        assertThat(row.get("id")).isInstanceOf(UUID.class);
        assertThat(row.get("interaction_id")).isEqualTo(interaction.id());
        assertThat(((Number)row.get("new_version")).longValue()).isEqualTo(1L);
        // H2 returns OffsetDateTime from queryForMap() for TIMESTAMP WITH
        // TIME ZONE, while PostgreSQL may return Timestamp. Use the stable
        // JDBC ResultSet conversion instead of casting a Map value.
        Instant cancelledAt=jdbc.queryForObject("""
                SELECT occurred_at FROM crm.customer_interaction_event
                WHERE tenant_id=? AND id=?
                """,(rs,n)->rs.getTimestamp(1).toInstant(),
                t.tenantId(),row.get("id"));
        assertThat(cancelledAt).isAfter(Instant.parse("2026-11-20T12:00:00Z"));
        assertThatThrownBy(()->interactions.cancel(actor,t.tenantId(),interaction.id(),0))
                .isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=? AND action_code='CANCELLED'
                """,Integer.class,t.tenantId(),interaction.id())).isEqualTo(1);
    }

    @Test void t00OuterTransactionRollbackRemovesCancellationAndSourceEvent() {
        var t=tenant();
        var actor=verified(t.actorId());
        var customer=customers.createCompany(actor,t.tenantId(),"T00 Rollback",null);
        var interaction=interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.NOTE,null,
                Instant.parse("2026-11-20T12:00:00Z"),null,"t00-create-rollback-001");
        var transaction=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        assertThatThrownBy(()->transaction.execute(status->{
            interactions.cancel(actor,t.tenantId(),interaction.id(),0);
            throw new IllegalStateException("T00_ROLLBACK_AFTER_EVENT");
        })).hasMessage("T00_ROLLBACK_AFTER_EVENT");
        assertThat(interactions.get(actor,t.tenantId(),interaction.id()).status())
                .isEqualTo(CrmInteractionService.Status.OPEN);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND interaction_id=? AND action_code='CANCELLED'
                """,Integer.class,t.tenantId(),interaction.id())).isZero();
        assertThat(interactions.cancel(actor,t.tenantId(),interaction.id(),0).status())
                .isEqualTo(CrmInteractionService.Status.CANCELLED);
    }

    @Test void t00CancellationIntentPortCannotRunOutsideCrmTransaction() {
        var event=new CrmCancellationEventRef(UUID.randomUUID(),UUID.randomUUID(),
                UUID.randomUUID(),Instant.parse("2026-11-23T09:00:00Z"),1);
        assertThatThrownBy(()->cancellationIntentPort.onCancelled(event))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
    }

    /**
     * T00-PG/C04: two cancellation callers using the same CRM row_version
     * cannot manufacture two canonical source events. The first transaction
     * holds its CRM lock until a separate caller has started.
     */
    @Test void t00PgConcurrentCancellationCreatesExactlyOneCanonicalEvent() throws Exception {
        requirePostgresR21b();
        var t=tenant();var actor=verified(t.actorId());
        var customer=customers.createCompany(actor,t.tenantId(),"T00 Concurrent",null);
        var interaction=interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.CALL,null,
                Instant.parse("2026-11-20T12:00:00Z"),null,
                "t00-concurrent-create-"+UUID.randomUUID());
        var committed=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var secondStarted=new java.util.concurrent.CountDownLatch(1);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->tx.execute(status->{
                var result=interactions.cancel(actor,t.tenantId(),interaction.id(),0);
                committed.countDown();
                try {
                    if(!release.await(15,java.util.concurrent.TimeUnit.SECONDS))
                        throw new IllegalStateException("T00_CANCEL_RELEASE_TIMEOUT");
                }catch(InterruptedException e){
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return result;
            }));
            assertThat(committed.await(15,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var second=pool.submit(()->{
                secondStarted.countDown();
                try {
                    interactions.cancel(actor,t.tenantId(),interaction.id(),0);
                    return "UNEXPECTED_COMMIT";
                }catch(IllegalStateException e){return "REJECTED";}
            });
            assertThat(secondStarted.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            try {
                assertThatThrownBy(()->second.get(300,java.util.concurrent.TimeUnit.MILLISECONDS))
                    .isInstanceOf(java.util.concurrent.TimeoutException.class);
            }finally{release.countDown();}
            assertThat(first.get(20,java.util.concurrent.TimeUnit.SECONDS).status())
                    .isEqualTo(CrmInteractionService.Status.CANCELLED);
            assertThat(second.get(20,java.util.concurrent.TimeUnit.SECONDS))
                    .isEqualTo("REJECTED");
        }finally{release.countDown();}
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.customer_interaction_event
            WHERE tenant_id=? AND interaction_id=? AND action_code='CANCELLED'
            """,Integer.class,t.tenantId(),interaction.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT new_version FROM crm.customer_interaction_event
            WHERE tenant_id=? AND interaction_id=? AND action_code='CANCELLED'
            """,Long.class,t.tenantId(),interaction.id())).isEqualTo(1);
    }

    /** T00-PG/C09: IAM account suspension must serialize with CRM cancellation. */
    @Test void t00PgActorSuspensionCommitsBeforeCancellationDeniesWithoutEvent()
            throws Exception {
        requirePostgresR21b();
        var t=tenant();var actor=verified(t.actorId());
        var customer=customers.createCompany(actor,t.tenantId(),"T00 IAM First",null);
        var interaction=interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.CALL,null,
                Instant.parse("2026-11-20T12:00:00Z"),null,
                "t00-iam-first-"+UUID.randomUUID());
        var suspended=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var cancelStarted=new java.util.concurrent.CountDownLatch(1);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->tx.execute(status->{
                jdbc.update("""
                    UPDATE public.iam_user_account SET status='SUSPENDED'
                    WHERE id=?
                    """,t.actorId());
                suspended.countDown();
                try {
                    if(!release.await(15,java.util.concurrent.TimeUnit.SECONDS))
                        throw new IllegalStateException("T00_IAM_RELEASE_TIMEOUT");
                }catch(InterruptedException e){
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return true;
            }));
            assertThat(suspended.await(15,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var second=pool.submit(()->{
                cancelStarted.countDown();
                try {
                    interactions.cancel(actor,t.tenantId(),interaction.id(),0);
                    return "UNEXPECTED_COMMIT";
                }catch(SecurityException e){return "DENIED";}
            });
            assertThat(cancelStarted.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            try{
                assertThatThrownBy(()->second.get(300,java.util.concurrent.TimeUnit.MILLISECONDS))
                        .isInstanceOf(java.util.concurrent.TimeoutException.class);
            }finally{release.countDown();}
            assertThat(first.get(20,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(second.get(20,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo("DENIED");
        }finally{release.countDown();}
        assertThat(jdbc.queryForObject("""
            SELECT status FROM crm.customer_interaction WHERE tenant_id=? AND id=?
            """,String.class,t.tenantId(),interaction.id())).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.customer_interaction_event
            WHERE tenant_id=? AND interaction_id=? AND action_code='CANCELLED'
            """,Integer.class,t.tenantId(),interaction.id())).isZero();
    }

    /** T00-PG/C09: admitted cancellation completes before later IAM suspension. */
    @Test void t00PgCancellationCommitsBeforeActorSuspensionPreservesOneEvent()
            throws Exception {
        requirePostgresR21b();
        var t=tenant();var actor=verified(t.actorId());
        var customer=customers.createCompany(actor,t.tenantId(),"T00 CRM First",null);
        var interaction=interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.NOTE,null,
                Instant.parse("2026-11-20T12:00:00Z"),null,
                "t00-crm-first-"+UUID.randomUUID());
        var admitted=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var suspendStarted=new java.util.concurrent.CountDownLatch(1);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->tx.execute(status->{
                var result=interactions.cancel(actor,t.tenantId(),interaction.id(),0);
                admitted.countDown();
                try{
                    if(!release.await(15,java.util.concurrent.TimeUnit.SECONDS))
                        throw new IllegalStateException("T00_CRM_RELEASE_TIMEOUT");
                }catch(InterruptedException e){
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return result;
            }));
            assertThat(admitted.await(15,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var second=pool.submit(()->{
                suspendStarted.countDown();
                return jdbc.update("""
                    UPDATE public.iam_user_account SET status='SUSPENDED'
                    WHERE id=?
                    """,t.actorId());
            });
            assertThat(suspendStarted.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            try {
                assertThatThrownBy(()->second.get(300,java.util.concurrent.TimeUnit.MILLISECONDS))
                    .isInstanceOf(java.util.concurrent.TimeoutException.class);
            }finally{release.countDown();}
            assertThat(first.get(20,java.util.concurrent.TimeUnit.SECONDS).status())
                    .isEqualTo(CrmInteractionService.Status.CANCELLED);
            assertThat(second.get(20,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(1);
        }finally{release.countDown();}
        assertThat(jdbc.queryForObject("""
            SELECT status FROM crm.customer_interaction WHERE tenant_id=? AND id=?
            """,String.class,t.tenantId(),interaction.id())).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.customer_interaction_event
            WHERE tenant_id=? AND interaction_id=? AND action_code='CANCELLED'
            """,Integer.class,t.tenantId(),interaction.id())).isEqualTo(1);
    }

    @Test void t00PgCanonicalEventIdentityAndPrecisionAreStoredExactly() throws Exception {
        requirePostgresR21b();
        var t=tenant();var actor=verified(t.actorId());
        var customer=customers.createCompany(actor,t.tenantId(),"T00 Event Source",null);
        var interaction=interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.NOTE,null,
                Instant.parse("2026-11-20T12:00:00Z"),null,
                "t00-precision-"+UUID.randomUUID());
        interactions.cancel(actor,t.tenantId(),interaction.id(),0);
        var event=interactions.history(actor,t.tenantId(),interaction.id(),10)
                .stream().filter(e->e.action().equals("CANCELLED")).findFirst().orElseThrow();
        assertThat(event.id()).isNotNull();
        assertThat(event.newVersion()).isEqualTo(1);
        assertThat(event.occurredAt().getNano()%1000).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT occurred_at FROM crm.customer_interaction_event
            WHERE tenant_id=? AND id=?
            """,java.sql.Timestamp.class,t.tenantId(),event.id()).toInstant())
                .isEqualTo(event.occurredAt());
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.customer_interaction_event
            WHERE tenant_id=? AND interaction_id=? AND new_version=1 AND action_code='CANCELLED'
            """,Integer.class,t.tenantId(),interaction.id())).isEqualTo(1);
    }

    /**
     * T00-PG/C05: a transaction-local probe reads the exact event generated
     * by CRM, proving ID, tenant, revision and timestamp without a second
     * event or a synthetic delivery worker.
     */
    @Test void t00PgTransactionPortReceivesPersistedCanonicalEvent() throws Exception {
        requirePostgresR21b();
        var t=tenant();var actor=verified(t.actorId());
        var customer=customers.createCompany(actor,t.tenantId(),"T00 Handoff",null);
        var interaction=interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.CALL,null,
                Instant.parse("2026-11-20T12:00:00Z"),null,
                "t00-port-probe-"+UUID.randomUUID());
        var observed=new java.util.concurrent.atomic.AtomicReference<CrmCancellationEventRef>();
        CrmCancellationReviewIntentPort probe=event->{
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager
                    .isActualTransactionActive()).isTrue();
            assertThat(observed.compareAndSet(null,event)).isTrue();
            var actual=jdbc.queryForMap("""
                SELECT tenant_id,interaction_id,action_code,new_version,occurred_at
                FROM crm.customer_interaction_event WHERE tenant_id=? AND id=?
                """,event.tenantId(),event.eventId());
            assertThat(actual.get("tenant_id")).isEqualTo(event.tenantId());
            assertThat(actual.get("interaction_id")).isEqualTo(event.interactionId());
            assertThat(actual.get("action_code")).isEqualTo("CANCELLED");
            assertThat(((Number)actual.get("new_version")).longValue())
                    .isEqualTo(event.newVersion());
            assertThat(((java.sql.Timestamp)actual.get("occurred_at")).toInstant())
                    .isEqualTo(event.occurredAt());
        };
        var service=new CrmInteractionService(jdbc,t00TenantAuthorization,probe);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        var changed=tx.execute(status->service.cancel(actor,t.tenantId(),interaction.id(),0));
        assertThat(changed.status()).isEqualTo(CrmInteractionService.Status.CANCELLED);
        assertThat(observed.get()).isNotNull();
        assertThat(observed.get().newVersion()).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.customer_interaction_event
            WHERE tenant_id=? AND interaction_id=? AND action_code='CANCELLED'
            """,Integer.class,t.tenantId(),interaction.id())).isEqualTo(1);
    }

    /** T00-PG/C10: a failed transaction-local sink rolls back source + event. */
    @Test void t00PgPortFailureRollsBackCancellationAndEvent() throws Exception {
        requirePostgresR21b();
        var t=tenant();var actor=verified(t.actorId());
        var customer=customers.createCompany(actor,t.tenantId(),"T00 Sink Failure",null);
        var interaction=interactions.record(actor,t.tenantId(),customer.id(),null,
                CrmInteractionService.Kind.CALL,null,
                Instant.parse("2026-11-20T12:00:00Z"),null,
                "t00-port-fail-"+UUID.randomUUID());
        CrmCancellationReviewIntentPort failure=event->{
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer_interaction_event
                WHERE tenant_id=? AND id=?
                """,Integer.class,event.tenantId(),event.eventId())).isEqualTo(1);
            throw new IllegalStateException("T00_INJECTED_SINK_FAILURE");
        };
        var service=new CrmInteractionService(jdbc,t00TenantAuthorization,failure);
        var tx=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        assertThatThrownBy(()->tx.execute(status->service.cancel(actor,t.tenantId(),
                interaction.id(),0))).hasMessage("T00_INJECTED_SINK_FAILURE");
        assertThat(jdbc.queryForObject("""
            SELECT status FROM crm.customer_interaction WHERE tenant_id=? AND id=?
            """,String.class,t.tenantId(),interaction.id())).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.customer_interaction_event
            WHERE tenant_id=? AND interaction_id=? AND action_code='CANCELLED'
            """,Integer.class,t.tenantId(),interaction.id())).isZero();
        assertThat(interactions.cancel(actor,t.tenantId(),interaction.id(),0).status())
                .isEqualTo(CrmInteractionService.Status.CANCELLED);
    }

    @Test void crmSfcPersonContactInteractionContractJourney() {
        var a=tenant();var b=tenant();
        var actor=verified(a.actorId());var foreign=verified(b.actorId());
        String name="Same private customer";
        UUID customer=customers.createPerson(actor,a.tenantId(),name,null).id();
        UUID same=customers.createPerson(actor,a.tenantId(),name,null).id();
        UUID foreignCustomer=customers.createPerson(foreign,b.tenantId(),name,null).id();
        assertThat(java.util.Set.of(customer,same,foreignCustomer)).hasSize(3);
        UUID contact=customers.addContact(actor,a.tenantId(),customer,"Private contact",
                "private-"+UUID.randomUUID()+"@example.kz","+77001234567").id();
        assertThat(queries.getCustomer(actor,a.tenantId(),customer).name()).isEqualTo(name);
        assertThat(queries.getContact(actor,a.tenantId(),contact).customerId()).isEqualTo(customer);
        Instant when=Instant.parse("2026-11-28T10:00:00Z");
        String request="crm-sfc-"+UUID.randomUUID();
        var entry=interactions.record(actor,a.tenantId(),customer,contact,CrmInteractionService.Kind.CALL,
                a.actorId(),when,when.plusSeconds(3600),request);
        assertThat(interactions.record(actor,a.tenantId(),customer,contact,CrmInteractionService.Kind.CALL,
                a.actorId(),when,when.plusSeconds(3600),request).id()).isEqualTo(entry.id());
        var done=interactions.complete(actor,a.tenantId(),entry.id(),0);
        assertThat(done.status()).isEqualTo(CrmInteractionService.Status.COMPLETED);
        assertThat(interactions.history(actor,a.tenantId(),entry.id(),10))
                .extracting(CrmInteractionService.Event::action).containsExactlyInAnyOrder("CREATED","COMPLETED");
        LocalDate date=LocalDate.of(2026,11,28);
        var contract=contracts.create(actor,a.tenantId(),customer,"SFC-"+UUID.randomUUID(),
                date,date.plusDays(30),date);
        var active=contracts.changeStatus(actor,a.tenantId(),contract.id(),CustomerContractEntity.Status.ACTIVE,
                contract.rowVersion(),date);
        assertThat(contracts.get(actor,a.tenantId(),contract.id(),date,30).customerId()).isEqualTo(customer);
        assertThat(active.status()).isEqualTo(CustomerContractEntity.Status.ACTIVE);
        assertThat(history.contractHistory(actor,a.tenantId(),contract.id(),10)).hasSize(2);
        assertThat(queries.customers(actor,a.tenantId(),new CustomerSearch("PERSON","ACTIVE",null,null),0,10)
                .getContent()).extracting(CustomerSummary::id).containsExactlyInAnyOrder(customer,same);
        assertThat(queries.customers(foreign,b.tenantId(),null,0,10).getContent())
                .extracting(CustomerSummary::id).containsExactly(foreignCustomer);
        assertThatThrownBy(()->queries.getContact(foreign,b.tenantId(),contact))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(interactions.history(foreign,b.tenantId(),entry.id(),10)).isEmpty();
        assertThat(history.contractHistory(foreign,b.tenantId(),contract.id(),10)).isEmpty();
        byte[] encrypted=jdbc.queryForObject("""
                SELECT name_envelope FROM crm_pii.customer_secret WHERE tenant_id=? AND customer_id=?
                """,byte[].class,a.tenantId(),customer);
        assertThat(new String(encrypted,java.nio.charset.StandardCharsets.UTF_8)).doesNotContain(name);
        assertThat(jdbc.queryForObject("""
                SELECT organization_label FROM crm.customer WHERE tenant_id=? AND id=?
                """,String.class,a.tenantId(),customer)).isNull();
    }
}
