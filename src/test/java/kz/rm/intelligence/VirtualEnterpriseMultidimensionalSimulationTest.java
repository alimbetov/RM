package kz.rm.intelligence;

import kz.rm.iam.*;
import kz.rm.catalog.CatalogGroupService;

import kz.rm.autoorder.AutoOrderService;
import kz.rm.catalog.CatalogItem;
import kz.rm.catalog.CatalogItemService;
import kz.rm.inventory.AuthenticatedInventoryCommands;
import kz.rm.organization.AuthenticatedOrganizationLocations;
import kz.rm.organization.OrganizationLocationEntity;
import kz.rm.organization.TenantCurrencyPolicyService;
import kz.rm.sales.AuthenticatedSalesCommands;
import kz.rm.security.kms.TenantKeyService;
import kz.rm.storefront.StorefrontManagementService;
import kz.rm.storefront.StorefrontOfferService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.Set;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Objects;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/**
 * RM-VE-R1.0D.2: service-created multidimensional fixture; independent
 * input-side order/line model. No SQL writers, activation or historical
 * completeness claim. The actual L3 extractor is exercised in a stable
 * read-only snapshot, including the open-day candidate (not public routing).
 */
@SpringBootTest(properties={
    "rm.mvp.service-mode.enabled=true",
    "rm.currency.commerce-admission.enabled=true",
    "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
})
@EnabledIfEnvironmentVariable(named="RM_TEST_DB_URL",matches="jdbc:postgresql:.*")
class VirtualEnterpriseMultidimensionalSimulationTest {
    @Autowired UserAccountRepository users;
    @Autowired EmailIdentityService emails;
    @Autowired EmailIdentityCrypto emailCrypto;
    @Autowired SelfServiceTenantOnboardingService onboarding;
    @Autowired TenantMemberEnrollmentService enrollment;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired TenantCurrencyPolicyService currencies;
    @Autowired AuthenticatedOrganizationLocations locations;
    @Autowired WarehouseStaffScopeService warehouseScope;
    @Autowired TenantKeyService tenantKeys;
    @Autowired CatalogItemService catalog;
    @Autowired StorefrontManagementService stores;
    @Autowired StorefrontOfferService offers;
    @Autowired AuthenticatedInventoryCommands stock;
    @Autowired AutoOrderService checkout;
    @Autowired AuthenticatedSalesCommands sales;
    @Autowired JdbcTemplate jdbc;

    private UUID account(String prefix) {
        return users.saveAndFlush(new UserAccountEntity(
                UUID.randomUUID(),prefix+"-"+UUID.randomUUID(),prefix)).getId();
    }

    private static JourneySignedActorFixture signedActors;
    @org.junit.jupiter.api.BeforeAll static void startIssuer() throws Exception { signedActors=new JourneySignedActorFixture(); }
    @org.junit.jupiter.api.AfterAll static void stopIssuer(){ if(signedActors!=null)signedActors.close(); }
    private VerifiedActor actor(UUID user){ return signedActors.resolve(jdbc,users,user); }

    @Autowired CatalogGroupService groups;
    @Autowired CalendarPolicyService calendar;
    @Autowired L1ProjectionService l1;
    @Autowired L2ProjectionService l2;
    @Autowired L3RollupService l3;
    @Autowired L3DerivedSeriesService reader;
    @Autowired AuthorizedAnalyticalReadService authorized;
    @Autowired MultidimensionalCoverageService coverage;
    @Autowired GenerationRebuildService rebuild;
    @Autowired PlatformTransactionManager transactions;

