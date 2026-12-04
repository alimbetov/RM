package kz.rm.intelligence;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

/** Independent PostgreSQL numeric/window oracle; synthetic inputs, not owner-source proof. */
@EnabledIfEnvironmentVariable(named="RM_TEST_DB_URL",matches="jdbc:postgresql:.*")
@SpringBootTest(properties={"rm.mvp.service-mode.enabled=true","rm.currency.commerce-admission.enabled=true"})
class AbcXyzPostgresOracleTest {
    @Autowired JdbcTemplate jdbc;
    @Test void exactRankingAndPopulationCvMatchIndependentSql(){
        var units=new ArrayList<BigDecimal>();
        for(int i=0;i<12;i++)units.add(BigDecimal.valueOf(i%2==0?3:5));
        var inputs=List.of(new AbcXyzClassifier.Input(new UUID(0,1),new BigDecimal("40"),units),
            new AbcXyzClassifier.Input(new UUID(0,2),new BigDecimal("40"),units),
            new AbcXyzClassifier.Input(new UUID(0,3),new BigDecimal("15"),units),
            new AbcXyzClassifier.Input(new UUID(0,4),new BigDecimal("5"),units));
        var actual=AbcXyzClassifier.classify(inputs,true);
        var oracle=jdbc.queryForList("""
            WITH amounts(id,amount) AS (VALUES (1,40::numeric),(2,40::numeric),(3,15::numeric),(4,5::numeric)),
            ranked AS (SELECT id,amount,sum(amount) OVER() AS total,
              sum(amount) OVER(ORDER BY amount DESC GROUPS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS preceding
              FROM amounts),
            cv AS (SELECT stddev_pop(v)/avg(v) AS value FROM
              (SELECT CASE WHEN i%2=0 THEN 3::numeric ELSE 5::numeric END AS v FROM generate_series(1,12) i) series)
            SELECT id,CASE WHEN coalesce(preceding,0)<total*0.80 THEN 'A'
              WHEN coalesce(preceding,0)<total*0.95 THEN 'B' ELSE 'C' END AS abc,
              round(cv.value,8) AS variation FROM ranked CROSS JOIN cv ORDER BY amount DESC,id
            """);
        assertThat(oracle).hasSameSizeAs(actual);
        for(int i=0;i<actual.size();i++){
            assertThat(actual.get(i).sku().getLeastSignificantBits()).isEqualTo(((Number)oracle.get(i).get("id")).longValue());
            assertThat(actual.get(i).observedAbc().name()).isEqualTo(oracle.get(i).get("abc"));
            assertThat(actual.get(i).observedCv()).isEqualByComparingTo((BigDecimal)oracle.get(i).get("variation"));
            assertThat(actual.get(i).xyz()).isEqualTo(AbcXyzClassifier.Xyz.Y);
        }
    }
    @Test void absentObservationIsNotNumericZero(){
        var counts=jdbc.queryForMap("""
            SELECT count(*) AS slots,count(v) AS observed,count(*) FILTER(WHERE v=0) AS zero_count
            FROM (VALUES (0::numeric),(NULL::numeric),(2::numeric)) weekly(v)
            """);
        assertThat(((Number)counts.get("slots")).intValue()).isEqualTo(3);
        assertThat(((Number)counts.get("observed")).intValue()).isEqualTo(2);
        assertThat(((Number)counts.get("zero_count")).intValue()).isEqualTo(1);
    }
}
