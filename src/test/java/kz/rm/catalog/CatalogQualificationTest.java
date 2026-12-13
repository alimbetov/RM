package kz.rm.catalog;

import kz.rm.iam.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@org.springframework.context.annotation.Import(kz.rm.tasks.PerfSqlProbeConfig.class)
class CatalogQualificationTest {
    @Autowired CatalogItemService commands;
    @Autowired CatalogQueryService queries;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired UserAccountRepository users;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired JdbcTemplate jdbc;

    private record Tenant(UUID tenant,UUID owner,UUID organization) {}
    private Tenant tenant(){
        var owner=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "cat-owner-"+UUID.randomUUID(),"Catalog owner"));
        var org=organizations.saveAndFlush(new OrganizationEntity(UUID.randomUUID(),
                "Catalog LLP","Catalog","KZ"));
        var workspace=workspaces.saveAndFlush(WorkspaceEntity.organization(UUID.randomUUID(),org.getId()));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org.getId(),
                owner.getId(),OrganizationMembershipEntity.Role.OWNER));
        jdbc.update("UPDATE iam_workspace SET status='ACTIVE' WHERE id=?",workspace.getId());
        return new Tenant(workspace.getId(),owner.getId(),org.getId());
    }
    private UUID user(){
        return users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "cat-user-"+UUID.randomUUID(),"Catalog worker")).getId();
    }
    private void member(Tenant tenant,UUID staff){
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),
                tenant.organization(),staff,OrganizationMembershipEntity.Role.MEMBER));
    }
    private VerifiedActor verified(UUID id){
        String subject=jdbc.queryForObject("SELECT external_subject FROM iam_user_account WHERE id=?",
                String.class,id);
        org.springframework.security.oauth2.jwt.JwtDecoder decoder=token->
                org.springframework.security.oauth2.jwt.Jwt.withTokenValue(token)
                .header("alg","RS256").subject(subject).issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300)).build();
        return new OidcActorResolver(decoder,users).resolve("synthetic-only");
    }
    private void grant(Tenant tenant,UUID staff,DomainPermission... permissions){
        var actor=verified(tenant.owner());
        var role=roles.createRole(actor,tenant.tenant(),
                "CAT_"+UUID.randomUUID().toString().replace("-","").substring(0,14).toUpperCase(),
                "Catalog access");
        for(var perm:permissions)roles.grant(actor,tenant.tenant(),role.id(),perm);
        roles.assign(actor,tenant.tenant(),staff,role.id());
        roles.enable(actor,tenant.tenant());
    }

    @Autowired CatalogGroupService groups;

    @Test void perfCatalogPopulatedPageBudget(){
        var a=tenant();var b=tenant();UUID staff=user();
        member(a,staff);member(b,staff);
        grant(a,staff,DomainPermission.CATALOG_READ,DomainPermission.CATALOG_WRITE);
        grant(b,staff,DomainPermission.CATALOG_READ,DomainPermission.CATALOG_WRITE);
        var actor=verified(staff);
        var ids=new java.util.HashSet<UUID>();
        for(int i=0;i<100;i++)ids.add(commands.createDraft(actor,a.tenant(),"PERF-"+i,
            CatalogItem.Kind.PRODUCT,"ru","Product "+i,null).id());
        commands.createDraft(actor,b.tenant(),"PERF-0",CatalogItem.Kind.PRODUCT,"ru","Foreign",null);
        long total=-1;
        for(int size:new int[]{1,10,25,50,100}){
            try(var trace=kz.rm.tasks.RadarSqlProbe.capture(false)){
                var page=queries.search(actor,a.tenant(),CatalogItem.Kind.PRODUCT,CatalogItem.State.DRAFT,null,null,0,size);
                assertThat(page.getTotalElements()).isEqualTo(100);
                assertThat(page.getContent()).hasSize(size);
                for(var row:page.getContent())assertThat(ids).contains(row.id());
                assertThat(trace.relationStatements("crm.cat_item")).isEqualTo(2);
                assertThat(trace.relationStatements("crm.cat_item_i18n")).isZero();
                assertThat(trace.relationStatements("crm.cat_price")).isZero();
                if(total<0)total=trace.executions();
                assertThat(trace.executions()).isEqualTo(total);
                System.out.printf("PERF-R53D catalog size=%d total=%d business=2%n",size,total);
            }
        }
    }

    @Test void perfCatalogAncestorDepthBoundAndConstantSql(){
        var a=tenant();var b=tenant();UUID staff=user();
        member(a,staff);member(b,staff);
        grant(a,staff,DomainPermission.CATALOG_WRITE);
        grant(b,staff,DomainPermission.CATALOG_WRITE);
        var actor=verified(staff);
        UUID parent=null;
        for(int depth=0;depth<=31;depth++){
            try(var trace=kz.rm.tasks.RadarSqlProbe.capture(false)){
                var node=groups.appendNode(actor,a.tenant(),CatalogItem.Kind.PRODUCT,"DEPTH-"+depth,"Node",parent,0);
                parent=node.id();
                // parent check, revision check, bounded CTE, INSERT.
                assertThat(trace.relationStatements("crm.cat_group_node")).isEqualTo(depth==0?2:4);
                System.out.printf("PERF-R53 catalog depth=%d business=%d%n",depth,trace.relationStatements("crm.cat_group_node"));
            }
        }
        UUID last=parent;
        assertThatThrownBy(()->groups.appendNode(actor,a.tenant(),CatalogItem.Kind.PRODUCT,"TOO-DEEP","Node",last,0))
            .hasMessage("CAT_GROUP_DEPTH_LIMIT");
        assertThatThrownBy(()->groups.appendNode(actor,a.tenant(),CatalogItem.Kind.PRODUCT,"DEPTH-1","Cycle",last,1))
            .hasMessage("CAT_GROUP_CYCLE");
        assertThatThrownBy(()->groups.appendNode(actor,b.tenant(),CatalogItem.Kind.PRODUCT,"FOREIGN","Node",last,0))
            .hasMessage("CAT_GROUP_PARENT_NOT_FOUND");
        assertThatThrownBy(()->groups.appendNode(actor,a.tenant(),CatalogItem.Kind.SERVICE,"OTHER-KIND","Node",last,0))
            .hasMessage("CAT_GROUP_PARENT_NOT_FOUND");
    }

    @Test void twoTenantCatalogSkuPricePublicationAndReadOnlyBoundary() {
        var a=tenant();var b=tenant();
        UUID shared=user(),staffB=user();
        member(a,shared);member(b,shared);member(b,staffB);
        grant(a,shared,DomainPermission.CATALOG_READ,DomainPermission.CATALOG_WRITE,
                DomainPermission.CATALOG_PRICE_MANAGE,DomainPermission.CATALOG_PUBLISH);
        grant(b,shared,DomainPermission.CATALOG_READ);
        grant(b,staffB,DomainPermission.CATALOG_READ,DomainPermission.CATALOG_WRITE,
                DomainPermission.CATALOG_PRICE_MANAGE,DomainPermission.CATALOG_PUBLISH);
        var actor=verified(shared);
        var itemA=commands.createDraft(actor,a.tenant()," sku-001 ",CatalogItem.Kind.PRODUCT,
                "ru","Промышленный датчик","MOD-1");
        var itemB=commands.createDraft(verified(staffB),b.tenant(),"SKU-001",
                CatalogItem.Kind.PRODUCT,"ru","Other tenant product","MOD-1");
        // FE-CAT-001: the same human has write permission in A and only read in B.
        var groupA=groups.appendNode(actor,a.tenant(),CatalogItem.Kind.PRODUCT,"SHARED","A",null,0);
        var groupB=groups.appendNode(verified(staffB),b.tenant(),CatalogItem.Kind.PRODUCT,"SHARED","B",null,0);
        groups.assign(actor,a.tenant(),itemA.id(),groupA.id(),0);
        groups.assign(verified(staffB),b.tenant(),itemB.id(),groupB.id(),0);
        assertThat(groups.search(actor,b.tenant(),CatalogItem.Kind.PRODUCT,true,0,10).getContent())
            .extracting(CatalogGroupService.Node::id).containsExactly(groupB.id());
        assertThat(groups.getNode(actor,b.tenant(),groupB.id())).isEqualTo(groupB);
        assertThat(groups.getAssignment(actor,b.tenant(),itemB.id(),null).groupId()).isEqualTo(groupB.id());
        assertThat(queries.get(actor,b.tenant(),itemB.id(),Instant.now()).groupAssignment().groupId()).isEqualTo(groupB.id());
        assertThatThrownBy(()->groups.getNode(actor,b.tenant(),groupA.id()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->groups.getAssignment(actor,b.tenant(),itemA.id(),null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->groups.appendNode(actor,b.tenant(),CatalogItem.Kind.PRODUCT,"SHARED","Denied",null,1))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->groups.assign(actor,b.tenant(),itemB.id(),groupB.id(),1))
            .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_group_node WHERE tenant_id=?",Integer.class,b.tenant())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_group_assignment WHERE tenant_id=?",Integer.class,b.tenant())).isEqualTo(1);
        assertThat(itemA.sku()).isEqualTo("SKU-001");
        assertThat(itemA.modelCode()).isEqualTo("MOD-1");
        assertThat(itemA.rowVersion()).isZero();
        assertThatThrownBy(()->commands.createDraft(actor,b.tenant(),"OTHER",
                CatalogItem.Kind.PRODUCT,"ru","Denied",null))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->commands.publish(actor,a.tenant(),itemA.id(),0))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->commands.addPriceRevision(actor,b.tenant(),itemB.id(),
                BigDecimal.TEN,new String("KZT"),Instant.parse("2026-11-01T00:00:00Z"),0))
                .isInstanceOf(SecurityException.class);
        Instant effective=Instant.parse("2026-11-01T00:00:00Z");
        var priced=commands.addPriceRevision(actor,a.tenant(),itemA.id(),
                new BigDecimal("1500.0000"),"KZT",effective,0);
        assertThat(priced.rowVersion()).isEqualTo(1);
        assertThatThrownBy(()->commands.addPriceRevision(actor,a.tenant(),itemA.id(),
                BigDecimal.ONE,"KZT",effective,1))
                .isInstanceOf(IllegalArgumentException.class);
        var published=commands.publish(actor,a.tenant(),itemA.id(),1);
        assertThat(published.state()).isEqualTo(CatalogItem.State.PUBLISHED);
        assertThat(queries.get(actor,a.tenant(),itemA.id(),effective.minusSeconds(1))
                .effectivePrice()).isNull();
        assertThat(queries.get(actor,a.tenant(),itemA.id(),effective.plusSeconds(1))
                .effectivePrice().amount()).isEqualByComparingTo("1500.0000");
        assertThat(queries.search(actor,a.tenant(),CatalogItem.Kind.PRODUCT,
                CatalogItem.State.PUBLISHED,null,"MOD-1",0,1).getTotalElements())
                .isEqualTo(1);
        assertThat(queries.search(actor,b.tenant(),CatalogItem.Kind.PRODUCT,
                null,"SKU-001",null,0,10).getContent())
                .extracting(CatalogItemService.Item::id).containsExactly(itemB.id());
        assertThatThrownBy(()->queries.get(actor,a.tenant(),itemB.id(),Instant.now()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->commands.archive(actor,a.tenant(),itemB.id(),0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->commands.upsertTranslation(actor,a.tenant(),itemA.id(),
                "kk","Датчик",2)).isInstanceOf(IllegalStateException.class);
        var archived=commands.archive(actor,a.tenant(),itemA.id(),2);
        assertThat(archived.state()).isEqualTo(CatalogItem.State.ARCHIVED);
        assertThat(queries.history(actor,a.tenant(),itemA.id(),10))
                .extracting(CatalogQueryService.Event::action)
                .containsExactlyInAnyOrder("CREATED","PRICE_REVISED","PUBLISHED","ARCHIVED");
        assertThat(queries.priceHistory(actor,a.tenant(),itemA.id(),0,10).getTotalElements())
                .isEqualTo(1);
    }

    @Test void draftTranslationsAndVersionCasCannotLeakOtherTenant() {
        var a=tenant();UUID staff=user();member(a,staff);
        grant(a,staff,DomainPermission.CATALOG_READ,DomainPermission.CATALOG_WRITE);
        var actor=verified(staff);
        var item=commands.createDraft(actor,a.tenant(),"SERVICE-01",CatalogItem.Kind.SERVICE,
                "en","Consultation",null);
        var updated=commands.upsertTranslation(actor,a.tenant(),item.id(),"kk","Кеңес",0);
        assertThat(updated.rowVersion()).isEqualTo(1);
        assertThatThrownBy(()->commands.updateModelCode(actor,a.tenant(),item.id(),"MODEL-1",0))
                .isInstanceOf(IllegalStateException.class);
        var newModel=commands.updateModelCode(actor,a.tenant(),item.id(),"model_1",1);
        assertThat(newModel.modelCode()).isEqualTo("MODEL_1");
        assertThatThrownBy(()->commands.addPriceRevision(actor,a.tenant(),item.id(),
                BigDecimal.ONE,"KZT",Instant.now(),2)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->commands.publish(actor,a.tenant(),item.id(),2))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->queries.search(actor,a.tenant(),null,null,null,null,0,101))
                .isInstanceOf(IllegalArgumentException.class);
    }



    @Test void sellerEditR1SplitEmployeeGrantsPreserveCatalogVersionsAndImmutablePriceHistory() {
        var t=tenant();
        UUID editorId=user(),pricerId=user(),publisherId=user(),viewerId=user();
        for(UUID id:new UUID[]{editorId,pricerId,publisherId,viewerId})member(t,id);
        grant(t,editorId,DomainPermission.CATALOG_WRITE);
        grant(t,pricerId,DomainPermission.CATALOG_PRICE_MANAGE);
        grant(t,publisherId,DomainPermission.CATALOG_PUBLISH);
        grant(t,viewerId,DomainPermission.CATALOG_READ);
        var editor=verified(editorId);
        var pricer=verified(pricerId);
        var publisher=verified(publisherId);
        var viewer=verified(viewerId);
        var owner=verified(t.owner());

        assertThat(jdbc.queryForObject("""
                SELECT enforced FROM public.iam_tenant_rbac_config WHERE tenant_id=?
                """,Boolean.class,t.tenant())).isTrue();
        assertThatThrownBy(()->commands.createDraft(owner,t.tenant(),"OWNER-UNAUTHORIZED",
                CatalogItem.Kind.PRODUCT,"ru","Owner cannot bypass grants",null))
                .isInstanceOf(SecurityException.class);
        var created=commands.createDraft(editor,t.tenant()," EDIT-"+UUID.randomUUID(),
                CatalogItem.Kind.PRODUCT,"ru","Original name",null);
        var model=commands.updateModelCode(editor,t.tenant(),created.id(),"model-a",0);
        var kk=commands.upsertTranslation(editor,t.tenant(),created.id(),"kk","Құрал",1);
        var renamed=commands.upsertTranslation(editor,t.tenant(),created.id(),"ru",
                "Edited catalog title",2);
        assertThat(model.rowVersion()).isEqualTo(1);
        assertThat(kk.rowVersion()).isEqualTo(2);
        assertThat(renamed.rowVersion()).isEqualTo(3);
        assertThatThrownBy(()->commands.addPriceRevision(editor,t.tenant(),created.id(),
                new BigDecimal("600.0000"),"KZT",Instant.parse("2026-11-01T00:00:00Z"),3))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->commands.publish(editor,t.tenant(),created.id(),3))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->commands.updateModelCode(pricer,t.tenant(),created.id(),
                "PRICER-NOT-EDITOR",3)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->commands.upsertTranslation(publisher,t.tenant(),created.id(),
                "kk","Denied",3)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->commands.updateModelCode(viewer,t.tenant(),created.id(),
                "READONLY",3)).isInstanceOf(SecurityException.class);

        var firstPrice=commands.addPriceRevision(pricer,t.tenant(),created.id(),
                new BigDecimal("700.0000"),"KZT",Instant.parse("2026-11-01T00:00:00Z"),3);
        assertThat(firstPrice.rowVersion()).isEqualTo(4);
        assertThatThrownBy(()->commands.publish(pricer,t.tenant(),created.id(),4))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->commands.addPriceRevision(publisher,t.tenant(),created.id(),
                new BigDecimal("800.0000"),"KZT",Instant.parse("2026-11-02T00:00:00Z"),4))
                .isInstanceOf(SecurityException.class);
        var published=commands.publish(publisher,t.tenant(),created.id(),4);
        assertThat(published.state()).isEqualTo(CatalogItem.State.PUBLISHED);
        assertThat(published.rowVersion()).isEqualTo(5);
        assertThatThrownBy(()->commands.upsertTranslation(editor,t.tenant(),created.id(),
                "ru","Not allowed after publish",5))
                .isInstanceOf(IllegalStateException.class);

        var secondPrice=commands.addPriceRevision(pricer,t.tenant(),created.id(),
                new BigDecimal("900.0000"),"KZT",Instant.parse("2026-11-02T00:00:00Z"),5);
        assertThat(secondPrice.rowVersion()).isEqualTo(6);
        assertThatThrownBy(()->commands.addPriceRevision(pricer,t.tenant(),created.id(),
                BigDecimal.ONE,"KZT",Instant.parse("2026-11-03T00:00:00Z"),5))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->commands.createDraft(viewer,t.tenant(),"VIEWER-DENIED",
                CatalogItem.Kind.PRODUCT,"ru","Denied",null))
                .isInstanceOf(SecurityException.class);

        assertThat(jdbc.queryForObject("""
                SELECT name FROM crm.cat_item_i18n
                WHERE tenant_id=? AND item_id=? AND locale='ru'
                """,String.class,t.tenant(),created.id())).isEqualTo("Edited catalog title");
        assertThat(jdbc.queryForObject("""
                SELECT name FROM crm.cat_item_i18n
                WHERE tenant_id=? AND item_id=? AND locale='kk'
                """,String.class,t.tenant(),created.id())).isEqualTo("Құрал");
        assertThat(jdbc.queryForObject("""
                SELECT model_code FROM crm.cat_item WHERE tenant_id=? AND id=?
                """,String.class,t.tenant(),created.id())).isEqualTo("MODEL-A");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.cat_price
                WHERE tenant_id=? AND item_id=?
                """,Integer.class,t.tenant(),created.id())).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.cat_price
                WHERE tenant_id=? AND item_id=? AND unit_price=700.0000
                  AND currency='KZT'
                """,Integer.class,t.tenant(),created.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.cat_price
                WHERE tenant_id=? AND item_id=? AND unit_price=900.0000
                  AND currency='KZT'
                """,Integer.class,t.tenant(),created.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.cat_item_event
                WHERE tenant_id=? AND item_id=?
                """,Integer.class,t.tenant(),created.id())).isEqualTo(7);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.cat_item_event
                WHERE tenant_id=? AND item_id=? AND action_code='PRICE_REVISED'
                  AND actor_id=?
                """,Integer.class,t.tenant(),created.id(),pricerId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.cat_item_event
                WHERE tenant_id=? AND item_id=? AND action_code='PUBLISHED'
                  AND actor_id=? AND previous_version=4 AND new_version=5
                """,Integer.class,t.tenant(),created.id(),publisherId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT row_version FROM crm.cat_item
                WHERE tenant_id=? AND id=?
                """,Long.class,t.tenant(),created.id())).isEqualTo(6);
    }

    @Test void sellerEditR0SameSkuAcrossTenantsUsesEmployeeSpecificGrants() {
        var a=tenant();
        var b=tenant();
        UUID dual=user();
        member(a,dual);
        member(b,dual);
        grant(a,dual,DomainPermission.CATALOG_READ,DomainPermission.CATALOG_WRITE,
                DomainPermission.CATALOG_PRICE_MANAGE);
        grant(b,dual,DomainPermission.CATALOG_READ,DomainPermission.CATALOG_WRITE);
        VerifiedActor editor=verified(dual);
        String sku="DUAL-"+UUID.randomUUID();
        var productA=commands.createDraft(editor,a.tenant(),sku,
                CatalogItem.Kind.PRODUCT,"ru","Tenant A item",null);
        var productB=commands.createDraft(editor,b.tenant(),sku,
                CatalogItem.Kind.PRODUCT,"ru","Tenant B item",null);
        Instant date=Instant.parse("2026-11-01T00:00:00Z");
        assertThat(commands.addPriceRevision(editor,a.tenant(),productA.id(),
                new BigDecimal("1400.0000"),"KZT",date,0).rowVersion()).isEqualTo(1);
        assertThatThrownBy(()->commands.addPriceRevision(editor,b.tenant(),productB.id(),
                new BigDecimal("999.0000"),"KZT",date,0))
                .isInstanceOf(SecurityException.class);

        // Even a user present in both organizations cannot write a foreign
        // item through the other tenant context with a shared SKU.
        assertThatThrownBy(()->commands.updateModelCode(editor,a.tenant(),
                productB.id(),"FOREIGN",0))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.cat_price WHERE tenant_id=? AND item_id=?
                """,Integer.class,a.tenant(),productA.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.cat_price WHERE tenant_id=? AND item_id=?
                """,Integer.class,b.tenant(),productB.id())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT row_version FROM crm.cat_item WHERE tenant_id=? AND id=?
                """,Long.class,b.tenant(),productB.id())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.cat_item_event
                WHERE tenant_id=? AND item_id=? AND action_code='PRICE_REVISED'
                """,Integer.class,b.tenant(),productB.id())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.cat_item WHERE sku=? AND tenant_id IN (?,?)
                """,Integer.class,productA.sku(),a.tenant(),b.tenant())).isEqualTo(2);
    }

    @Test void sellerEditR0RevokedPriceGrantCannotAppendAnotherRevision() {
        var t=tenant();
        UUID editorId=user();
        member(t,editorId);
        VerifiedActor owner=verified(t.owner());
        var role=roles.createRole(owner,t.tenant(),
                "EDR0_"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(),
                "Catalog edit R0 role");
        roles.grant(owner,t.tenant(),role.id(),DomainPermission.CATALOG_WRITE);
        roles.grant(owner,t.tenant(),role.id(),DomainPermission.CATALOG_PRICE_MANAGE);
        roles.assign(owner,t.tenant(),editorId,role.id());
        roles.enable(owner,t.tenant());
        VerifiedActor editor=verified(editorId);

        var product=commands.createDraft(editor,t.tenant(),
                "REVOKE-"+UUID.randomUUID(),CatalogItem.Kind.PRODUCT,
                "ru","Scoped price",null);
        var first=commands.addPriceRevision(editor,t.tenant(),product.id(),
                new BigDecimal("450.0000"),"KZT",
                Instant.parse("2026-11-01T00:00:00Z"),0);
        assertThat(first.rowVersion()).isEqualTo(1);

        roles.revoke(owner,t.tenant(),role.id(),DomainPermission.CATALOG_PRICE_MANAGE);
        assertThatThrownBy(()->commands.addPriceRevision(editor,t.tenant(),product.id(),
                new BigDecimal("480.0000"),"KZT",
                Instant.parse("2026-11-02T00:00:00Z"),first.rowVersion()))
                .isInstanceOf(SecurityException.class);

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.cat_price WHERE tenant_id=? AND item_id=?
                """,Integer.class,t.tenant(),product.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT row_version FROM crm.cat_item WHERE tenant_id=? AND id=?
                """,Long.class,t.tenant(),product.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.cat_item_event
                WHERE tenant_id=? AND item_id=? AND action_code='PRICE_REVISED'
                """,Integer.class,t.tenant(),product.id())).isEqualTo(1);
        // A stale actor is not a stored capability: ordinary catalog edits
        // remain allowed only because this employee retains CATALOG_WRITE.
        assertThat(commands.updateModelCode(editor,t.tenant(),product.id(),
                "MODEL-A",1).rowVersion()).isEqualTo(2);
    }

    @Test void sellerEditR0PostgresTwoEditorsOneCatalogPriceRevisionWins() throws Exception {
        try(var connection=java.util.Objects.requireNonNull(jdbc.getDataSource()).getConnection()) {
            org.junit.jupiter.api.Assumptions.assumeTrue(
                    connection.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
        var t=tenant();
        UUID first=user(),second=user();
        member(t,first);
        member(t,second);
        grant(t,first,DomainPermission.CATALOG_WRITE,DomainPermission.CATALOG_PRICE_MANAGE);
        grant(t,second,DomainPermission.CATALOG_PRICE_MANAGE);
        var editorA=verified(first);
        var editorB=verified(second);
        var product=commands.createDraft(editorA,t.tenant(),
                "CAS-"+UUID.randomUUID(),CatalogItem.Kind.PRODUCT,
                "ru","Price CAS race",null);
        var start=new java.util.concurrent.CountDownLatch(1);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Boolean> a=()->{
                if(!start.await(10,java.util.concurrent.TimeUnit.SECONDS))
                    throw new AssertionError("Price race start timed out");
                try {
                    commands.addPriceRevision(editorA,t.tenant(),product.id(),
                            new BigDecimal("1100.0000"),"KZT",
                            Instant.parse("2026-11-01T00:00:00Z"),0);
                    return true;
                } catch (IllegalStateException conflict) { return false; }
            };
            java.util.concurrent.Callable<Boolean> b=()->{
                if(!start.await(10,java.util.concurrent.TimeUnit.SECONDS))
                    throw new AssertionError("Price race start timed out");
                try {
                    commands.addPriceRevision(editorB,t.tenant(),product.id(),
                            new BigDecimal("1200.0000"),"KZT",
                            Instant.parse("2026-11-02T00:00:00Z"),0);
                    return true;
                } catch (IllegalStateException conflict) { return false; }
            };
            var fa=pool.submit(a);
            var fb=pool.submit(b);
            start.countDown();
            boolean winnerA=fa.get(20,java.util.concurrent.TimeUnit.SECONDS);
            boolean winnerB=fb.get(20,java.util.concurrent.TimeUnit.SECONDS);
            assertThat((winnerA?1:0)+(winnerB?1:0)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.cat_price WHERE tenant_id=? AND item_id=?
                """,Integer.class,t.tenant(),product.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT row_version FROM crm.cat_item WHERE tenant_id=? AND id=?
                """,Long.class,t.tenant(),product.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.cat_item_event
                WHERE tenant_id=? AND item_id=? AND action_code='PRICE_REVISED'
                """,Integer.class,t.tenant(),product.id())).isEqualTo(1);
    }

    @Test void postgresCatalogGroupAssignmentOneRevisionWins() throws Exception {
        try(var connection=java.util.Objects.requireNonNull(jdbc.getDataSource()).getConnection()){
            org.junit.jupiter.api.Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
        var t=tenant();UUID first=user(),second=user();member(t,first);member(t,second);
        grant(t,first,DomainPermission.CATALOG_READ,DomainPermission.CATALOG_WRITE);
        grant(t,second,DomainPermission.CATALOG_READ,DomainPermission.CATALOG_WRITE);
        var a=verified(first);var b=verified(second);
        var item=commands.createDraft(a,t.tenant(),"GROUP-RACE",CatalogItem.Kind.PRODUCT,"ru","Product",null);
        var g1=groups.appendNode(a,t.tenant(),CatalogItem.Kind.PRODUCT,"RACE-A","A",null,0);
        var g2=groups.appendNode(b,t.tenant(),CatalogItem.Kind.PRODUCT,"RACE-B","B",null,0);
        var start=new java.util.concurrent.CountDownLatch(1);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.function.BiFunction<VerifiedActor,UUID,java.util.concurrent.Callable<UUID>> command=(actor,group)->()->{
            if(!start.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("race start timeout");
            try{return groups.assign(actor,t.tenant(),item.id(),group,0).groupId();}
            catch(CatalogGroupConflictException conflict){
                assertThat(conflict.code()).isEqualTo(CatalogGroupConflictException.Code.CAT_ASSIGNMENT_STALE_REVISION);
                return null;
            }
        };
        try {
            var x=pool.submit(command.apply(a,g1.id()));
            var y=pool.submit(command.apply(b,g2.id()));
            start.countDown();
            UUID left=x.get(20,java.util.concurrent.TimeUnit.SECONDS),right=y.get(20,java.util.concurrent.TimeUnit.SECONDS);
            assertThat((left==null?0:1)+(right==null?0:1)).isEqualTo(1);
            UUID winner=left==null?right:left;
            assertThat(groups.getAssignment(a,t.tenant(),item.id(),null)).isEqualTo(new CatalogGroupService.Assignment(item.id(),1,winner));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_group_assignment WHERE tenant_id=? AND item_id=?",Integer.class,t.tenant(),item.id())).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT group_id FROM crm.cat_group_assignment WHERE tenant_id=? AND item_id=? AND revision=1",UUID.class,t.tenant(),item.id())).isEqualTo(winner);
            for(long revision=0;revision<2;revision++){
                long expected=revision;
                var gate=new java.util.concurrent.CountDownLatch(1);
                java.util.function.Function<VerifiedActor,java.util.concurrent.Callable<CatalogGroupService.Node>> append=actor->()->{
                    if(!gate.await(10,java.util.concurrent.TimeUnit.SECONDS))
                        throw new IllegalStateException("group race start timeout");
                    try{return groups.appendNode(actor,t.tenant(),CatalogItem.Kind.PRODUCT,
                        "RACE-HEAD","Concurrent group",null,expected);}
                    catch(CatalogGroupConflictException conflict){
                        assertThat(conflict.code()).isEqualTo(CatalogGroupConflictException.Code.CAT_GROUP_STALE_REVISION);
                        return null;
                    }
                };
                var firstAppend=pool.submit(append.apply(a));
                var secondAppend=pool.submit(append.apply(b));
                gate.countDown();
                var firstResult=firstAppend.get(20,java.util.concurrent.TimeUnit.SECONDS);
                var secondResult=secondAppend.get(20,java.util.concurrent.TimeUnit.SECONDS);
                assertThat((firstResult==null?0:1)+(secondResult==null?0:1)).isEqualTo(1);
                var accepted=firstResult==null?secondResult:firstResult;
                assertThat(accepted.revision()).isEqualTo(expected+1);
                assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM crm.cat_group_node
                    WHERE tenant_id=? AND kind='PRODUCT' AND group_code='RACE-HEAD'
                    """,Integer.class,t.tenant())).isEqualTo((int)expected+1);
                assertThat(jdbc.queryForObject("""
                    SELECT id FROM crm.cat_group_node
                    WHERE tenant_id=? AND kind='PRODUCT' AND group_code='RACE-HEAD' AND revision=?
                    """,UUID.class,t.tenant(),expected+1)).isEqualTo(accepted.id());
                assertThat(groups.getNode(a,t.tenant(),accepted.id())).isEqualTo(accepted);
            }
        }finally{pool.shutdownNow();}
    }

    @Test void postgresCatalogPriceAndAuditAreAppendOnly() throws Exception {
        try(var connection=java.util.Objects.requireNonNull(jdbc.getDataSource()).getConnection()){
            org.junit.jupiter.api.Assumptions.assumeTrue(
                    connection.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
        var t=tenant();var staff=user();member(t,staff);
        grant(t,staff,DomainPermission.CATALOG_WRITE,DomainPermission.CATALOG_PRICE_MANAGE,
                DomainPermission.CATALOG_READ);
        var actor=verified(staff);
        var item=commands.createDraft(actor,t.tenant(),"EVENT-SKU",CatalogItem.Kind.PRODUCT,
                "ru","Catalog evidence",null);
        commands.addPriceRevision(actor,t.tenant(),item.id(),BigDecimal.ONE,"KZT",
                Instant.parse("2026-11-01T00:00:00Z"),0);
        assertThatThrownBy(()->jdbc.update("""
                UPDATE crm.cat_price SET unit_price=999
                WHERE tenant_id=? AND item_id=?
                """,t.tenant(),item.id()))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->jdbc.update("""
                DELETE FROM crm.cat_item_event WHERE tenant_id=? AND item_id=?
                """,t.tenant(),item.id()))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(queries.priceHistory(actor,t.tenant(),item.id(),0,10)
                .getContent().getFirst().amount()).isEqualByComparingTo("1");
    }


    @Test void sellerEditR0EnforcedOwnerHasNoImplicitCatalogWriteOrPriceGrant() {
        var t=tenant(); UUID editorId=user(); member(t,editorId);
        grant(t,editorId,DomainPermission.CATALOG_WRITE,DomainPermission.CATALOG_PRICE_MANAGE);
        var editor=verified(editorId); var owner=verified(t.owner());
        var product=commands.createDraft(editor,t.tenant(),"R0-OWNER-GRANTS",
                CatalogItem.Kind.PRODUCT,"ru","Explicit grants",null);
        assertThatThrownBy(()->commands.createDraft(owner,t.tenant(),"R0-OWNER-DENIED",
                CatalogItem.Kind.PRODUCT,"ru","Denied",null)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->commands.addPriceRevision(owner,t.tenant(),product.id(),
                BigDecimal.ONE,"KZT",Instant.parse("2026-11-01T00:00:00Z"),0))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->groups.appendNode(owner,t.tenant(),CatalogItem.Kind.PRODUCT,
                "R0-OWNER-GROUP","Denied",null,0)).isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_item WHERE tenant_id=?",
                Integer.class,t.tenant())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.cat_item WHERE tenant_id=? AND id=?",
                Long.class,t.tenant(),product.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_price WHERE tenant_id=?",
                Integer.class,t.tenant())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_group_node WHERE tenant_id=?",
                Integer.class,t.tenant())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_item_event WHERE tenant_id=? AND item_id=?",
                Integer.class,t.tenant(),product.id())).isEqualTo(1);
        // The explicit employee grant, not membership ownership, permits pricing.
        assertThat(commands.addPriceRevision(editor,t.tenant(),product.id(),
                BigDecimal.ONE,"KZT",Instant.parse("2026-11-01T00:00:00Z"),0).rowVersion()).isEqualTo(1);
    }


    @Test void sellerEditR0PgCatalogNumericBoundariesRejectBeforeSqlWithoutVersionChange() throws Exception {
        try(var connection=java.util.Objects.requireNonNull(jdbc.getDataSource()).getConnection()) {
            org.junit.jupiter.api.Assumptions.assumeTrue(
                    connection.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
        var t=tenant(); UUID staff=user(); member(t,staff);
        grant(t,staff,DomainPermission.CATALOG_WRITE,DomainPermission.CATALOG_PRICE_MANAGE);
        var actor=verified(staff);
        var item=commands.createDraft(actor,t.tenant(),"R0-NUMERIC",CatalogItem.Kind.PRODUCT,"ru","Numeric",null);
        BigDecimal max=new BigDecimal("999999999999999.9999");
        var priced=commands.addPriceRevision(actor,t.tenant(),item.id(),max,"KZT",
                Instant.parse("2026-11-01T00:00:00Z"),0);
        assertThat(priced.rowVersion()).isEqualTo(1);
        for(BigDecimal invalid:java.util.List.of(new BigDecimal("1000000000000000"),
                new BigDecimal("1E+15"),new BigDecimal("0.00001"),new BigDecimal("-0.0001"),
                new BigDecimal(java.math.BigInteger.ONE,Integer.MIN_VALUE))) {
            assertThatThrownBy(()->commands.addPriceRevision(actor,t.tenant(),item.id(),invalid,"KZT",
                    Instant.parse("2026-11-02T00:00:00Z"),1))
                    .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid effective price");
        }
        // Catalog validates the currency format; storefront additionally validates ISO 4217.
        for(String malformed:new String[]{null,"kzt","KZ","KZT ","123"}) {
            assertThatThrownBy(()->commands.addPriceRevision(actor,t.tenant(),item.id(),BigDecimal.ONE,
                    malformed,Instant.parse("2026-11-02T00:00:00Z"),1))
                    .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid effective price");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_price WHERE tenant_id=? AND item_id=?",
                Integer.class,t.tenant(),item.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT unit_price FROM crm.cat_price WHERE tenant_id=? AND item_id=?",
                BigDecimal.class,t.tenant(),item.id())).isEqualByComparingTo(max);
        assertThat(jdbc.queryForObject("SELECT row_version FROM crm.cat_item WHERE tenant_id=? AND id=?",
                Long.class,t.tenant(),item.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_item_event WHERE tenant_id=? AND item_id=?",
                Integer.class,t.tenant(),item.id())).isEqualTo(2);
        assertThat(commands.addPriceRevision(actor,t.tenant(),item.id(),BigDecimal.ZERO,"KZT",
                Instant.parse("2026-11-02T00:00:00Z"),1).rowVersion()).isEqualTo(2);
    }

    @Test void sellerEditR0PgHistoricalCategoryAssignmentIsNotCurrentHeadFence() throws Exception {
        try(var connection=java.util.Objects.requireNonNull(jdbc.getDataSource()).getConnection()) {
            org.junit.jupiter.api.Assumptions.assumeTrue(
                    connection.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
        var t=tenant(); UUID staff=user(); member(t,staff);
        grant(t,staff,DomainPermission.CATALOG_READ,DomainPermission.CATALOG_WRITE);
        var actor=verified(staff);
        var item=commands.createDraft(actor,t.tenant(),"R0-GROUP-HEAD",CatalogItem.Kind.PRODUCT,"ru","Group",null);
        var first=groups.appendNode(actor,t.tenant(),CatalogItem.Kind.PRODUCT,"R0-HEAD","First",null,0);
        var next=groups.appendNode(actor,t.tenant(),CatalogItem.Kind.PRODUCT,"R0-HEAD","Next",null,1);
        // Existing ordinary contract intentionally accepts an immutable historical node.
        // This is a characterization test, not proof that an import current-head fence exists.
        var assigned=groups.assign(actor,t.tenant(),item.id(),first.id(),0);
        assertThat(assigned.groupId()).isEqualTo(first.id());
        assertThat(jdbc.queryForObject("SELECT max(revision) FROM crm.cat_group_node WHERE tenant_id=? AND kind='PRODUCT' AND group_code='R0-HEAD'",
                Long.class,t.tenant())).isEqualTo(next.revision());
        assertThat(jdbc.queryForObject("SELECT group_id FROM crm.cat_group_assignment WHERE tenant_id=? AND item_id=? AND revision=1",
                UUID.class,t.tenant(),item.id())).isEqualTo(first.id());
    }


    @Autowired org.springframework.transaction.PlatformTransactionManager groupFenceTx;

    private void groupFencePgOnly() throws Exception {
        try(var connection=java.util.Objects.requireNonNull(jdbc.getDataSource()).getConnection()){
            org.junit.jupiter.api.Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
    }
    private void waitGroupBlock(int waiting,int holding) throws InterruptedException {
        long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(8);
        do{
            if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT ? = ANY(pg_blocking_pids(?))",
                    Boolean.class,holding,waiting)))return;
            Thread.sleep(25);
        }while(System.nanoTime()<until);
        throw new AssertionError("Missing PostgreSQL group fence wait");
    }
    private void awaitGroupBarrier(java.util.concurrent.CountDownLatch signal){
        try{
            if(!signal.await(15,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("Group fence barrier timeout");
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
    }
    @Test void sellerR0PgCurrentGroupAssignmentWinsBeforeAppend() throws Exception {
        groupFencePgOnly();var t=tenant();UUID x=user(),y=user();member(t,x);member(t,y);
        grant(t,x,DomainPermission.CATALOG_WRITE);grant(t,y,DomainPermission.CATALOG_WRITE);
        var a=verified(x);var b=verified(y);
        var node=groups.appendNode(a,t.tenant(),CatalogItem.Kind.PRODUCT,"CURRENT-RACE-A","First",null,0);
        var item=commands.createDraft(a,t.tenant(),"CURRENT-RACE-A",CatalogItem.Kind.PRODUCT,"ru","Product",null);
        var tx=new org.springframework.transaction.support.TransactionTemplate(groupFenceTx);
        tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(30);
        var held=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
        var ap=new java.util.concurrent.CompletableFuture<Integer>();var bp=new java.util.concurrent.CompletableFuture<Integer>();
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var assign=pool.submit(()->tx.execute(status->{
                ap.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                var result=groups.assignCurrent(a,t.tenant(),item.id(),node.id(),0);
                held.countDown();awaitGroupBarrier(release);return result;
            }));
            awaitGroupBarrier(held);
            var append=pool.submit(()->tx.execute(status->{
                bp.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                return groups.appendNode(b,t.tenant(),CatalogItem.Kind.PRODUCT,"CURRENT-RACE-A","Second",null,1);
            }));
            waitGroupBlock(bp.get(8,java.util.concurrent.TimeUnit.SECONDS),ap.get(8,java.util.concurrent.TimeUnit.SECONDS));
            release.countDown();
            assertThat(assign.get(20,java.util.concurrent.TimeUnit.SECONDS).groupId()).isEqualTo(node.id());
            assertThat(append.get(20,java.util.concurrent.TimeUnit.SECONDS).revision()).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT group_id FROM crm.cat_group_assignment WHERE tenant_id=? AND item_id=? AND revision=1",
                    UUID.class,t.tenant(),item.id())).isEqualTo(node.id());
        }finally{release.countDown();pool.shutdownNow();}
    }
    @Test void sellerR0PgCurrentGroupAppendWinsAndStaleAssignmentDenied() throws Exception {
        groupFencePgOnly();var t=tenant();UUID x=user(),y=user();member(t,x);member(t,y);
        grant(t,x,DomainPermission.CATALOG_WRITE);grant(t,y,DomainPermission.CATALOG_WRITE);
        var a=verified(x);var b=verified(y);
        var node=groups.appendNode(a,t.tenant(),CatalogItem.Kind.PRODUCT,"CURRENT-RACE-B","First",null,0);
        var item=commands.createDraft(a,t.tenant(),"CURRENT-RACE-B",CatalogItem.Kind.PRODUCT,"ru","Product",null);
        var tx=new org.springframework.transaction.support.TransactionTemplate(groupFenceTx);
        tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(30);
        var held=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
        var ap=new java.util.concurrent.CompletableFuture<Integer>();var bp=new java.util.concurrent.CompletableFuture<Integer>();
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var append=pool.submit(()->tx.execute(status->{
                ap.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                var result=groups.appendNode(a,t.tenant(),CatalogItem.Kind.PRODUCT,"CURRENT-RACE-B","Second",null,1);
                held.countDown();awaitGroupBarrier(release);return result;
            }));
            awaitGroupBarrier(held);
            var assign=pool.submit(()->{
                try{
                    tx.execute(status->{
                        bp.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                        return groups.assignCurrent(b,t.tenant(),item.id(),node.id(),0);
                    });
                    return false;
                }catch(CatalogGroupConflictException e){
                    assertThat(e.code()).isEqualTo(CatalogGroupConflictException.Code.CAT_GROUP_STALE_REVISION);return true;
                }
            });
            waitGroupBlock(bp.get(8,java.util.concurrent.TimeUnit.SECONDS),ap.get(8,java.util.concurrent.TimeUnit.SECONDS));
            release.countDown();
            var current=append.get(20,java.util.concurrent.TimeUnit.SECONDS);
            assertThat(assign.get(20,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.cat_group_assignment WHERE tenant_id=? AND item_id=?",
                    Integer.class,t.tenant(),item.id())).isZero();
            var result=tx.execute(status->groups.assignCurrent(b,t.tenant(),item.id(),current.id(),0));
            assertThat(result.groupId()).isEqualTo(current.id());
            // Historical assignment remains an explicitly supported ordinary operation.
            assertThat(groups.assign(b,t.tenant(),item.id(),node.id(),1).groupId()).isEqualTo(node.id());
        }finally{release.countDown();pool.shutdownNow();}
    }

}
