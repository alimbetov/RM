package kz.rm.iam;

import kz.rm.crm.AuthenticatedCrmQueries;
import kz.rm.crm.dto.CustomerSearch;
import kz.rm.iam.VirtualEnterpriseOperations.Market;
import kz.rm.intelligence.CalendarPolicyService;
import kz.rm.intelligence.GenerationRebuildService;
import kz.rm.intelligence.L1ProjectionService;
import kz.rm.intelligence.MetricRegistry;
import kz.rm.iam.VirtualEnterpriseProvisioningFixture.Enterprise;
import kz.rm.organization.AuthenticatedOrganizationLocations;
import kz.rm.organization.OrganizationLocationEntity.Type;
import kz.rm.organization.dto.LocationSearch;
import kz.rm.simulation.engine.SimulationEngine;
import kz.rm.simulation.enterprise.VirtualEnterpriseCatalog;
import kz.rm.simulation.enterprise.VirtualEnterpriseOrderPlan;
import kz.rm.simulation.enterprise.VirtualEnterpriseOrderPlan.Order;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "rm.mvp.service-mode.enabled=true",
        "rm.currency.commerce-admission.enabled=true",
        "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
        "RM_IAM_NATIVE_SESSION_KEY_BASE64=AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI="
})
@Import({VirtualEnterpriseProvisioningFixture.class, VirtualEnterpriseOperations.class})
class VirtualEnterpriseProvisioningTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class BusinessTimeConfig {
        @Bean
        @Primary
        VirtualEnterpriseBusinessTime virtualEnterpriseBusinessTime() {
            return new VirtualEnterpriseBusinessTime();
        }
    }

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Almaty");

    @Autowired VirtualEnterpriseProvisioningFixture fixture;
    @Autowired VirtualEnterpriseOperations operations;
    @Autowired NativeSessionService sessions;
    @Autowired MyAccessService access;
    @Autowired AuthenticatedOrganizationLocations locations;
    @Autowired AuthenticatedCrmQueries crm;
    @Autowired JdbcTemplate jdbc;
    @Autowired CalendarPolicyService calendar;
    @Autowired GenerationRebuildService rebuild;
    @Autowired L1ProjectionService l1;

    @Test
    void provisionsAndRunsTheSmokeScheduleForAllVirtualEnterprises() {
        boolean fullCrm = Boolean.getBoolean("rm.ve.full-crm");
        String kato = jdbc.queryForObject("""
                SELECT code FROM public.ref_kato_territory
                WHERE is_deleted = FALSE AND level_no <= 3 ORDER BY code LIMIT 1
                """, String.class);
        List<Enterprise> enterprises = new ArrayList<>();
        for (var profile : VirtualEnterpriseCatalog.profiles()) {
            int customerCount = fullCrm ? profile.customers() : 2;
            var enterprise = fixture.provision(profile, kato, customerCount);
            verifyMemberships(enterprise);
            verifyLocations(enterprise);
            verifyCustomers(enterprise, customerCount);
            enterprises.add(enterprise);
        }

        assertThat(enterprises).extracting(Enterprise::tenant).hasSize(16).doesNotHaveDuplicates();
        assertThat(enterprises.stream().mapToInt(e -> e.employees().size()).sum()).isEqualTo(240);
        assertThat(enterprises.stream().mapToInt(e -> e.warehouses().size()).sum()).isEqualTo(40);
        assertThat(enterprises.stream().mapToInt(e -> e.outlets().size()).sum()).isEqualTo(32);
        assertThat(enterprises.stream().mapToInt(e -> e.customers().size()).sum())
                .isEqualTo(fullCrm ? 8_000 : 32);

        for (int i = 0; i < enterprises.size(); i++) {
            verifyIsolation(enterprises.get(i), enterprises.get((i + 1) % enterprises.size()));
        }
        runSchedule(enterprises);
    }

    private void runSchedule(List<Enterprise> enterprises) {
        var plan = new VirtualEnterpriseOrderPlan(VirtualEnterpriseOrderPlan.Mode.SMOKE,
                LocalDate.of(2025, 1, 1), VirtualEnterpriseOrderPlan.DEFAULT_SEED);
        List<Order> scheduledOrders = plan.orders();
        Map<String, List<Order>> byEnterprise = scheduledOrders.stream()
                .collect(Collectors.groupingBy(Order::enterpriseId));
        Instant start = plan.start().atStartOfDay(BUSINESS_ZONE).toInstant();
        Instant openingTime = start.minusSeconds(1);
        Map<String, Market> markets = new HashMap<>();
        for (Enterprise enterprise : enterprises) {
            String profile = enterprise.profile().id();
            int openingStock = byEnterprise.get(profile).stream()
                    .mapToInt(VirtualEnterpriseOperations::quantity).sum();
            markets.put(profile, operations.open(enterprise, openingStock, openingTime));
        }

        var engine = new SimulationEngine(start, BUSINESS_ZONE, plan.seed());
        Map<Order, Instant> placementTimes = new HashMap<>();
        Map<LocalDate, Integer> slots = new HashMap<>();
        for (Order order : scheduledOrders) {
            int slot = slots.merge(order.date(), 1, Integer::sum) - 1;
            Instant placed = order.date().atStartOfDay(BUSINESS_ZONE).plusSeconds(3L * slot).toInstant();
            if (!placed.plusSeconds(2).isBefore(order.date().plusDays(1).atStartOfDay(BUSINESS_ZONE).toInstant())) {
                throw new IllegalStateException("Business day exhausted: " + order.date());
            }
            placementTimes.put(order, placed);
            engine.schedule(placed, order.enterpriseId() + "/order/" + order.ordinal(), () -> {
                try {
                    operations.execute(markets.get(order.enterpriseId()), order, engine.clock().instant());
                } catch (RuntimeException ex) {
                    throw new IllegalStateException("Simulation operation failed for " + order, ex);
                }
            });
        }
        engine.runUntil(plan.start().plusDays(plan.mode().days()).atStartOfDay(BUSINESS_ZONE).toInstant(),
                plan.mode().orders());
        assertThat(engine.trace()).hasSize(800)
                .allMatch(event -> event.outcome() == SimulationEngine.Outcome.SUCCESS);

        markets.forEach((profile, market) -> {
            List<Order> scheduled = byEnterprise.get(profile);
            verifyOperations(market, scheduled);
            verifyBusinessTime(market, scheduled, placementTimes, openingTime);
        });
        if ("PostgreSQL".equals(jdbc.execute((ConnectionCallback<String>) connection ->
                connection.getMetaData().getDatabaseProductName()))) {
            verifyHistoricalProjection(markets.get("VE-01"), byEnterprise.get("VE-01"),
                    plan.start(), plan.start().plusDays(plan.mode().days()));
        }
    }

    private void verifyHistoricalProjection(Market market, List<Order> orders, LocalDate from, LocalDate until) {
        UUID tenant = market.tenant();
        long version = sessions.withActor(market.enterprise().owner().session().token(),
                actor -> calendar.append(actor, tenant, BUSINESS_ZONE.getId(), 0)).version();
        UUID generation = UUID.randomUUID();
        var request = new GenerationRebuildService.Request(tenant, generation, version, from.minusDays(1), until);
        GenerationRebuildService.Progress progress = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            progress = rebuild.step(request, 500, 32);
            if (progress.state() == GenerationRebuildService.State.READY) break;
            assertThat(progress.state()).as("projection rebuild: %s", progress.reason())
                    .isIn(GenerationRebuildService.State.REPLAY_PENDING, GenerationRebuildService.State.ROLLUP_PENDING);
        }
        assertThat(progress).isNotNull();
        assertThat(progress.state()).isEqualTo(GenerationRebuildService.State.READY);

        for (LocalDate day : from.datesUntil(until).toList()) {
            var expected = orders.stream().filter(order -> order.date().equals(day)).toList();
            BigDecimal placed = l1.buckets(tenant, generation, day).stream()
                    .filter(bucket -> bucket.metric() == MetricRegistry.Code.PLACED_ORDERS)
                    .map(L1ProjectionService.Bucket::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(placed).as("L1 placed orders on %s", day).isEqualByComparingTo(BigDecimal.valueOf(expected.size()));
            BigDecimal booked = VirtualEnterpriseOperations.OFFER_PRICE.multiply(BigDecimal.valueOf(expected.stream()
                    .mapToInt(VirtualEnterpriseOperations::quantity).sum()));
            assertThat(jdbc.queryForObject("""
                    SELECT COALESCE(SUM(amount), 0) FROM crm.int_l2_contribution
                    WHERE tenant_id = ? AND generation_id = ? AND stream_code = 'BOOKED' AND local_day = ?
                    """, BigDecimal.class, tenant, generation, day)).as("L2 booked amount on %s", day)
                    .isEqualByComparingTo(booked);
            assertThat(jdbc.queryForObject("""
                    SELECT COALESCE(SUM(amount), 0) FROM crm.int_l3_cell
                    WHERE tenant_id = ? AND generation_id = ? AND stream_code = 'BOOKED'
                      AND period_code = 'D' AND from_day = ?
                    """, BigDecimal.class, tenant, generation, day)).as("L3 booked amount on %s", day)
                    .isEqualByComparingTo(booked);
        }
    }

    private record TimedEvent(String key, String kind, Instant occurredAt) {}

    private void verifyBusinessTime(Market market, List<Order> plan, Map<Order, Instant> placementTimes,
                                    Instant openingTime) {
        UUID tenant = market.tenant();
        if (market.warehouse() == null) {
            var recorded = jdbc.query("""
                    SELECT request_key, kind, occurred_at FROM crm.customer_interaction WHERE tenant_id = ?
                    """, (rs, row) -> new TimedEvent(rs.getString(1), rs.getString(2),
                    rs.getObject(3, OffsetDateTime.class).toInstant()), tenant);
            assertThat(recorded).containsExactlyInAnyOrderElementsOf(plan.stream()
                    .map(order -> new TimedEvent("ve-service-" + order.ordinal(), "CALL", placementTimes.get(order))).toList());
            return;
        }

        List<TimedEvent> expectedSales = new ArrayList<>();
        List<TimedEvent> expectedReservations = new ArrayList<>();
        List<TimedEvent> expectedStock = new ArrayList<>();
        expectedStock.add(new TimedEvent("ve-opening-stock", "RECEIPT", openingTime));
        for (Order order : plan) {
            String key = "ve-order-" + order.ordinal();
            Instant placed = placementTimes.get(order);
            expectedSales.add(new TimedEvent(key, "PLACED", placed));
            expectedSales.add(new TimedEvent(key, "CONFIRMED", placed.plusSeconds(1)));
            String terminal = VirtualEnterpriseOperations.cancelled(order) ? "CANCELLED" : "COMPLETED";
            expectedSales.add(new TimedEvent(key, terminal, placed.plusSeconds(2)));
            expectedReservations.add(new TimedEvent(key, "RESERVED", placed.plusSeconds(1)));
            expectedReservations.add(new TimedEvent(key,
                    "COMPLETED".equals(terminal) ? "FULFILLED" : "RELEASED", placed.plusSeconds(2)));
            if ("COMPLETED".equals(terminal)) {
                expectedStock.add(new TimedEvent(key, "ORDER_FULFILLMENT", placed.plusSeconds(2)));
            }
        }
        var sales = jdbc.query("""
                SELECT r.idempotency_key, e.event_type, e.occurred_at
                FROM crm.sales_order_status_event e
                JOIN crm.sales_checkout_receipt r ON r.tenant_id = e.tenant_id AND r.order_id = e.order_id
                JOIN crm.sales_order o ON o.tenant_id = e.tenant_id AND o.id = e.order_id
                JOIN crm.int_canonical_fact f ON f.tenant_id = e.tenant_id AND f.source_id = e.id
                    AND f.owner_module = 'SALES' AND f.source_kind = CONCAT('ORDER_', e.event_type)
                    AND f.occurred_at = e.occurred_at
                WHERE e.tenant_id = ? AND (e.event_type <> 'PLACED' OR o.created_at = e.occurred_at)
                """, (rs, row) -> new TimedEvent(rs.getString(1), rs.getString(2),
                rs.getObject(3, OffsetDateTime.class).toInstant()), tenant);
        assertThat(sales).containsExactlyInAnyOrderElementsOf(expectedSales);
        var reservations = jdbc.query("""
                SELECT r.idempotency_key, e.event_type, e.occurred_at
                FROM crm.inv_reservation_event e
                JOIN crm.inv_stock_reservation i ON i.tenant_id = e.tenant_id AND i.id = e.reservation_id
                JOIN crm.sales_checkout_receipt r ON r.tenant_id = i.tenant_id AND r.order_id = i.order_id
                WHERE e.tenant_id = ? AND (
                    (e.event_type = 'RESERVED' AND i.created_at = e.occurred_at)
                    OR (e.event_type IN ('FULFILLED', 'RELEASED') AND i.updated_at = e.occurred_at)
                )
                """, (rs, row) -> new TimedEvent(rs.getString(1), rs.getString(2),
                rs.getObject(3, OffsetDateTime.class).toInstant()), tenant);
        assertThat(reservations).containsExactlyInAnyOrderElementsOf(expectedReservations);
        var stock = jdbc.query("""
                SELECT COALESCE(r.idempotency_key, m.request_key), m.reason_code, m.occurred_at
                FROM crm.inv_stock_movement m
                LEFT JOIN crm.sales_checkout_receipt r ON r.tenant_id = m.tenant_id
                    AND m.source_type = 'SALES_ORDER' AND r.order_id = m.source_id
                JOIN crm.int_canonical_fact f ON f.tenant_id = m.tenant_id AND f.source_id = m.id
                    AND f.owner_module = 'INVENTORY' AND f.source_kind = 'STOCK_MOVEMENT'
                    AND f.occurred_at = m.occurred_at AND f.recorded_at = m.recorded_at
                WHERE m.tenant_id = ? AND m.recorded_at > m.occurred_at
                """, (rs, row) -> new TimedEvent(rs.getString(1), rs.getString(2),
                rs.getObject(3, OffsetDateTime.class).toInstant()), tenant);
        assertThat(stock).containsExactlyInAnyOrderElementsOf(expectedStock);
    }

    private void verifyOperations(Market market, List<Order> planned) {
        UUID tenant = market.tenant();
        if (!market.enterprise().profile().hasMerchandise()) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_order WHERE tenant_id = ?",
                    Integer.class, tenant)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id = ?",
                    Integer.class, tenant)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.customer_interaction WHERE tenant_id = ?",
                    Integer.class, tenant)).isEqualTo(planned.size());
            return;
        }

        List<Order> cancelled = planned.stream().filter(VirtualEnterpriseOperations::cancelled).toList();
        List<Order> completed = planned.stream().filter(order -> !VirtualEnterpriseOperations.cancelled(order)).toList();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_order WHERE tenant_id = ?",
                Integer.class, tenant)).isEqualTo(planned.size());
        verifySales(tenant, "CANCELLED", cancelled);
        verifySales(tenant, "COMPLETED", completed);
        assertThat(jdbc.queryForObject("""
                SELECT on_hand FROM crm.inv_stock_balance WHERE tenant_id = ? AND location_id = ? AND item_id = ?
                """, BigDecimal.class, tenant, market.warehouse(), market.item()))
                .isEqualByComparingTo(BigDecimal.valueOf(cancelled.stream()
                        .mapToInt(VirtualEnterpriseOperations::quantity).sum()));
        assertThat(jdbc.queryForObject("""
                SELECT reserved FROM crm.inv_stock_balance WHERE tenant_id = ? AND location_id = ? AND item_id = ?
                """, BigDecimal.class, tenant, market.warehouse(), market.item())).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_stock_movement WHERE tenant_id = ? AND item_id = ?
                """, Integer.class, tenant, market.item())).isEqualTo(1 + completed.size());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.inv_stock_reservation WHERE tenant_id = ? AND state = 'ACTIVE'
                """, Integer.class, tenant)).isZero();
    }

    private void verifySales(UUID tenant, String status, List<Order> expected) {
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.sales_order WHERE tenant_id = ? AND status = ? AND currency = 'KZT'
                """, Integer.class, tenant, status)).isEqualTo(expected.size());
        assertThat(jdbc.queryForObject("""
                SELECT COALESCE(SUM(total_amount), 0) FROM crm.sales_order WHERE tenant_id = ? AND status = ?
                """, BigDecimal.class, tenant, status)).isEqualByComparingTo(
                VirtualEnterpriseOperations.OFFER_PRICE.multiply(BigDecimal.valueOf(expected.stream()
                        .mapToInt(VirtualEnterpriseOperations::quantity).sum())));
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.int_canonical_fact
                WHERE tenant_id = ? AND owner_module = 'SALES' AND source_kind = ?
                """, Integer.class, tenant, "ORDER_" + status)).isEqualTo(expected.size());
    }

    private void verifyMemberships(Enterprise enterprise) {
        assertThat(sessions.withActor(enterprise.owner().session().token(), access::myTenants))
                .singleElement().satisfies(tenant -> {
                    assertThat(tenant.tenantId()).isEqualTo(enterprise.tenant());
                    assertThat(tenant.membershipRole()).isEqualTo("OWNER");
                    assertThat(tenant.rbacEnforced()).isTrue();
                });
        assertThat(enterprise.employees()).hasSize(enterprise.profile().employees());
        for (var staff : enterprise.employees()) {
            var memberships = sessions.withActor(staff.account().session().token(), access::myTenants);
            assertThat(memberships).singleElement().satisfies(tenant -> {
                assertThat(tenant.tenantId()).isEqualTo(enterprise.tenant());
                assertThat(tenant.membershipRole()).isEqualTo("MEMBER");
            });
            List<String> roles = sessions.withActor(staff.account().session().token(),
                    actor -> access.myFunctionalRoles(actor, enterprise.tenant()));
            assertThat(roles).containsExactly(staff.role());
        }
    }

    private void verifyLocations(Enterprise enterprise) {
        String token = enterprise.employees().get(1).account().session().token();
        assertThat(locationIds(token, enterprise.tenant(), Type.WAREHOUSE))
                .hasSize(enterprise.profile().warehouses())
                .containsExactlyInAnyOrderElementsOf(enterprise.warehouses());
        assertThat(locationIds(token, enterprise.tenant(), Type.POINT_OF_SALE))
                .hasSize(enterprise.profile().outlets())
                .containsExactlyInAnyOrderElementsOf(enterprise.outlets());
    }

    private List<UUID> locationIds(String token, UUID tenant, Type type) {
        return sessions.withActor(token, actor -> locations.search(actor, tenant,
                new LocationSearch(type, null, null), 0, 20).stream().map(location -> location.id()).toList());
    }

    private void verifyCustomers(Enterprise enterprise, int expected) {
        String token = enterprise.employees().getFirst().account().session().token();
        assertThat(customerCount(token, enterprise.tenant(), "PERSON")).isEqualTo((expected + 1L) / 2);
        assertThat(customerCount(token, enterprise.tenant(), "COMPANY")).isEqualTo(expected / 2L);
        var company = sessions.withActor(token, actor -> crm.getCustomer(
                actor, enterprise.tenant(), enterprise.customers().get(1)));
        assertThat(company.name()).isEqualTo(enterprise.profile().id() + " Customer 2");
    }

    private long customerCount(String token, UUID tenant, String type) {
        return sessions.withActor(token, actor -> crm.customers(actor, tenant,
                new CustomerSearch(type, "ACTIVE", null, null), 0, 1).getTotalElements());
    }

    private void verifyIsolation(Enterprise source, Enterprise target) {
        String crmToken = source.employees().getFirst().account().session().token();
        String locationToken = source.employees().get(1).account().session().token();
        assertThatThrownBy(() -> sessions.withActor(crmToken,
                actor -> crm.getCustomer(actor, target.tenant(), target.customers().get(1))))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> sessions.withActor(locationToken,
                actor -> locations.get(actor, target.tenant(), target.outlets().getFirst())))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> sessions.withActor(locationToken,
                actor -> crm.getCustomer(actor, source.tenant(), source.customers().get(1))))
                .isInstanceOf(SecurityException.class);
    }
}
