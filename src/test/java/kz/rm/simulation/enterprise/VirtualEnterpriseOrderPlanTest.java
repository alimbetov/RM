package kz.rm.simulation.enterprise;

import kz.rm.simulation.engine.SimulationReplay;
import kz.rm.simulation.enterprise.VirtualEnterpriseCatalog.Profile;
import kz.rm.simulation.enterprise.VirtualEnterpriseOrderPlan.Mode;
import kz.rm.simulation.enterprise.VirtualEnterpriseOrderPlan.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static kz.rm.simulation.enterprise.VirtualEnterpriseOrderPlan.DEFAULT_SEED;
import static org.assertj.core.api.Assertions.assertThat;

class VirtualEnterpriseOrderPlanTest {

    private static final LocalDate START = LocalDate.of(2025, 1, 1);

    @Test
    void coversAllProfilesAndScenariosWithTheAgreedFixtureTotals() {
        var profiles = VirtualEnterpriseCatalog.profiles();
        assertThat(profiles).extracting(Profile::id).containsExactlyElementsOf(
                IntStream.rangeClosed(1, 16).mapToObj(id -> String.format(Locale.ROOT, "VE-%02d", id)).toList());
        assertThat(VirtualEnterpriseCatalog.scenarios()).hasSize(80).doesNotHaveDuplicates();
        assertThat(profiles.stream().mapToInt(Profile::warehouses).sum()).isEqualTo(40);
        assertThat(profiles.stream().mapToInt(Profile::outlets).sum()).isEqualTo(32);
        assertThat(profiles.stream().mapToInt(Profile::employees).sum()).isEqualTo(240);
        assertThat(profiles.stream().mapToInt(Profile::customers).sum()).isEqualTo(8_000);
        assertThat(profiles.stream().mapToInt(Profile::catalogEntries).sum()).isEqualTo(4_800);
        assertThat(profiles).filteredOn(profile -> !profile.hasMerchandise())
                .extracting(Profile::id).containsExactly("VE-09");
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void producesRepeatableAndUnevenSchedulesWithinEachMode(Mode mode) {
        var plan = new VirtualEnterpriseOrderPlan(mode, START, DEFAULT_SEED);
        List<Order> orders = plan.orders();
        assertThat(orders).hasSize(mode.orders()).isEqualTo(plan.orders())
                .isNotEqualTo(new VirtualEnterpriseOrderPlan(mode, START, DEFAULT_SEED + 1).orders());
        assertThat(orders).extracting(Order::date).isSorted();
        assertThat(orders).allMatch(order -> !order.date().isBefore(START)
                && order.date().isBefore(START.plusDays(mode.days())));

        Map<String, List<Integer>> ordinals = orders.stream().collect(Collectors.groupingBy(
                Order::enterpriseId, Collectors.mapping(Order::ordinal, Collectors.toList())));
        assertThat(ordinals.keySet()).containsExactlyInAnyOrderElementsOf(
                VirtualEnterpriseCatalog.profiles().stream().map(Profile::id).toList());
        ordinals.values().forEach(values -> assertThat(values.stream().sorted().toList())
                .containsExactlyElementsOf(IntStream.rangeClosed(1, values.size()).boxed().toList()));
        assertThat(ordinals.get("VE-01").size()).isGreaterThan(ordinals.get("VE-04").size());
    }

    @Test
    void schedulesAllSmokeOrdersThroughTheExistingEngineAndReplaysTheTrace() {
        var plan = new VirtualEnterpriseOrderPlan(Mode.SMOKE, START, DEFAULT_SEED);
        var zone = ZoneId.of("Asia/Almaty");
        var config = new SimulationReplay.Configuration(
                START.atStartOfDay(zone).toInstant(), zone, plan.seed(),
                START.plusDays(plan.mode().days()).atStartOfDay(zone).toInstant(), plan.mode().orders());
        List<Order> executed = new ArrayList<>();
        var first = SimulationReplay.execute(config, engine -> plan.schedule(engine, order -> {
            assertThat(engine.clock().instant()).isEqualTo(order.date().atStartOfDay(zone).toInstant());
            executed.add(order);
        }));
        assertThat(executed).containsExactlyElementsOf(plan.orders());
        assertThat(first).hasSize(plan.mode().orders());
        SimulationReplay.verify(first, SimulationReplay.execute(config, engine -> plan.schedule(engine, order -> {})));
    }

    @Test
    void annualScheduleReflectsGrowthSeasonalityAndRecovery() {
        List<Order> orders = new VirtualEnterpriseOrderPlan(Mode.FULL_YEAR, START, DEFAULT_SEED).orders();
        assertThat(quarterOrders(orders, "VE-15", 4)).isGreaterThan(2 * quarterOrders(orders, "VE-15", 1));
        assertThat(quarterOrders(orders, "VE-03", 4)).isGreaterThan(quarterOrders(orders, "VE-03", 1));
        assertThat(quarterOrders(orders, "VE-16", 2)).isLessThan(quarterOrders(orders, "VE-16", 1));
        assertThat(quarterOrders(orders, "VE-16", 4)).isGreaterThan(quarterOrders(orders, "VE-16", 2));
    }

    private long quarterOrders(List<Order> orders, String enterprise, int quarter) {
        return orders.stream().filter(order -> order.enterpriseId().equals(enterprise))
                .filter(order -> (order.date().getMonthValue() - 1) / 3 + 1 == quarter).count();
    }
}
