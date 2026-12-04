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
        assertHeterogeneousTwelveWeekOracle();
    }

    /** Independent 12-week fixture covers gaps, observed zeros and distinct stability classes.
     * This verifies mathematics and admission behavior, never production source continuity. */
    private void assertHeterogeneousTwelveWeekOracle(){
        var inputs=new ArrayList<AbcXyzClassifier.Input>();
        String[] amounts={"40","40","15","4","1","0"};
        String[][] pairs={{"9","11"},{"3","5"},{"0","2"},{"4","4"},{"0","0"},{"0","0"}};
        for(int i=0;i<amounts.length;i++){
            var weekly=new ArrayList<BigDecimal>();
            for(int w=0;w<12;w++)
                weekly.add(i==3&&w==5?null:new BigDecimal(pairs[i][w%2]));
            inputs.add(new AbcXyzClassifier.Input(new UUID(0,i+1),new BigDecimal(amounts[i]),weekly));
        }
        var qualified=AbcXyzClassifier.classify(inputs,true);
        var observed=AbcXyzClassifier.classify(inputs,false);
        var oracle=jdbc.queryForList("""
            WITH amounts(id,amount) AS (VALUES
                (1,40::numeric),(2,40::numeric),(3,15::numeric),
                (4,4::numeric),(5,1::numeric),(6,0::numeric)),
            weekly AS (
                SELECT id,i,CASE
                  WHEN id=1 THEN CASE WHEN i%2=0 THEN 9 ELSE 11 END
                  WHEN id=2 THEN CASE WHEN i%2=0 THEN 3 ELSE 5 END
                  WHEN id=3 THEN CASE WHEN i%2=0 THEN 0 ELSE 2 END
                  WHEN id=4 THEN CASE WHEN i=5 THEN NULL ELSE 4 END
                  ELSE 0 END::numeric AS units
                FROM amounts CROSS JOIN generate_series(0,11) i
            ), stats AS (
                SELECT id,count(units) AS observed,count(*) FILTER(WHERE units=0) AS zeros,
                  CASE WHEN count(units)=12 AND avg(units)>0
                    THEN stddev_pop(units)/avg(units) END AS cv
                FROM weekly GROUP BY id
            ), ranked AS (
                SELECT id,amount,sum(amount) OVER() AS total,
                  sum(amount) OVER(ORDER BY amount DESC GROUPS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS preceding
                FROM amounts
            )
            SELECT id,amount,observed,zeros,round(cv,8) AS variation,
              CASE WHEN amount=0 THEN 'UNKNOWN' WHEN coalesce(preceding,0)<total*0.80 THEN 'A'
                WHEN coalesce(preceding,0)<total*0.95 THEN 'B' ELSE 'C' END AS abc,
              CASE WHEN cv IS NULL THEN 'UNKNOWN' WHEN cv<=0.10 THEN 'X'
                WHEN cv<=0.25 THEN 'Y' ELSE 'Z' END AS xyz
            FROM ranked JOIN stats USING(id) ORDER BY amount DESC,id
            """);
        assertThat(oracle).hasSameSizeAs(qualified);
        for(int i=0;i<qualified.size();i++){
            var row=qualified.get(i);
            var gated=observed.get(i);
            var expected=oracle.get(i);
            assertThat(row.sku().getLeastSignificantBits()).isEqualTo(((Number)expected.get("id")).longValue());
            assertThat(row.observedAmount()).isEqualByComparingTo((BigDecimal)expected.get("amount"));
            assertThat(row.observedAbc().name()).isEqualTo(expected.get("abc"));
            assertThat(row.observedWeeks()).isEqualTo(((Number)expected.get("observed")).intValue());
            long zeros=inputs.get((int)row.sku().getLeastSignificantBits()-1).weeklyUnits().stream()
                .filter(v->v!=null&&v.signum()==0).count();
            assertThat(zeros).isEqualTo(((Number)expected.get("zeros")).longValue());
            if(expected.get("variation")==null)assertThat(row.observedCv()).isNull();
            else assertThat(row.observedCv()).isEqualByComparingTo((BigDecimal)expected.get("variation"));
            assertThat(row.xyz().name()).isEqualTo(expected.get("xyz"));
            assertThat(gated.sku()).isEqualTo(row.sku());
            assertThat(gated.observedAbc()).isEqualTo(row.observedAbc());
            assertThat(gated.observedCv()).isEqualTo(row.observedCv());
            assertThat(gated.xyz()).isEqualTo(AbcXyzClassifier.Xyz.UNKNOWN);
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

        // Identical fulfilled units do not identify historical availability.
        // Synthetic independent counterexample, not an owner-history proof.
        var scenarios=jdbc.queryForList("""
            WITH weekly(scenario,week,on_hand,reserved,fulfilled) AS (
              SELECT scenario,week,10::numeric,
                CASE WHEN scenario='RESERVED' THEN 10 ELSE 0 END::numeric,
                0::numeric
              FROM (VALUES ('AVAILABLE'),('RESERVED')) cases(scenario)
              CROSS JOIN generate_series(1,12) weeks(week)
            )
            SELECT scenario,count(*) AS weeks,sum(fulfilled) AS fulfilled,
              count(*) FILTER(WHERE on_hand-reserved=0) AS unavailable_weeks
            FROM weekly GROUP BY scenario ORDER BY scenario
            """);
        assertThat(scenarios).hasSize(2);
        assertThat(scenarios.get(0).get("scenario")).isEqualTo("AVAILABLE");
        assertThat(scenarios.get(1).get("scenario")).isEqualTo("RESERVED");
        for(var scenario:scenarios){
            assertThat(((Number)scenario.get("weeks")).intValue()).isEqualTo(12);
            assertThat((BigDecimal)scenario.get("fulfilled")).isEqualByComparingTo(BigDecimal.ZERO);
        }
        assertThat(((Number)scenarios.get(0).get("unavailable_weeks")).intValue()).isZero();
        assertThat(((Number)scenarios.get(1).get("unavailable_weeks")).intValue()).isEqualTo(12);
        var input=new AbcXyzClassifier.Input(new UUID(0,101),BigDecimal.TEN,
            Collections.nCopies(12,BigDecimal.ONE));
        assertThat(AbcXyzClassifier.classify(List.of(input),false).getFirst().xyz())
            .isEqualTo(AbcXyzClassifier.Xyz.UNKNOWN);
    }
}
