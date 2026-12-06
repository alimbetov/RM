package kz.rm.tasks;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.lang.reflect.Proxy;
import java.sql.PreparedStatement;
import java.time.OffsetDateTime;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static kz.rm.tasks.TaskCalendarQueryService.*;

/** Test-only explicit server PREPARE with the production QueryPlan's bound values.
 * Each cell gets a fresh prepared statement and transaction-local settings.
 * No ALTER SYSTEM, pooled session mutation or planner GUC in production.
 */
final class RadarHash64PlannerProbe {
    record Settings(boolean jit,String mode) {
        Settings {
            if(!Set.of("auto","force_custom_plan","force_generic_plan").contains(mode))
                throw new IllegalArgumentException("Unexpected plan mode");
        }
        String label(){return (jit?"jit-on":"jit-off")+"-"+mode;}
    }
    record Observation(List<Long> nanos,String plan,long custom,long generic,String environment){}
    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager tx;
    RadarHash64PlannerProbe(JdbcTemplate jdbc,PlatformTransactionManager tx){this.jdbc=jdbc;this.tx=tx;}

    // The generator uses only setObject, setString and setInt. Fail for every
    // other binder operation, unbound parameter or unexpected input type.
    private static List<String> boundLiterals(QueryPlan query){
        Map<Integer,String> args=new TreeMap<>();
        var ps=(PreparedStatement)Proxy.newProxyInstance(
            RadarHash64PlannerProbe.class.getClassLoader(),new Class<?>[]{PreparedStatement.class},
            (proxy,method,values)->{
                if(!Set.of("setObject","setString","setInt").contains(method.getName()))
                    throw new IllegalStateException("Unsupported binder operation: "+method.getName());
                int i=(Integer)values[0];Object value=values[1];
                String literal;
                if(value instanceof UUID u)literal="'"+u+"'::uuid";
                else if(value instanceof OffsetDateTime t)literal="'"+t+"'::timestamptz";
                else if(value instanceof Integer n)literal=n.toString();
                else if(value instanceof String s && s.matches("[A-Z_0-9]+"))literal="'"+s+"'";
                else throw new IllegalStateException("Unsupported fixture bind type");
                if(args.put(i,literal)!=null)throw new IllegalStateException("Duplicate parameter "+i);
                return null;
            });
        try{query.binder().bind(ps,0);}catch(java.sql.SQLException e){throw new IllegalStateException(e);}
        long count=query.sql().chars().filter(c->c=='?').count();
        assertThat(args.keySet()).containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1,Math.toIntExact(count)).boxed().toList());
        return List.copyOf(args.values());
    }
    private static String numbered(String sql){
        StringBuilder out=new StringBuilder();int index=0;
        for(char c:sql.toCharArray()){if(c=='?')out.append('$').append(++index);else out.append(c);}
        return out.toString();
    }
    <T> Observation run(String sql,QueryPlan query,Settings settings,RowMapper<T> mapper,List<T> expected,int samples){
        String args=String.join(",",boundLiterals(query));
        assertThat(sql.chars().filter(c->c=='?').count()).isEqualTo(query.sql().chars().filter(c->c=='?').count());
        return Objects.requireNonNull(new TransactionTemplate(tx).execute(status->{
            status.setRollbackOnly();
            jdbc.execute("SET LOCAL jit="+(settings.jit()?"on":"off"));
            jdbc.execute("SET LOCAL plan_cache_mode='"+settings.mode()+"'");
            assertThat(jdbc.queryForObject("SHOW jit",String.class)).isEqualTo(settings.jit()?"on":"off");
            assertThat(jdbc.queryForObject("SHOW plan_cache_mode",String.class)).isEqualTo(settings.mode());
            String env=jdbc.queryForList("""
                SELECT name,setting,unit FROM pg_settings
                WHERE name IN ('jit','jit_provider','jit_above_cost','jit_inline_above_cost','jit_optimize_above_cost',
                'plan_cache_mode','shared_buffers','work_mem','random_page_cost','effective_cache_size','enable_partition_pruning')
                ORDER BY name
                """).toString();
            jdbc.execute("PREPARE radar_poc2a AS "+numbered(sql));
            try{
                String execute="EXECUTE radar_poc2a("+args+")";
                List<Long> times=new ArrayList<>();
                for(int i=-5;i<samples;i++){
                    long start=System.nanoTime();var actual=jdbc.query(execute,mapper);
                    long elapsed=System.nanoTime()-start;
                    assertThat(actual).as(settings.label()+" iteration "+i).containsExactlyElementsOf(expected);
                    if(i>=0)times.add(elapsed);
                }
                var counts=jdbc.queryForMap("SELECT custom_plans,generic_plans FROM pg_prepared_statements WHERE name='radar_poc2a'");
                long custom=((Number)counts.get("custom_plans")).longValue(),generic=((Number)counts.get("generic_plans")).longValue();
                assertThat(custom+generic).isEqualTo(samples+5L);
                if(settings.mode().equals("force_custom_plan"))assertThat(generic).isZero();
                if(settings.mode().equals("force_generic_plan"))assertThat(custom).isZero();
                String plan=jdbc.queryForObject("EXPLAIN (ANALYZE, BUFFERS, WAL, SETTINGS, FORMAT JSON) "+execute,String.class);
                return new Observation(List.copyOf(times),plan,custom,generic,env);
            }finally{jdbc.execute("DEALLOCATE radar_poc2a");}
        }));
    }
}