    private ZoneId zone;
    private record Product(UUID sku,UUID offer,UUID group,int price) {}
    private record Business(UUID tenant,VerifiedActor owner,VerifiedActor staff,String slug,
                            UUID w1,UUID w2,UUID root,UUID g1,UUID g2,long calendar,
                            Product a,Product b,Product c) {}
    private record Line(Product product,int quantity) {}
    private record Order(UUID id,UUID warehouse,boolean fulfilled,List<Line> lines) {}
    private static String key(){return "ve-d2-"+UUID.randomUUID();}
    private UUID warehouse(VerifiedActor owner,VerifiedActor staff,UUID tenant,String kato,String name){
        var w=locations.create(staff,tenant,OrganizationLocationEntity.Type.WAREHOUSE,name,kato,"VE address");
        warehouseScope.assign(owner,tenant,w.id(),staff.userId());
        return w.id();
    }
    private Product product(VerifiedActor staff,UUID tenant,String name,int price,UUID group){
        var draft=catalog.createDraft(staff,tenant,"VE-D2-"+UUID.randomUUID(),
                CatalogItem.Kind.PRODUCT,"ru","VE "+name,null);
        var priced=catalog.addPriceRevision(staff,tenant,draft.id(),BigDecimal.valueOf(price),"KZT",
                Instant.now().minusSeconds(100),draft.rowVersion());
        var item=catalog.publish(staff,tenant,priced.id(),priced.rowVersion());
        groups.assign(staff,tenant,item.id(),group,0);
        var offerDraft=offers.createDraft(staff,tenant,item.id(),"VE "+name,BigDecimal.valueOf(price),"KZT");
        var offer=offers.publish(staff,tenant,offerDraft.id(),offerDraft.rowVersion());
        return new Product(item.id(),offer.id(),group,price);
    }

    private Business enterprise(String name) {
        UUID ownerId=account("ve-owner"), staffId=account("ve-staff");
        VerifiedActor owner=actor(ownerId), staff=actor(staffId);
        VerifiedBuyerEmailFixture.registerAndVerify(emails,emailCrypto,jdbc,owner,key()+"@example.kz");
        UUID tenant=UUID.randomUUID();
        assertThat(onboarding.createFirstTenant(owner,tenant,
                "VE "+name+" LLP","VE "+name,"KZ").tenantId()).isEqualTo(tenant);
        assertThat(onboarding.selectTenant(owner,tenant).tenantId()).isEqualTo(tenant);
        assertThat(enrollment.invite(owner,tenant,staffId).status()).isEqualTo("INVITED");
        assertThat(enrollment.accept(staff,tenant).status()).isEqualTo("ACTIVE");
        var role=roles.createRole(owner,tenant,"VE_SELLER","VE seller warehouse");
        for(var permission:List.of(
                DomainPermission.ORGANIZATION_LOCATION_WRITE,
                DomainPermission.CATALOG_WRITE,DomainPermission.CATALOG_PRICE_MANAGE,
                DomainPermission.CATALOG_PUBLISH,
                DomainPermission.STOREFRONT_OFFER_MANAGE,DomainPermission.STOREFRONT_OFFER_PUBLISH,
                DomainPermission.INVENTORY_RECEIVE,DomainPermission.INVENTORY_STOCK_READ,
                DomainPermission.SALES_ORDER_CONFIRM,DomainPermission.INVENTORY_RESERVE,
                DomainPermission.SALES_ORDER_FULFILL,DomainPermission.INVENTORY_FULFILL,
                DomainPermission.SALES_ORDER_READ,DomainPermission.SALES_ORDER_CANCEL,
                DomainPermission.INVENTORY_RELEASE))
            roles.grant(owner,tenant,role.id(),permission);
        roles.assign(owner,tenant,staffId,role.id());
        roles.enable(owner,tenant);
        currencies.initialize(owner,tenant);
        tenantKeys.provision(tenant);
        String kato=jdbc.queryForObject("""
                SELECT code FROM public.ref_kato_territory
                WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1
                """,String.class);
        UUID w1=warehouse(owner,staff,tenant,kato,"VE D2 warehouse 1");
        UUID w2=warehouse(owner,staff,tenant,kato,"VE D2 warehouse 2");
        var storeDraft=stores.createDraft(staff,tenant,"ve-d2-"+UUID.randomUUID());
        var store=stores.publish(staff,tenant,storeDraft.id(),storeDraft.rowVersion());
        var root=groups.appendNode(staff,tenant,CatalogItem.Kind.PRODUCT,"01","Root",null,0);
        var g1=groups.appendNode(staff,tenant,CatalogItem.Kind.PRODUCT,"01.01","Group 1",root.id(),0);
        var g2=groups.appendNode(staff,tenant,CatalogItem.Kind.PRODUCT,"01.02","Group 2",root.id(),0);
        var a=product(staff,tenant,"A",100,g1.id());
        var b=product(staff,tenant,"B",150,g1.id());
        var c=product(staff,tenant,"C",200,g2.id());
        for(var item:List.of(a,b,c))for(UUID warehouse:List.of(w1,w2))
            stock.receive(staff,tenant,warehouse,item.sku(),key(),BigDecimal.TEN);
        long version=calendar.append(owner,tenant,zone.getId(),0).version();
        return new Business(tenant,owner,staff,store.slug(),w1,w2,root.id(),g1.id(),g2.id(),version,a,b,c);
    }

