package kz.rm.iam;

import kz.rm.crm.AuthenticatedCrmQueries;
import kz.rm.crm.dto.CustomerSearch;
import kz.rm.iam.VirtualEnterpriseOperations.Market;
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
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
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

    @Autowired VirtualEnterpriseProvisioningFixture fixture;
    @Autowired VirtualEnterpriseOperations operations;
    @Autowired NativeSessionService sessions;
    @Autowired MyAccessService access;
    @Autowired AuthenticatedOrganizationLocations locations;
    @Autowired AuthenticatedCrmQueries crm;
    @Autowired JdbcTemplate jdbc;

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
        Map<String, List<Order>> byEnterprise = plan.orders().stream()
                .collect(Collectors.groupingBy(Order::enterpriseId));
        Map<String, Market> markets = new HashMap<>();
        for (Enterprise enterprise : enterprises) {
            String profile = enterprise.profile().id();
            int openingStock = byEnterprise.get(profile).stream()
                    .mapToInt(VirtualEnterpriseOperations::quantity).sum();
            markets.put(profile, operations.open(enterprise, openingStock));
        }

        var zone = ZoneId.of("Asia/Almaty");
        var engine = new SimulationEngine(plan.start().atStartOfDay(zone).toInstant(), zone, plan.seed());
        plan.schedule(engine, order -> {
            try {
                operations.execute(markets.get(order.enterpriseId()), order, engine.clock().instant());
            } catch (RuntimeException ex) {
                throw new IllegalStateException("Simulation operation failed for " + order, ex);
            }
        });
        engine.runUntil(plan.start().plusDays(plan.mode().days()).atStartOfDay(zone).toInstant(),
                plan.mode().orders());
        assertThat(engine.trace()).hasSize(800)
                .allMatch(event -> event.outcome() == SimulationEngine.Outcome.SUCCESS);

        markets.forEach((profile, market) -> verifyOperations(market, byEnterprise.get(profile)));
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
