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
                try(var q=c.prepareStatement("EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) SELECT id FROM rm_perf_group WHERE tenant_id=? AND region_zone_id=? ORDER BY id DESC LIMIT 25")){
                    try(var sample=st.executeQuery("SELECT tenant_id,region_zone_id FROM rm_perf_group LIMIT 1")){
                        assertThat(sample.next()).isTrue();q.setObject(1,sample.getObject(1,UUID.class));q.setString(2,sample.getString(2));
                    }
                    var plan=new StringBuilder();
                    try(var rs=q.executeQuery()){while(rs.next())plan.append(rs.getString(1)).append('\n');}
                    assertThat(plan.toString()).contains("Subplans Removed: 15");
                    System.out.println("PERF-HASH16 composite prepared plan:\n"+plan);
                }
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