    private Order order(Business b,UUID warehouse,boolean fulfilled,Line... inputs){
        List<Line> lines=List.of(inputs);
        var commands=lines.stream().map(x->new AutoOrderService.Line(x.product().offer(),x.quantity())).toList();
        String email=key()+"@example.kz",request=key();
        UUID id=checkout.checkout(b.slug(),email,request,commands).order().orderId();
        assertThat(checkout.checkout(b.slug(),email,request,commands).order().orderId()).isEqualTo(id);
        CheckoutCanonicalEvidence.assertPlaced(jdbc,b.tenant(),id);
        assertThat(sales.confirm(b.staff(),b.tenant(),id,warehouse).status()).isEqualTo("CONFIRMED");
        if(fulfilled)assertThat(sales.fulfill(b.staff(),b.tenant(),id).status()).isEqualTo("COMPLETED");
        else assertThat(sales.cancel(b.staff(),b.tenant(),id).status()).isEqualTo("CANCELLED");
        return new Order(id,warehouse,fulfilled,lines);
    }

    @Test void multiSkuDistinctGroupsWarehouseHistoryAndLateRefreshPg(){
        // Pick a named timezone with ample time before/after midnight, without
        // altering system time or source timestamps.
        Instant start=Instant.now();
        zone=ZoneId.of("Etc/UTC");
        int hour=start.atZone(zone).getHour();
        if(hour<2||hour>=22)zone=ZoneId.of("Asia/Almaty");
        LocalDate day=start.atZone(zone).toLocalDate();
        Business a=enterprise("D2 A"), b=enterprise("D2 B");
        List<Order> orders=new ArrayList<>();
        orders.add(order(a,a.w1(),true,new Line(a.a(),2),new Line(a.b(),3)));
        orders.add(order(a,a.w2(),true,new Line(a.a(),1),new Line(a.c(),4)));
        orders.add(order(a,a.w1(),false,new Line(a.b(),2)));
        var other=List.of(order(b,b.w1(),true,new Line(b.c(),2)));
        assertThat(Instant.now().atZone(zone).toLocalDate()).isEqualTo(day);
        UUID gen=UUID.randomUUID(),foreignGen=UUID.randomUUID();
        var req=new GenerationRebuildService.Request(a.tenant(),gen,a.calendar(),day,day.plusDays(1));
        var foreignReq=new GenerationRebuildService.Request(b.tenant(),foreignGen,b.calendar(),day,day.plusDays(1));
        var first=ready(req,2);
        var foreignProof=ready(foreignReq,500);
        verify(a,gen,day,first,orders);
        verify(b,foreignGen,day,foreignProof,other);

        // Distinct union across SKU cells, group cells and warehouses.
        assertValue(a,gen,day,first,L3DerivedSeriesService.Metric.BOOKED_ORDERS,null,null,List.of(),null,3);
        assertValue(a,gen,day,first,L3DerivedSeriesService.Metric.BOOKED_ORDERS,a.g1(),null,List.of(),null,3);
        assertValue(a,gen,day,first,L3DerivedSeriesService.Metric.FULFILLED_PRODUCT_ORDERS,a.root(),null,List.of(a.w1(),a.w2()),null,2);
        assertThat(jdbc.queryForObject("""
            SELECT sum(distinct_orders) FROM crm.int_l3_cell
            WHERE tenant_id=? AND generation_id=? AND period_code='D' AND from_day=? AND stream_code='BOOKED'
            """,Long.class,a.tenant(),gen,day)).isEqualTo(5L);

        // Reclassifying A never rewrites already-booked/fulfilled dimensions.
        groups.assign(a.staff(),a.tenant(),a.a().sku(),a.g2(),1);
        Product moved=new Product(a.a().sku(),a.a().offer(),a.g2(),a.a().price());
        orders.add(order(a,a.w2(),true,new Line(moved,1),new Line(a.b(),1)));
        assertThat(Instant.now().atZone(zone).toLocalDate()).isEqualTo(day);
        assertThat(coverage.status(a.tenant(),gen,first.id())).isEqualTo(MultidimensionalCoverageService.Status.STALE);
        assertThat(coverage.status(b.tenant(),foreignGen,foreignProof.id())).isEqualTo(MultidimensionalCoverageService.Status.CURRENT);
        var updated=ready(req,3);
        assertThat(updated.id()).isNotEqualTo(first.id());
        verify(a,gen,day,updated,orders);
        verify(b,foreignGen,day,foreignProof,other);
        assertValue(a,gen,day,updated,L3DerivedSeriesService.Metric.BOOKED_ORDERS,a.g2(),null,List.of(),null,2);
        assertValue(a,gen,day,updated,L3DerivedSeriesService.Metric.BOOKED_ORDERS,null,a.a().sku(),List.of(),null,3);
        assertThat(authorized.read(a.staff(),a.tenant(),new AuthorizedAnalyticalReadService.Query(
            AuthorizedAnalyticalReadService.Metric.BOOKED_ORDERS,a.calendar(),PeriodResolver.Code.D,day,null,a.root(),null,List.of(),null))
            .value()).isEqualByComparingTo("4");
        assertThatThrownBy(()->authorized.read(b.staff(),a.tenant(),new AuthorizedAnalyticalReadService.Query(
            AuthorizedAnalyticalReadService.Metric.BOOKED_ORDERS,a.calendar(),PeriodResolver.Code.D,day,null,null,null,List.of(),null)))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->authorized.read(a.staff(),a.tenant(),new AuthorizedAnalyticalReadService.Query(
            AuthorizedAnalyticalReadService.Metric.BOOKED_ORDERS,a.calendar(),PeriodResolver.Code.D,day,null,b.g1(),null,List.of(),null)))
            .hasMessage("ANALYTICAL_GROUP_NOT_FOUND");
        // Repeat materialization with unchanged sources; no receipts or rows grow.
        assertThat(l1.advance(a.tenant(),gen,500)).isEmpty();
        assertThat(l2.advance(a.tenant(),gen,500)).isEmpty();
        assertThat(l3.refreshIfStale(a.tenant(),gen,PeriodResolver.Code.D,day)).isEmpty();
        var replay=ready(req,500);
        assertThat(replay.id()).isEqualTo(updated.id());
        verify(a,gen,day,replay,orders);
        assertThat(l1.lifecycle(a.tenant(),gen).state()).isEqualTo("BUILDING");
    }

    private MultidimensionalCoverageService.Proof ready(GenerationRebuildService.Request req,int batch){
        for(int i=0;i<100;i++){
            var progress=rebuild.step(req,batch,8);
            if(progress.state()==GenerationRebuildService.State.READY){
                var p=coverage.proveOrReuse(req.tenant(),req.generation());
                assertThat(p.id()).isEqualTo(progress.proof());
                assertThat(p.parity()).isTrue();
                assertThat(coverage.status(req.tenant(),req.generation(),p.id())).isEqualTo(MultidimensionalCoverageService.Status.CURRENT);
                return p;
            }
            assertThat(progress.state()).isIn(GenerationRebuildService.State.REPLAY_PENDING,GenerationRebuildService.State.ROLLUP_PENDING);
        }
        throw new AssertionError("VE D2 rebuild budget exhausted");
    }

    // Model derived from requested actions, never from the RM SQL view.
    private record Grain(UUID group,UUID sku,UUID warehouse) {}
    private static final class Totals {
        final Set<UUID> orders=new HashSet<>();
        int lines,units,amount;
        void add(Order o,Line line){orders.add(o.id());lines++;units+=line.quantity();amount+=line.quantity()*line.product().price();}
    }
    private Map<Grain,Totals> expected(List<Order> orders,boolean fulfilled){
        var out=new HashMap<Grain,Totals>();
        for(Order o:orders){
            if(fulfilled&&!o.fulfilled())continue;
            for(Line line:o.lines()){
                var k=new Grain(line.product().group(),line.product().sku(),fulfilled?o.warehouse():null);
                out.computeIfAbsent(k,ignored->new Totals()).add(o,line);
            }
        }
        return out;
    }

    private void verify(Business b,UUID gen,LocalDate day,MultidimensionalCoverageService.Proof proof,List<Order> orders){
        CanonicalProducerEvidence.assertSales(jdbc,b.tenant());
        CanonicalProducerEvidence.assertInventory(jdbc,b.tenant());
        for(boolean fulfilled:List.of(false,true)){
            String stream=fulfilled?"FULFILLED":"BOOKED";
            var want=expected(orders,fulfilled);
            var seen=new HashSet<Grain>();
            var cells=jdbc.query("""
                SELECT cell_id,group_id,sku_id,warehouse_id,currency,item_kind,amount,product_order_units,distinct_orders
                FROM crm.int_l3_cell WHERE tenant_id=? AND generation_id=? AND period_code='D' AND from_day=? AND stream_code=?
                """,(rs,n)->new Cell(rs.getObject(1,UUID.class),new Grain(rs.getObject(2,UUID.class),
                    rs.getObject(3,UUID.class),rs.getObject(4,UUID.class)),rs.getString(5),rs.getString(6),
                    rs.getBigDecimal(7),rs.getBigDecimal(8),rs.getLong(9)),b.tenant(),gen,day,stream);
            for(var c:cells){
                assertThat(seen.add(c.grain())).isTrue();
                assertThat(want).containsKey(c.grain());
                var e=want.get(c.grain());
                assertThat(c.currency()).isEqualTo("KZT");
                assertThat(c.kind()).isEqualTo("PRODUCT");
                assertThat(c.amount()).isEqualByComparingTo(BigDecimal.valueOf(e.amount));
                assertThat(c.units()).isEqualByComparingTo(BigDecimal.valueOf(e.units));
                assertThat(c.orders()).isEqualTo((long)e.orders.size());
                assertThat(jdbc.queryForList("""
                    SELECT order_id FROM crm.int_l3_cell_order WHERE tenant_id=? AND generation_id=? AND period_code='D'
                      AND from_day=? AND cell_id=?
                    """,UUID.class,b.tenant(),gen,day,c.id())).containsExactlyInAnyOrderElementsOf(e.orders);
            }
            assertThat(seen).containsExactlyInAnyOrderElementsOf(want.keySet());
            var l2Rows=jdbc.query("""
                SELECT group_id,sku_id,warehouse_id,order_id,amount,product_order_units
                FROM crm.int_l2_contribution WHERE tenant_id=? AND generation_id=? AND stream_code=? AND local_day=?
                """,(rs,n)->new InputRow(new Grain(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getObject(3,UUID.class)),
                    rs.getObject(4,UUID.class),rs.getBigDecimal(5),rs.getBigDecimal(6)),b.tenant(),gen,stream,day);
            var exact=new ArrayList<InputRow>();
            for(Order o:orders)if(!fulfilled||o.fulfilled())for(Line line:o.lines())
                exact.add(new InputRow(new Grain(line.product().group(),line.product().sku(),fulfilled?o.warehouse():null),
                    o.id(),BigDecimal.valueOf(line.quantity()*line.product().price()),BigDecimal.valueOf(line.quantity())));
            assertThat(l2Rows.stream().map(InputRow::normalized).toList())
                .containsExactlyInAnyOrderElementsOf(exact.stream().map(InputRow::normalized).toList());
            long count=orders.stream().filter(o->!fulfilled||o.fulfilled()).count();
            int amount=want.values().stream().mapToInt(x->x.amount).sum();
            int units=want.values().stream().mapToInt(x->x.units).sum();
            int lines=want.values().stream().mapToInt(x->x.lines).sum();
            List<UUID> ws=fulfilled?List.of(b.w1(),b.w2()):List.of();
            assertValue(b,gen,day,proof,fulfilled?L3DerivedSeriesService.Metric.FULFILLED_PRODUCT_ORDERS:L3DerivedSeriesService.Metric.BOOKED_ORDERS,b.root(),null,ws,null,count);
            assertValue(b,gen,day,proof,fulfilled?L3DerivedSeriesService.Metric.FULFILLED_AMOUNT:L3DerivedSeriesService.Metric.BOOKED_AMOUNT,b.root(),null,ws,"KZT",amount);
            assertValue(b,gen,day,proof,fulfilled?L3DerivedSeriesService.Metric.FULFILLED_PRODUCT_UNITS:L3DerivedSeriesService.Metric.BOOKED_PRODUCT_UNITS,b.root(),null,ws,null,units);
            assertValue(b,gen,day,proof,fulfilled?L3DerivedSeriesService.Metric.FULFILLED_LINES:L3DerivedSeriesService.Metric.BOOKED_LINES,b.root(),null,ws,null,lines);
        }
        for(Product p:List.of(b.a(),b.b(),b.c()))for(UUID w:List.of(b.w1(),b.w2())){
            int out=orders.stream().filter(o->o.fulfilled()&&o.warehouse().equals(w))
                .flatMap(o->o.lines().stream()).filter(x->x.product().sku().equals(p.sku())).mapToInt(Line::quantity).sum();
            assertValue(b,gen,day,proof,L3DerivedSeriesService.Metric.STOCK_IN,null,p.sku(),List.of(w),null,10);
            assertValue(b,gen,day,proof,L3DerivedSeriesService.Metric.STOCK_OUT,null,p.sku(),List.of(w),null,out);
            assertThat(jdbc.queryForObject("""
                SELECT on_hand-reserved FROM crm.inv_stock_balance WHERE tenant_id=? AND location_id=? AND item_id=?
                """,BigDecimal.class,b.tenant(),w,p.sku())).isEqualByComparingTo(BigDecimal.valueOf(10-out));
        }
    }
    private record Cell(UUID id,Grain grain,String currency,String kind,BigDecimal amount,BigDecimal units,long orders){}
    private record InputRow(Grain grain,UUID order,BigDecimal amount,BigDecimal units){
        InputRow normalized(){return new InputRow(grain,order,amount.stripTrailingZeros(),units.stripTrailingZeros());}
    }
    private void assertValue(Business b,UUID gen,LocalDate day,MultidimensionalCoverageService.Proof proof,
                             L3DerivedSeriesService.Metric metric,UUID group,UUID sku,List<UUID> warehouses,String currency,long want){
        var tx=new TransactionTemplate(transactions);
        tx.setReadOnly(true);tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        var value=tx.execute(status->{
            var r=proof.revisions();
            var policy=new PeriodResolver.Policy(zone,b.calendar());
            var snapshot=new L3DerivedSeriesService.Snapshot(day,day.plusDays(1),policy,
                new L3DerivedSeriesService.Revision(r.source(),r.dirty(),r.receipt(),r.materialization(),r.lifecycle()));
            var p=PeriodResolver.resolve(PeriodResolver.Code.D,day,policy);
            var observation=reader.readPeriods(b.tenant(),gen,metric,
                new L3DerivedSeriesService.Filter(null,group,sku,warehouses,currency),
                PeriodResolver.Code.D,List.of(p),snapshot).getFirst();
            assertThat(observation.quality()).isNotEqualTo(DataQuality.STALE);
            return observation.value();
        });
        // A zero movement stream has no observation, not a synthetic zero cell.
        if(want==0&&metric==L3DerivedSeriesService.Metric.STOCK_OUT)assertThat(value).isEqualTo(null);
        else assertThat(value).as(metric.name()).isEqualByComparingTo(BigDecimal.valueOf(want));
    }
}
