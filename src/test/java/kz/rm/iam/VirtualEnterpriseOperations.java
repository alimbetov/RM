package kz.rm.iam;

import kz.rm.autoorder.AutoOrderService;
import kz.rm.catalog.CatalogItem;
import kz.rm.catalog.CatalogItemService;
import kz.rm.crm.CrmInteractionService;
import kz.rm.iam.VirtualEnterpriseProvisioningFixture.Enterprise;
import kz.rm.inventory.AuthenticatedInventoryCommands;
import kz.rm.sales.AuthenticatedSalesCommands;
import kz.rm.simulation.enterprise.VirtualEnterpriseOrderPlan.Order;
import kz.rm.storefront.StorefrontManagementService;
import kz.rm.storefront.StorefrontOfferService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

final class VirtualEnterpriseOperations {

    static final BigDecimal OFFER_PRICE = new BigDecimal("75.0000");
    private static final List<DomainPermission> DISPLAY_PERMISSIONS = List.of(
            DomainPermission.CATALOG_WRITE, DomainPermission.CATALOG_PRICE_MANAGE,
            DomainPermission.CATALOG_PUBLISH, DomainPermission.STOREFRONT_OFFER_MANAGE,
            DomainPermission.STOREFRONT_OFFER_PUBLISH);
    private static final List<DomainPermission> SALES_PERMISSIONS = List.of(
            DomainPermission.INVENTORY_RECEIVE, DomainPermission.SALES_ORDER_CONFIRM,
            DomainPermission.INVENTORY_RESERVE, DomainPermission.SALES_ORDER_FULFILL,
            DomainPermission.INVENTORY_FULFILL, DomainPermission.SALES_ORDER_CANCEL,
            DomainPermission.INVENTORY_RELEASE);

    record Market(Enterprise enterprise, String slug, UUID item, UUID offer, UUID warehouse) {
        String token() {
            return enterprise.employees().get(1).account().session().token();
        }

        UUID tenant() {
            return enterprise.tenant();
        }
    }

    private final NativeSessionService sessions;
    private final VirtualEnterpriseBusinessTime businessTime;
    private final VerifiedTenantRoleCommands roles;
    private final WarehouseStaffScopeService scope;
    private final CatalogItemService catalog;
    private final StorefrontManagementService storefronts;
    private final StorefrontOfferService offers;
    private final AuthenticatedInventoryCommands inventory;
    private final AutoOrderService checkout;
    private final AuthenticatedSalesCommands sales;
    private final CrmInteractionService interactions;

    VirtualEnterpriseOperations(NativeSessionService sessions, VirtualEnterpriseBusinessTime businessTime,
            VerifiedTenantRoleCommands roles,
            WarehouseStaffScopeService scope, CatalogItemService catalog, StorefrontManagementService storefronts,
            StorefrontOfferService offers, AuthenticatedInventoryCommands inventory, AutoOrderService checkout,
            AuthenticatedSalesCommands sales, CrmInteractionService interactions) {
        this.sessions = sessions;
        this.businessTime = businessTime;
        this.roles = roles;
        this.scope = scope;
        this.catalog = catalog;
        this.storefronts = storefronts;
        this.offers = offers;
        this.inventory = inventory;
        this.checkout = checkout;
        this.sales = sales;
        this.interactions = interactions;
    }

    Market open(Enterprise enterprise, int openingStock, Instant openingTime) {
        boolean sellsProducts = enterprise.profile().hasMerchandise();
        UUID tenant = enterprise.tenant();
        var operator = enterprise.employees().get(1).account();
        UUID warehouse = sellsProducts ? enterprise.warehouses().getFirst() : null;
        sessions.withActorAndAccounts(enterprise.owner().session().token(), Set.of(operator.id()), actor -> {
            var role = roles.createRole(actor, tenant, "VE_COMMERCE", "Simulation commerce operator");
            DISPLAY_PERMISSIONS.forEach(permission -> roles.grant(actor, tenant, role.id(), permission));
            if (sellsProducts) {
                SALES_PERMISSIONS.forEach(permission -> roles.grant(actor, tenant, role.id(), permission));
                scope.assign(actor, tenant, warehouse, operator.id());
            }
            roles.assign(actor, tenant, operator.id(), role.id());
            return null;
        });
        Market market = sessions.withActor(operator.session().token(), actor -> {
            String title = enterprise.profile().name() + " offer";
            var kind = sellsProducts ? CatalogItem.Kind.PRODUCT : CatalogItem.Kind.SERVICE;
            var draft = catalog.createDraft(actor, tenant, "VE-SKU", kind, "ru", title, null);
            var priced = catalog.addPriceRevision(actor, tenant, draft.id(),
                    OFFER_PRICE, "KZT", openingTime, draft.rowVersion());
            var item = catalog.publish(actor, tenant, priced.id(), priced.rowVersion());
            var storeDraft = storefronts.createDraft(actor, tenant, "ve-" + tenant);
            var store = storefronts.publish(actor, tenant, storeDraft.id(), storeDraft.rowVersion());
            var offerDraft = sellsProducts
                    ? offers.createDraft(actor, tenant, item.id(), title, OFFER_PRICE, "KZT")
                    : offers.createDisplayDraft(actor, tenant, item.id(), title, OFFER_PRICE, "KZT");
            var offer = offers.publish(actor, tenant, offerDraft.id(), offerDraft.rowVersion());
            return new Market(enterprise, store.slug(), item.id(), offer.id(), warehouse);
        });
        if (sellsProducts) {
            businessTime.at(openingTime, () -> sessions.withActor(market.token(),
                    actor -> inventory.receive(actor, tenant, warehouse,
                            market.item(), "ve-opening-stock", BigDecimal.valueOf(openingStock))));
        }
        return market;
    }

    void execute(Market market, Order order, Instant scheduledAt) {
        if (market.warehouse() == null) {
            var enterprise = market.enterprise();
            var operator = enterprise.employees().getFirst().account();
            UUID customer = enterprise.customers().get((order.ordinal() - 1) % enterprise.customers().size());
            sessions.withActor(operator.session().token(), actor -> interactions.record(actor, market.tenant(),
                    customer, null, CrmInteractionService.Kind.CALL, operator.id(), scheduledAt, null,
                    "ve-service-" + order.ordinal()));
            return;
        }

        String email = "ve-buyer-" + market.tenant() + "-" + (order.ordinal() % 7) + "@example.test";
        UUID id = businessTime.at(scheduledAt, () -> checkout.checkout(market.slug(), email,
                "ve-order-" + order.ordinal(), List.of(new AutoOrderService.Line(market.offer(), quantity(order))))
                .order().orderId());
        businessTime.at(scheduledAt.plusSeconds(1), () -> sessions.withActor(market.token(),
                actor -> sales.confirm(actor, market.tenant(), id, market.warehouse())));
        businessTime.at(scheduledAt.plusSeconds(2), () -> sessions.withActor(market.token(),
                actor -> cancelled(order)
                        ? sales.cancel(actor, market.tenant(), id) : sales.fulfill(actor, market.tenant(), id)));
    }

    static int quantity(Order order) {
        return 1 + (order.ordinal() - 1) % 3;
    }

    static boolean cancelled(Order order) {
        return order.ordinal() % 5 == 0;
    }
}
