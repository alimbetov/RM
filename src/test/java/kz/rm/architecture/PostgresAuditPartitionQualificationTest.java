package kz.rm.architecture;

import kz.rm.iam.OrganizationEntity;
import kz.rm.iam.OrganizationRepository;
import kz.rm.iam.UserAccountEntity;
import kz.rm.iam.UserAccountRepository;
import kz.rm.iam.WorkspaceEntity;
import kz.rm.iam.WorkspaceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
class PostgresAuditPartitionQualificationTest {
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountRepository users;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;

    private void onlyPostgres() throws Exception {
        try(var connection=dataSource.getConnection()) {
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                    .toLowerCase().contains("postgresql"));
        }
    }


    @Test void perfR54CompareMovementIndexShapesOnIdenticalData() throws Exception {
        onlyPostgres();
        try(var c=dataSource.getConnection()){
            c.setAutoCommit(false);
            try(var st=c.createStatement()){
                st.execute("""
                    CREATE TEMP TABLE rm_perf_movement_idx (
                      tenant_id uuid NOT NULL,location_id uuid NOT NULL,id bigint NOT NULL,
                      recorded_at timestamptz NOT NULL,reason_code varchar(32) NOT NULL,
                      PRIMARY KEY(tenant_id,id))
                    """);
                st.execute("""
                    INSERT INTO rm_perf_movement_idx
                    SELECT md5('tenant-'||(g%20))::uuid,md5('location-'||((g/20)%10))::uuid,g,
                           TIMESTAMPTZ '2026-01-01 00:00:00+00'+(g/5)*INTERVAL '1 second',
                           CASE WHEN (g/200)%10=0 THEN 'RECEIPT' ELSE 'CORRECTION' END
                    FROM generate_series(1,100000) g
                    """);
                st.execute("ANALYZE rm_perf_movement_idx");
                String base="SELECT id FROM rm_perf_movement_idx WHERE tenant_id=md5('tenant-0')::uuid AND location_id=md5('location-0')::uuid";
                String order=" ORDER BY recorded_at DESC,id DESC LIMIT 100";
                var expected=indexIds(st,base+order);
                var receipts=indexIds(st,base+" AND reason_code='RECEIPT'"+order);
                assertThat(expected).hasSize(100);assertThat(receipts).isNotEmpty();
                String[] shapes={
                    "(tenant_id,location_id,recorded_at DESC)",
                    "(tenant_id,location_id,recorded_at DESC,id DESC)",
                    "(tenant_id,location_id,recorded_at DESC,id DESC) WHERE reason_code='RECEIPT'"
                };
                for(int i=0;i<shapes.length;i++){
                    st.execute("CREATE INDEX rm_perf_movement_candidate ON rm_perf_movement_idx"+shapes[i]);
                    for(boolean filtered:new boolean[]{false,true}){
                        String sql=base+(filtered?" AND reason_code='RECEIPT'":"")+order;
                        var times=new java.util.ArrayList<Long>();
                        for(int n=0;n<35;n++){
                            long begin=System.nanoTime();
                            assertThat(indexIds(st,sql)).isEqualTo(filtered?receipts:expected);
                            if(n>=5)times.add(System.nanoTime()-begin);
                        }
                        times.sort(Long::compareTo);
                        System.out.printf(java.util.Locale.ROOT,
                            "PERF-R54-INDEX shape=%d filtered=%s p50Ms=%.3f p95Ms=%.3f%n",i,filtered,times.get(14)/1e6,times.get(28)/1e6);
                        System.out.println(explain(st,"EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) "+sql));
                    }
                    st.execute("DROP INDEX rm_perf_movement_candidate");
                }
            }finally{c.rollback();}
        }
    }
    private static java.util.List<Long> indexIds(java.sql.Statement st,String sql)throws java.sql.SQLException{
        var ids=new java.util.ArrayList<Long>();
        try(var rs=st.executeQuery(sql)){while(rs.next())ids.add(rs.getLong(1));}
        return ids;
    }

    @Test void rangeAndHashPartitionsRouteEventsToCorrectYearAndTenant() throws Exception {
        onlyPostgres();
        var actor=users.saveAndFlush(new UserAccountEntity(
                UUID.randomUUID(),"partition-actor-"+UUID.randomUUID(),"Partition Actor"));
        var org=organizations.saveAndFlush(new OrganizationEntity(
                UUID.randomUUID(),"Audit LLP","Audit","KZ"));
        UUID tenant=workspaces.saveAndFlush(
                WorkspaceEntity.organization(UUID.randomUUID(),org.getId())).getId();
        UUID event2026=UUID.randomUUID(),event2027=UUID.randomUUID(),older=UUID.randomUUID();
        insert(tenant,event2026,actor.getId(),"2026-11-21T08:00:00Z");
        insert(tenant,event2027,actor.getId(),"2027-04-12T08:00:00Z");
        insert(tenant,older,actor.getId(),"2024-03-01T08:00:00Z");
        String p26=partition(tenant,event2026);
        String p27=partition(tenant,event2027);
        String pOld=partition(tenant,older);
        assertThat(p26).startsWith("audit_event_2026_h");
        assertThat(p27).startsWith("audit_event_2027_h");
        assertThat(pOld).startsWith("audit_event_other_h");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.audit_event WHERE tenant_id=? AND
                occurred_at>=? AND occurred_at<?
            """,Integer.class,tenant,Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")),
                Timestamp.from(Instant.parse("2027-01-01T00:00:00Z")))).isEqualTo(1);
        Integer partitions=jdbc.queryForObject("""
            SELECT count(*) FROM pg_partition_tree('crm.audit_event'::regclass) WHERE isleaf
            """,Integer.class);
        assertThat(partitions).isEqualTo(16);
    }

    @Test void compositeKeyAndTenantForeignKeyStillApply() throws Exception {
        onlyPostgres();
        var actor=users.saveAndFlush(new UserAccountEntity(
                UUID.randomUUID(),"partition-fk-"+UUID.randomUUID(),"Partition Actor"));
        var org=organizations.saveAndFlush(new OrganizationEntity(
                UUID.randomUUID(),"Audit FK LLP","Audit FK","KZ"));
        UUID tenant=workspaces.saveAndFlush(
                WorkspaceEntity.organization(UUID.randomUUID(),org.getId())).getId();
        UUID id=UUID.randomUUID();
        insert(tenant,id,actor.getId(),"2026-02-01T00:00:00Z");
        assertThatThrownBy(()->insert(tenant,id,actor.getId(),"2026-02-01T00:00:00Z"))
                .isInstanceOf(Exception.class);
        assertThatThrownBy(()->insert(UUID.randomUUID(),UUID.randomUUID(),
                actor.getId(),"2026-02-01T00:00:00Z")).isInstanceOf(Exception.class);
    }

    @Test void hash16CompositeGroupingPrunesAndPreservesTenantIsolation() throws Exception {
        onlyPostgres();
        // Isolated physical prototype; transaction rollback removes all DDL.
        try(var c=dataSource.getConnection()){
            c.setAutoCommit(false);
            try(var st=c.createStatement()){
                st.execute("CREATE TEMP TABLE rm_perf_group (tenant_id uuid NOT NULL, region_zone_id varchar(2) NOT NULL, id bigint NOT NULL, PRIMARY KEY(tenant_id,region_zone_id,id)) PARTITION BY HASH(tenant_id,region_zone_id)");
                for(int i=0;i<16;i++)st.execute("CREATE TEMP TABLE rm_perf_group_p"+i+
                    " PARTITION OF rm_perf_group FOR VALUES WITH (MODULUS 16, REMAINDER "+i+")");
                st.execute("CREATE INDEX ON rm_perf_group(tenant_id,region_zone_id,id DESC)");
                st.execute("""
                    INSERT INTO rm_perf_group
                    SELECT md5('tenant-'||(g%64)::text)::uuid,
                           lpad(((g/64)%20)::text,2,'0'),g
                    FROM generate_series(1,100000) g
                    """);
                st.execute("ANALYZE rm_perf_group");
                st.execute("SET LOCAL plan_cache_mode=force_generic_plan");
                st.execute("SET LOCAL enable_partition_pruning=on");
                st.execute("PREPARE rm_perf_group_query(uuid,varchar) AS SELECT id FROM rm_perf_group WHERE tenant_id=$1 AND region_zone_id=$2 ORDER BY id DESC LIMIT 25");
                try{
                    String plan=explain(st,"EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) EXECUTE rm_perf_group_query(md5('tenant-0')::uuid,'00')");
                    assertThat(plan).contains("Subplans Removed: 15");
                    System.out.println("PERF-HASH16 composite prepared plan:\n"+plan);
                }finally{st.execute("DEALLOCATE rm_perf_group_query");}
                try(var rs=st.executeQuery("SELECT count(*),count(DISTINCT tableoid) FROM rm_perf_group")){
                    assertThat(rs.next()).isTrue();assertThat(rs.getLong(1)).isEqualTo(100000);assertThat(rs.getInt(2)).isEqualTo(16);
                }
                try(var rs=st.executeQuery("SELECT count(*) FROM rm_perf_group WHERE tenant_id=md5('tenant-0')::uuid")){
                    assertThat(rs.next()).isTrue();assertThat(rs.getLong(1)).isEqualTo(1562);
                }
                var save=c.setSavepoint();
                assertThatThrownBy(()->st.execute("INSERT INTO rm_perf_group SELECT * FROM rm_perf_group LIMIT 1"))
                    .isInstanceOf(java.sql.SQLException.class);
                c.rollback(save);
            }finally{c.rollback();}
        }
    }

    private static String explain(java.sql.Statement st,String sql)throws java.sql.SQLException{
        var plan=new StringBuilder();
        try(var rs=st.executeQuery(sql)){while(rs.next())plan.append(rs.getString(1)).append('\n');}
        return plan.toString();
    }

    @Test void hashLayoutsCompareSameSkewedDatasetAndIndexedQueryResults() throws Exception {
        onlyPostgres();
        try(var c=dataSource.getConnection()){
            c.setAutoCommit(false);
            try(var st=c.createStatement()){
                st.execute("CREATE TEMP TABLE rm_perf_source (tenant_id uuid NOT NULL, region_zone_id varchar(2) NOT NULL, id bigint NOT NULL, payload text NOT NULL)");
                st.execute("""
                    INSERT INTO rm_perf_source
                    SELECT md5('tenant-'||(CASE WHEN g<=50000 THEN 0 ELSE 1+g%63 END)::text)::uuid,
                           lpad((g%20)::text,2,'0'),g,repeat('x',64)
                    FROM generate_series(1,100000) g
                    """);
                java.util.Map<String,java.util.List<Long>> expected=new java.util.HashMap<>();
                for(int modulus:new int[]{0,4,8,16,32}){
                    String table="rm_perf_b"+modulus;
                    st.execute("CREATE TEMP TABLE "+table+" (LIKE rm_perf_source INCLUDING ALL, PRIMARY KEY(tenant_id,region_zone_id,id))"+
                            (modulus==0?"":" PARTITION BY HASH(tenant_id,region_zone_id)"));
                    for(int i=0;i<modulus;i++)st.execute("CREATE TEMP TABLE "+table+"_p"+i+" PARTITION OF "+table+
                            " FOR VALUES WITH (MODULUS "+modulus+", REMAINDER "+i+")");
                    st.execute("CREATE INDEX ON "+table+"(tenant_id,id DESC)");
                    st.execute("INSERT INTO "+table+" SELECT * FROM rm_perf_source");
                    st.execute("ANALYZE "+table);
                    try(var rs=st.executeQuery("SELECT count(*) FROM "+table)){
                        assertThat(rs.next()).isTrue();assertThat(rs.getLong(1)).isEqualTo(100000);
                    }
                    for(int tenant:new int[]{0,1,31})for(boolean regional:new boolean[]{false,true}){
                        String key=tenant+":"+regional;
                        String sql="SELECT id FROM "+table+" WHERE tenant_id=md5('tenant-"+tenant+"')::uuid"+
                            (regional?" AND region_zone_id='00'":"")+" ORDER BY id DESC LIMIT 25";
                        var times=new java.util.ArrayList<Long>();
                        for(int iteration=0;iteration<35;iteration++){
                            long start=System.nanoTime();
                            var ids=new java.util.ArrayList<Long>();
                            try(var rs=st.executeQuery(sql)){while(rs.next())ids.add(rs.getLong(1));}
                            if(modulus==0)expected.putIfAbsent(key,java.util.List.copyOf(ids));
                            assertThat(ids).containsExactlyElementsOf(expected.get(key));
                            if(iteration>=5)times.add(System.nanoTime()-start);
                        }
                        times.sort(Long::compare);
                        System.out.printf(java.util.Locale.ROOT,"PERF-HASH-BENCH modulus=%d tenant=%d regional=%s rows=%d p50Ms=%.3f p95Ms=%.3f%n",
                            modulus,tenant,regional,expected.get(key).size(),times.get(14)/1e6,times.get(28)/1e6);
                        System.out.println("PERF-HASH-PLAN modulus="+modulus+" tenant="+tenant+" regional="+regional+"\\n"+
                            explain(st,"EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) "+sql));
                    }
                    st.execute("DROP TABLE "+table);
                }
            }finally{c.rollback();}
        }
    }

    @Test void partitionReadinessReportsActualTenantConstraintsAndIndexes() throws Exception {
        onlyPostgres();
        var rows=jdbc.queryForList("""
            SELECT n.nspname AS schema_name,c.relname AS table_name,
                   con.conname,con.contype,pg_get_constraintdef(con.oid) AS definition
            FROM pg_constraint con JOIN pg_class c ON c.oid=con.conrelid
            JOIN pg_namespace n ON n.oid=c.relnamespace
            WHERE n.nspname IN ('crm','crm_pii')
              AND con.contype IN ('p','u','f','x')
              AND EXISTS (SELECT 1 FROM pg_attribute a WHERE a.attrelid=c.oid
                    AND a.attname='tenant_id' AND NOT a.attisdropped)
            ORDER BY n.nspname,c.relname,con.conname
            """);
        assertThat(rows).isNotEmpty();
        rows.forEach(r->System.out.println("PERF-PARTITION-CONSTRAINT "+r));
        var indexes=jdbc.queryForList("""
            SELECT schemaname,tablename,indexname,indexdef FROM pg_indexes
            WHERE schemaname IN ('crm','crm_pii')
            ORDER BY schemaname,tablename,indexname
            """);
        assertThat(indexes).isNotEmpty();
        indexes.forEach(r->System.out.println("PERF-PARTITION-INDEX "+r));
    }

    private void insert(UUID tenant,UUID event,UUID actor,String occurred) {
        jdbc.update("""
            INSERT INTO crm.audit_event(tenant_id,id,actor_user_id,entity_id,action_code,occurred_at)
            VALUES (?,?,?,?,?,?)
            """,tenant,event,actor,UUID.randomUUID(),"ORDER_PLACED",
                Timestamp.from(Instant.parse(occurred)));
    }
    private String partition(UUID tenant,UUID id) {
        return jdbc.queryForObject("""
            SELECT tableoid::regclass::text FROM crm.audit_event WHERE tenant_id=? AND id=?
            """,String.class,tenant,id).replace("crm.","");
    }
}
