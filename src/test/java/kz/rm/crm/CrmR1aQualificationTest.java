package kz.rm.crm;

import kz.rm.iam.*;
import kz.rm.security.kms.TenantKeyService;
import kz.rm.crm.dto.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.time.Instant;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.sql.DataSource;
import org.junit.jupiter.api.Assumptions;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@TestPropertySource(properties={"RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "rm.security.public-communications.qualification-enabled=true"})
class CrmR1aQualificationTest {
    @Autowired UserAccountRepository users;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired TenantKeyService keys;
    @Autowired CrmCustomerService crm;
    @Autowired CrmCustomerRepository customerMetadata;
    @Autowired CrmContactRepository contactMetadata;
    @Autowired CrmCategoryService categoryService;
    @Autowired CrmContractService contractService;
    @Autowired CrmHistoryService crmHistory;
    @Autowired CustomerCategoryRepository categoryMetadata;
    @Autowired CustomerContractRepository contractMetadata;
    @Autowired AuthenticatedCrmCommands secureCommands;
    @Autowired AuthenticatedCrmQueries secureQueries;
    @Autowired PlatformTransactionManager transactions;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired kz.rm.geo.KatoReferenceService katoReference;
    @Autowired CrmEmailUnsubscribeService unsubscribe;
    @Autowired org.springframework.web.context.WebApplicationContext webContext;
    @Autowired @org.springframework.beans.factory.annotation.Qualifier("springSecurityFilterChain")
    jakarta.servlet.Filter securityFilter;


    private record Tenant(UUID tenantId,UUID actorId){}
    private Tenant newTenant() {
        var user=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "subject-"+UUID.randomUUID(),"CRM Worker"));
        var org=organizations.saveAndFlush(new OrganizationEntity(UUID.randomUUID(),
                "Demo LLP","Demo","KZ"));
        var workspace=workspaces.saveAndFlush(WorkspaceEntity.organization(UUID.randomUUID(),org.getId()));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org.getId(),
                user.getId(),OrganizationMembershipEntity.Role.OWNER));
        jdbc.update("UPDATE iam_workspace SET status='ACTIVE' WHERE id=?",workspace.getId());
        keys.provision(workspace.getId());
        return new Tenant(workspace.getId(),user.getId());
    }

    @Test void manualOrderContactRequiresExplicitCreateAndPiiGrantsAndExactCustomer(){
        var t=newTenant();var foreign=newTenant();
        var actor=verified(t.actorId());var other=verified(foreign.actorId());
        var customer=secureCommands.createCompany(actor,t.tenantId(),"Manual order customer",null);
        var unrelated=secureCommands.createCompany(actor,t.tenantId(),"Other customer",null);
        var contact=secureCommands.addContact(actor,t.tenantId(),customer.id(),"Order contact","order@example.kz",null);
        var noEmail=secureCommands.addContact(actor,t.tenantId(),customer.id(),"No email",null,"+77000000001");
        var external=secureCommands.createCompany(other,foreign.tenantId(),"Foreign customer",null);
        var externalContact=secureCommands.addContact(other,foreign.tenantId(),external.id(),"Foreign contact","foreign@example.kz",null);
        assertThatThrownBy(()->secureQueries.manualOrderContact(actor,t.tenantId(),customer.id(),contact.id()))
            .isInstanceOf(SecurityException.class);
        var role=roles.createRole(actor,t.tenantId(),"MANUAL_ORDER","Manual order");
        roles.grant(actor,t.tenantId(),role.id(),DomainPermission.SALES_ORDER_CREATE);
        roles.grant(actor,t.tenantId(),role.id(),DomainPermission.CRM_WRITE);
        roles.assignOwnWorkingRole(actor,t.tenantId(),role.id());
        roles.enable(actor,t.tenantId());
        assertThatThrownBy(()->secureQueries.manualOrderContact(actor,t.tenantId(),customer.id(),contact.id()))
            .isInstanceOf(SecurityException.class);
        roles.grant(actor,t.tenantId(),role.id(),DomainPermission.CRM_PII_READ);
        assertThat(secureQueries.manualOrderContact(actor,t.tenantId(),customer.id(),contact.id()).email()).isEqualTo("order@example.kz");
        assertThatThrownBy(()->secureQueries.manualOrderContact(actor,t.tenantId(),unrelated.id(),contact.id()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->secureQueries.manualOrderContact(actor,t.tenantId(),customer.id(),externalContact.id()))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->secureQueries.manualOrderContact(actor,foreign.tenantId(),external.id(),externalContact.id()))
            .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureQueries.manualOrderContact(actor,t.tenantId(),customer.id(),noEmail.id()))
            .isInstanceOf(IllegalArgumentException.class);
        secureCommands.archiveContact(actor,t.tenantId(),contact.id(),contact.rowVersion());
        assertThatThrownBy(()->secureQueries.manualOrderContact(actor,t.tenantId(),customer.id(),contact.id()))
            .isInstanceOf(IllegalArgumentException.class);
        roles.revoke(actor,t.tenantId(),role.id(),DomainPermission.SALES_ORDER_CREATE);
        assertThatThrownBy(()->secureQueries.manualOrderContact(actor,t.tenantId(),customer.id(),noEmail.id()))
            .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.sales_order WHERE tenant_id=?",Integer.class,t.tenantId())).isZero();
    }

    @Test void tenantIsoR1CustomersContactsJPAFiltersCountsAndAllPagesRemainScoped() {
        var a=newTenant();
        var b=newTenant();
        var aActor=verified(a.actorId());
        var bActor=verified(b.actorId());
        var a1=secureCommands.createCompany(aActor,a.tenantId(),"Shared Logistics",null);
        var a2=secureCommands.createCompany(aActor,a.tenantId(),"Shared Logistics",null);
        var b1=secureCommands.createCompany(bActor,b.tenantId(),"Shared Logistics",null);
        var b2=secureCommands.createPerson(bActor,b.tenantId(),"Private B",null);
        var contactA1=secureCommands.addContact(aActor,a.tenantId(),a1.id(),
                "Tenant A private","a-private@example.kz",null);
        var contactA2=secureCommands.addContact(aActor,a.tenantId(),a2.id(),
                "Tenant A second","a-second@example.kz",null);
        var contactB=secureCommands.addContact(bActor,b.tenantId(),b1.id(),
                "Tenant B private","b-private@example.kz",null);

        // Shared timestamps and identical company labels exercise the stable ID tie-break.
        var sharedTime=java.sql.Timestamp.from(Instant.parse("2026-01-02T03:04:05Z"));
        jdbc.update("UPDATE crm.customer SET created_at=? WHERE tenant_id=? AND id IN (?,?)",
                sharedTime,a.tenantId(),a1.id(),a2.id());
        jdbc.update("UPDATE crm.customer SET created_at=? WHERE tenant_id=? AND id IN (?,?)",
                sharedTime,b.tenantId(),b1.id(),b2.id());

        var filter=new CustomerSearch("COMPANY","ACTIVE",null,"Shared");
        var first=secureQueries.customers(aActor,a.tenantId(),filter,0,1);
        var second=secureQueries.customers(aActor,a.tenantId(),filter,1,1);
        var third=secureQueries.customers(aActor,a.tenantId(),filter,2,1);
        assertThat(first.getTotalElements()).isEqualTo(2);
        assertThat(second.getTotalElements()).isEqualTo(2);
        assertThat(third.getContent()).isEmpty();
        assertThat(java.util.List.of(first.getContent().getFirst().id(),
                        second.getContent().getFirst().id()))
                .containsExactlyInAnyOrder(a1.id(),a2.id()).doesNotContain(b1.id());
        assertThat(secureQueries.customers(aActor,a.tenantId(),
                new CustomerSearch("PERSON","ACTIVE",null,null),0,20)
                .getTotalElements()).isZero();
        assertThat(secureQueries.customers(bActor,b.tenantId(),filter,0,20)
                .getContent()).extracting(CustomerSummary::id).containsExactly(b1.id());

        assertThat(customerMetadata.findByTenantIdAndId(a.tenantId(),b1.id())).isEmpty();
        assertThat(customerMetadata.findByTenantIdAndId(b.tenantId(),a1.id())).isEmpty();
        assertThat(contactMetadata.findByTenantIdAndId(a.tenantId(),contactB.id())).isEmpty();
        assertThat(contactMetadata.findByTenantIdAndCustomerId(a.tenantId(),b1.id())).isEmpty();
        assertThat(contactMetadata.findByTenantIdAndCustomerId(a.tenantId(),a1.id()))
                .extracting(CrmContactEntity::getId).containsExactly(contactA1.id());
        assertThat(contactMetadata.findByTenantIdAndCustomerId(a.tenantId(),a2.id()))
                .extracting(CrmContactEntity::getId).containsExactly(contactA2.id());
        assertThat(secureQueries.contacts(aActor,a.tenantId(),
                new ContactSearch(b1.id(),"ACTIVE",null),0,10).getTotalElements()).isZero();
        assertThat(secureQueries.contacts(aActor,a.tenantId(),
                new ContactSearch(null,"ACTIVE",false),0,1).getTotalElements()).isEqualTo(2);
        assertThat(secureQueries.contacts(aActor,a.tenantId(),
                new ContactSearch(null,"ACTIVE",true),0,10).getTotalElements()).isZero();
        assertThat(secureQueries.contacts(aActor,a.tenantId(),
                new ContactSearch(a1.id(),"ACTIVE",null),0,10).getContent())
                .extracting(ContactSummary::id).containsExactly(contactA1.id());
        assertThatThrownBy(()->secureQueries.customers(aActor,b.tenantId(),filter,0,1))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureQueries.contacts(aActor,b.tenantId(),
                new ContactSearch(null,null,null),0,1))
                .isInstanceOf(SecurityException.class);
    }

    @Test void contactJpaMetadataIsTenantBoundAndHasNoPlaintextPiiFields() {
        var tenantA = newTenant();
        var tenantB = newTenant();
        var customerA = secureCommands.createPerson(verified(tenantA.actorId()),
                tenantA.tenantId(), "Customer A private", null);
        var customerB = secureCommands.createCompany(verified(tenantB.actorId()),
                tenantB.tenantId(), "Company B", null);
        var contactA = secureCommands.addContact(verified(tenantA.actorId()),
                tenantA.tenantId(), customerA.id(),
                "Sensitive Contact A", "secret-a@example.kz", "+77000000001");
        var contactB = secureCommands.addContact(verified(tenantB.actorId()),
                tenantB.tenantId(), customerB.id(),
                "Sensitive Contact B", "secret-b@example.kz", "+77000000002");

        var metadataA = contactMetadata.findByTenantIdAndId(tenantA.tenantId(), contactA.id());
        assertThat(metadataA).isPresent();
        assertThat(metadataA.orElseThrow().getTenantId()).isEqualTo(tenantA.tenantId());
        assertThat(metadataA.orElseThrow().getCustomerId()).isEqualTo(customerA.id());
        assertThat(metadataA.orElseThrow().getStatus()).isEqualTo(CrmContactEntity.Status.ACTIVE);
        assertThat(metadataA.orElseThrow().isPrimary()).isFalse();

        assertThat(contactMetadata.findByTenantIdAndId(tenantB.tenantId(), contactA.id()))
                .isEmpty();
        assertThat(contactMetadata.findByTenantIdAndId(tenantA.tenantId(), contactB.id()))
                .isEmpty();
        assertThat(contactMetadata.findById(
                new CrmContactKey(tenantB.tenantId(), contactA.id()))).isEmpty();
        assertThat(contactMetadata.findByTenantIdAndCustomerId(
                tenantA.tenantId(), customerB.id())).isEmpty();
        assertThat(contactMetadata.findByTenantIdAndCustomerId(
                tenantA.tenantId(), customerA.id()))
                .extracting(CrmContactEntity::getId).containsExactly(contactA.id());

        // Guard the entity mapping itself against accidental plaintext PII columns.
        var mappedFields = java.util.Arrays.stream(CrmContactEntity.class.getDeclaredFields())
                .map(java.lang.reflect.Field::getName).toList();
        assertThat(mappedFields).doesNotContain(
                "name", "email", "phone", "nameEnvelope", "emailEnvelope", "phoneEnvelope");
        assertThat(jdbc.queryForObject("""
                SELECT name_envelope FROM crm_pii.contact_secret
                WHERE tenant_id=? AND contact_id=?
                """,byte[].class,tenantA.tenantId(),contactA.id()))
                .isNotNull();
        assertThat(secureQueries.getContact(
                verified(tenantA.actorId()),tenantA.tenantId(),contactA.id()).email())
                .isEqualTo("secret-a@example.kz");
        assertThatThrownBy(() -> secureQueries.getContact(
                verified(tenantB.actorId()),tenantB.tenantId(),contactA.id()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void metadataJpaRepositoryUsesCompositeTenantKeyAndNeverExposesPersonSecret() {
        var one = newTenant();
        var two = newTenant();
        var person = secureCommands.createPerson(verified(one.actorId()), one.tenantId(),
                "Sensitive Person Name", null);
        var company = secureCommands.createCompany(verified(two.actorId()), two.tenantId(),
                "Independent Tenant LLC", null);

        // The same UUID must never resolve outside its tenant, even in the
        // persistence layer, and metadata must not contain decrypted PERSON names.
        var onePerson = customerMetadata.findByTenantIdAndId(one.tenantId(), person.id());
        assertThat(onePerson).isPresent();
        assertThat(onePerson.orElseThrow().getCustomerType())
                .isEqualTo(CrmCustomerEntity.Type.PERSON);
        assertThat(onePerson.orElseThrow().getOrganizationLabel()).isNull();
        assertThat(onePerson.orElseThrow().getTenantId()).isEqualTo(one.tenantId());
        assertThat(customerMetadata.findByTenantIdAndId(two.tenantId(), person.id()))
                .isEmpty();
        assertThat(customerMetadata.findByTenantIdAndId(one.tenantId(), company.id()))
                .isEmpty();
        assertThat(customerMetadata.findByTenantIdAndId(two.tenantId(), company.id()))
                .hasValueSatisfying(row -> {
                    assertThat(row.getOrganizationLabel()).isEqualTo("Independent Tenant LLC");
                    assertThat(row.getStatus()).isEqualTo(CrmCustomerEntity.Status.ACTIVE);
                });
        assertThat(customerMetadata.findById(new CrmCustomerKey(one.tenantId(), person.id())))
                .isPresent();
        assertThat(customerMetadata.findById(new CrmCustomerKey(two.tenantId(), person.id())))
                .isEmpty();
        assertThat(customerMetadata.findById(new CrmCustomerKey(one.tenantId(), company.id())))
                .isEmpty();
    }

    @Test void personAndContactSecretsStayEncryptedAndReloadAcrossInstance() {
        var tenant=newTenant();
        var customer=crm.createPerson(tenant.actorId(),tenant.tenantId(),
                "Иван Иванов","110000000");
        var contact=crm.addContact(tenant.actorId(),tenant.tenantId(),customer.id(),
                "Айгүл","aigul@example.kz","+77001234567");
        assertThat(crm.getCustomer(tenant.actorId(),tenant.tenantId(),customer.id()).name())
                .isEqualTo("Иван Иванов");
        var loaded=crm.getContact(tenant.actorId(),tenant.tenantId(),contact.id());
        assertThat(loaded.name()).isEqualTo("Айгүл");
        assertThat(loaded.email()).isEqualTo("aigul@example.kz");
        assertThat(loaded.phone()).isEqualTo("+77001234567");
        assertThat(customer.regionZoneId()).isEqualTo("11");
        assertThat(jdbc.queryForObject("""
            SELECT organization_label FROM crm.customer WHERE tenant_id=? AND id=?
            """,String.class,tenant.tenantId(),customer.id())).isNull();
        byte[] stored=jdbc.queryForObject("""
            SELECT email_envelope FROM crm_pii.contact_secret WHERE tenant_id=? AND contact_id=?
            """,byte[].class,tenant.tenantId(),contact.id());
        assertThat(new String(stored,java.nio.charset.StandardCharsets.UTF_8))
                .doesNotContain("aigul@example.kz");
    }

    @Test void organizationIsolationBlocksOtherTenantsEvenWithKnownIds() {
        var one=newTenant();
        var two=newTenant();
        var customer=crm.createPerson(one.actorId(),one.tenantId(),"Private Client",null);
        var contact=crm.addContact(one.actorId(),one.tenantId(),customer.id(),
                "Secret","secret@example.kz",null);
        assertThatThrownBy(()->crm.getCustomer(two.actorId(),two.tenantId(),customer.id()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->crm.getContact(two.actorId(),two.tenantId(),contact.id()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->crm.addContact(two.actorId(),two.tenantId(),customer.id(),
                "Wrong",null,null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->crm.getCustomer(one.actorId(),two.tenantId(),customer.id()))
                .isInstanceOf(SecurityException.class);
    }

    @Test void consentIsOptInAndRevocationWins() {
        var tenant=newTenant();
        var customer=crm.createCompany(tenant.actorId(),tenant.tenantId(),"Client LLP",null);
        var contact=crm.addContact(tenant.actorId(),tenant.tenantId(),customer.id(),
                "Person","p@example.kz",null);
        assertThat(crm.hasEmailConsent(tenant.actorId(),tenant.tenantId(),contact.id(),"MARKETING")).isFalse();
        crm.recordEmailConsent(tenant.actorId(),tenant.tenantId(),contact.id(),true,
                "MARKETING","v1","WEB_FORM");
        assertThat(crm.hasEmailConsent(tenant.actorId(),tenant.tenantId(),contact.id(),"MARKETING")).isTrue();
        crm.recordEmailConsent(tenant.actorId(),tenant.tenantId(),contact.id(),false,
                "MARKETING","v1","UNSUBSCRIBE");
        assertThat(crm.hasEmailConsent(tenant.actorId(),tenant.tenantId(),contact.id(),"MARKETING")).isFalse();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.email_consent_event WHERE tenant_id=? AND contact_id=?
            """,Integer.class,tenant.tenantId(),contact.id())).isEqualTo(2);
    }

    @Test void unprovisionedTenantCannotPersistPersonPlaintext() {
        var user=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "subject-"+UUID.randomUUID(),"Owner"));
        var org=organizations.saveAndFlush(new OrganizationEntity(UUID.randomUUID(),"NoKey LLP","NoKey","KZ"));
        var workspace=workspaces.saveAndFlush(WorkspaceEntity.organization(UUID.randomUUID(),org.getId()));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org.getId(),
                user.getId(),OrganizationMembershipEntity.Role.OWNER));
        jdbc.update("UPDATE iam_workspace SET status='ACTIVE' WHERE id=?",workspace.getId());
        assertThatThrownBy(()->crm.createPerson(user.getId(),workspace.getId(),"Must not persist",null))
                .isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.customer WHERE tenant_id=?
            """,Integer.class,workspace.getId())).isZero();
    }

    @Test void suspendedActorAndWorkspaceCannotReadOrWriteCrm() {
        var t=newTenant();
        var customer=crm.createCompany(t.actorId(),t.tenantId(),"Before suspension",null);
        jdbc.update("UPDATE iam_user_account SET status='SUSPENDED' WHERE id=?",t.actorId());
        assertThatThrownBy(()->crm.getCustomer(t.actorId(),t.tenantId(),customer.id()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->crm.createCompany(t.actorId(),t.tenantId(),"Blocked",null))
                .isInstanceOf(SecurityException.class);
        jdbc.update("UPDATE iam_user_account SET status='ACTIVE' WHERE id=?",t.actorId());
        jdbc.update("UPDATE iam_workspace SET status='SUSPENDED' WHERE id=?",t.tenantId());
        assertThatThrownBy(()->crm.getCustomer(t.actorId(),t.tenantId(),customer.id()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->crm.createCompany(t.actorId(),t.tenantId(),"Blocked",null))
                .isInstanceOf(SecurityException.class);
    }

    @Test void memberAndViewerCannotWriteCrmButMayRead() {
        var t=newTenant();
        var customer=crm.createCompany(t.actorId(),t.tenantId(),"Permission check",null);
        UUID organizationId=jdbc.queryForObject("""
            SELECT organization_id FROM iam_workspace WHERE id=?
            """,UUID.class,t.tenantId());
        var member=users.saveAndFlush(new UserAccountEntity(
                UUID.randomUUID(),"crm-member-"+UUID.randomUUID(),"Member"));
        var viewer=users.saveAndFlush(new UserAccountEntity(
                UUID.randomUUID(),"crm-viewer-"+UUID.randomUUID(),"Viewer"));
        memberships.saveAndFlush(new OrganizationMembershipEntity(
                UUID.randomUUID(),organizationId,member.getId(),OrganizationMembershipEntity.Role.MEMBER));
        memberships.saveAndFlush(new OrganizationMembershipEntity(
                UUID.randomUUID(),organizationId,viewer.getId(),OrganizationMembershipEntity.Role.VIEWER));
        assertThat(crm.getCustomer(member.getId(),t.tenantId(),customer.id()).id()).isEqualTo(customer.id());
        assertThat(crm.getCustomer(viewer.getId(),t.tenantId(),customer.id()).id()).isEqualTo(customer.id());
        var personal=crm.createPerson(t.actorId(),t.tenantId(),"Restricted Person",null);
        var contact=crm.addContact(t.actorId(),t.tenantId(),customer.id(),
                "Restricted Contact","private@example.kz",null);
        assertThatThrownBy(()->crm.getCustomer(member.getId(),t.tenantId(),personal.id()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->crm.getContact(viewer.getId(),t.tenantId(),contact.id()))
                .isInstanceOf(SecurityException.class);
        assertThat(crm.getCustomer(t.actorId(),t.tenantId(),personal.id()).name())
                .isEqualTo("Restricted Person");
        assertThatThrownBy(()->crm.createCompany(member.getId(),t.tenantId(),"Forbidden",null))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->crm.createCompany(viewer.getId(),t.tenantId(),"Forbidden",null))
                .isInstanceOf(SecurityException.class);
        jdbc.update("""
            UPDATE iam_org_membership SET status='SUSPENDED'
            WHERE organization_id=? AND user_id=?
            """,organizationId,member.getId());
        assertThatThrownBy(()->crm.getCustomer(member.getId(),t.tenantId(),customer.id()))
                .isInstanceOf(SecurityException.class);
    }


    private VerifiedActor verified(UUID id) {
        String subject=jdbc.queryForObject(
                "SELECT external_subject FROM public.iam_user_account WHERE id=?",
                String.class,id);
        org.springframework.security.oauth2.jwt.JwtDecoder decoder=token->
                org.springframework.security.oauth2.jwt.Jwt.withTokenValue(token)
                .header("alg","RS256").subject(subject).issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300)).build();
        return new OidcActorResolver(decoder,users).resolve("synthetic-only");
    }

    @Test void secureCrmFacadeRejectsUnverifiedActorsAndForeignTenants() {
        var a=newTenant();
        var b=newTenant();
        var trusted=verified(a.actorId());
        var company=secureCommands.createCompany(trusted,a.tenantId(),"Verified Company",null);
        assertThat(secureQueries.getCustomer(trusted,a.tenantId(),company.id()).id())
                .isEqualTo(company.id());
        var contact=secureCommands.addContact(trusted,a.tenantId(),company.id(),
                "Contact","contact@example.kz",null);
        assertThat(secureQueries.getContact(trusted,a.tenantId(),contact.id()).email())
                .isEqualTo("contact@example.kz");
        assertThatThrownBy(()->secureCommands.createCompany(null,a.tenantId(),"Blocked",null))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureQueries.getCustomer(null,a.tenantId(),company.id()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureQueries.getContact(trusted,b.tenantId(),contact.id()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureCommands.addContact(trusted,b.tenantId(),company.id(),
                "Blocked",null,null)).isInstanceOf(SecurityException.class);
    }

    @Test void crmCreateAndConsentEvidenceRollbackAsOneTransaction() {
        var t=newTenant();
        var tx=new TransactionTemplate(transactions);
        UUID customer=crm.createCompany(t.actorId(),t.tenantId(),"Existing",null).id();
        UUID contact=crm.addContact(t.actorId(),t.tenantId(),customer,
                "Consent Subject","consent@example.kz",null).id();
        assertThatThrownBy(()->tx.execute(s->{
            var created=secureCommands.createPerson(verified(t.actorId()),t.tenantId(),
                    "Should Roll Back",null);
            secureCommands.addContact(verified(t.actorId()),t.tenantId(),created.id(),
                    "Nested Secret","never@example.kz",null);
            secureCommands.recordEmailConsent(verified(t.actorId()),t.tenantId(),
                    contact,true,"MARKETING","v1","TEST");
            throw new IllegalStateException("synthetic failure before CRM commit");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer WHERE tenant_id=?
                """,Integer.class,t.tenantId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.contact WHERE tenant_id=?
                """,Integer.class,t.tenantId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.email_consent_event WHERE tenant_id=?
                """,Integer.class,t.tenantId())).isZero();
        assertThat(secureQueries.hasEmailConsent(verified(t.actorId()),
                t.tenantId(),contact,"MARKETING")).isFalse();
        var accepted=secureCommands.createPerson(verified(t.actorId()),t.tenantId(),
                "Accepted",null);
        assertThat(secureQueries.getCustomer(verified(t.actorId()),
                t.tenantId(),accepted.id()).name()).isEqualTo("Accepted");
    }


    @Test void postgresCrmPiiReadFencesConcurrentPermissionRevocation() throws Exception {
        try(var connection=dataSource.getConnection()) {
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                    .toLowerCase().contains("postgresql"));
        }
        var t=newTenant();
        UUID person=crm.createPerson(t.actorId(),t.tenantId(),"Private Person",null).id();
        var role=roles.createRole(verified(t.actorId()),t.tenantId(),
                "CRM_"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(),
                "CRM reader");
        roles.grant(verified(t.actorId()),t.tenantId(),role.id(),DomainPermission.CRM_READ);
        roles.grant(verified(t.actorId()),t.tenantId(),role.id(),DomainPermission.CRM_PII_READ);

        UUID orgId=jdbc.queryForObject(
                "SELECT organization_id FROM public.iam_workspace WHERE id=?",
                UUID.class,t.tenantId());
        var staff=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "crm-reader-"+UUID.randomUUID(),"CRM reader"));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),
                orgId,staff.getId(),OrganizationMembershipEntity.Role.MEMBER));
        roles.assign(verified(t.actorId()),t.tenantId(),staff.getId(),role.id());
        roles.enable(verified(t.actorId()),t.tenantId());
        var admitted=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var tx=new TransactionTemplate(transactions);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var reading=pool.submit(()->tx.execute(s->{
                assertThat(secureQueries.getCustomer(verified(staff.getId()),
                        t.tenantId(),person).name()).isEqualTo("Private Person");
                admitted.countDown();
                try {
                    if(!release.await(15,TimeUnit.SECONDS))
                        throw new IllegalStateException("Read release timeout");
                } catch(InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }
                return true;
            }));
            assertThat(admitted.await(10,TimeUnit.SECONDS)).isTrue();
            var revoke=pool.submit(()->{
                roles.revoke(verified(t.actorId()),t.tenantId(),role.id(),DomainPermission.CRM_PII_READ);
                return true;
            });
            try {
                assertThatThrownBy(()->revoke.get(300,TimeUnit.MILLISECONDS))
                        .isInstanceOf(TimeoutException.class);
            } finally {
                release.countDown();
            }
            assertThat(reading.get(20,TimeUnit.SECONDS)).isTrue();
            assertThat(revoke.get(20,TimeUnit.SECONDS)).isTrue();
        }
        assertThatThrownBy(()->secureQueries.getCustomer(verified(staff.getId()),
                t.tenantId(),person)).isInstanceOf(SecurityException.class);
    }

    @Test void invalidCrmInputNeverLeaksContactOrPersonPlaintext() {
        var t=newTenant();
        var company=crm.createCompany(t.actorId(),t.tenantId(),"Company",null);
        assertThatThrownBy(()->secureCommands.createPerson(
                verified(t.actorId()),t.tenantId(),"  ",null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->secureCommands.addContact(
                verified(t.actorId()),t.tenantId(),UUID.randomUUID(),
                "Orphan","secret@example.kz",null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->secureCommands.recordEmailConsent(
                verified(t.actorId()),t.tenantId(),UUID.randomUUID(),true,
                "MARKETING","v1","FORM")).isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.contact WHERE tenant_id=?
                """,Integer.class,t.tenantId())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm_pii.contact_secret WHERE tenant_id=?
                """,Integer.class,t.tenantId())).isZero();
        assertThat(secureQueries.getCustomer(verified(t.actorId()),t.tenantId(),
                company.id()).name()).isEqualTo("Company");
    }


    @Test void customerAndContactSearchAreBoundedTenantScopedAndPrivacyMinimized() {
        var t=newTenant();
        var other=newTenant();
        var person=secureCommands.createPerson(verified(t.actorId()),t.tenantId(),
                "Private Person",null);
        var company=secureCommands.createCompany(verified(t.actorId()),t.tenantId(),
                "North Logistics LLP",null);
        secureCommands.createCompany(verified(other.actorId()),other.tenantId(),
                "Foreign Logistics",null);
        var contact=secureCommands.addContact(verified(t.actorId()),t.tenantId(),
                company.id(),"Private Contact","internal@example.kz","+77001234567");
        var contactTwo=secureCommands.addContact(verified(t.actorId()),t.tenantId(),
                person.id(),"Person Contact","person@example.kz",null);
        var actor=verified(t.actorId());
        var first=secureQueries.customers(actor,t.tenantId(),null,0,1);
        assertThat(first.getTotalElements()).isEqualTo(2);
        assertThat(first.getContent()).hasSize(1);
        var second=secureQueries.customers(actor,t.tenantId(),null,1,1);
        assertThat(second.getContent()).hasSize(1);
        assertThat(first.getContent().getFirst().id())
                .isNotEqualTo(second.getContent().getFirst().id());
        // CORE-CRM-02: independent database set/count oracle, not service-derived totals.
        var expectedCustomerIds=jdbc.queryForList(
                "SELECT id FROM crm.customer WHERE tenant_id=? ORDER BY id",UUID.class,t.tenantId());
        assertThat(expectedCustomerIds).containsExactlyInAnyOrder(person.id(),company.id());
        assertThat(java.util.List.of(first.getContent().getFirst().id(),second.getContent().getFirst().id()))
                .containsExactlyInAnyOrderElementsOf(expectedCustomerIds);
        assertThat(first.getTotalElements()).isEqualTo(expectedCustomerIds.size());
        var people=secureQueries.customers(actor,t.tenantId(),
                new CustomerSearch("PERSON","ACTIVE",null,null),0,10);
        assertThat(people.getTotalElements()).isEqualTo(1);
        assertThat(people.getContent().getFirst().companyLabel()).isNull();
        assertThat(people.getContent().getFirst().id()).isEqualTo(person.id());
        var companies=secureQueries.customers(actor,t.tenantId(),
                new CustomerSearch("COMPANY",null,null,"logistics"),0,10);
        assertThat(companies.getContent()).hasSize(1);
        assertThat(companies.getContent().getFirst().id()).isEqualTo(company.id());
        assertThat(secureQueries.customers(actor,t.tenantId(),
                new CustomerSearch(null,null,"43",null),0,10).getTotalElements()).isZero();

        var contactList=secureQueries.contacts(actor,t.tenantId(),
                new ContactSearch(company.id(),"ACTIVE",null),0,10);
        assertThat(contactList.getTotalElements()).isEqualTo(1);
        assertThat(contactList.getContent().getFirst().id()).isEqualTo(contact.id());
        assertThat(contactList.getContent().getFirst().email()).isEqualTo("internal@example.kz");
        assertThat(secureQueries.contacts(actor,t.tenantId(),
                new ContactSearch(null,null,true),0,10).getTotalElements()).isZero();
        assertThat(secureQueries.contacts(actor,t.tenantId(),null,0,1).getTotalElements()).isEqualTo(2);
        var expectedContactIds=jdbc.queryForList(
                "SELECT id FROM crm.contact WHERE tenant_id=? ORDER BY id",UUID.class,t.tenantId());
        assertThat(expectedContactIds).containsExactlyInAnyOrder(contact.id(),contactTwo.id());
        var allContacts=secureQueries.contacts(actor,t.tenantId(),null,0,10);
        assertThat(allContacts.getTotalElements()).isEqualTo(expectedContactIds.size());
        assertThat(allContacts.getContent()).extracting(ContactSummary::id)
                .containsExactlyInAnyOrderElementsOf(expectedContactIds);
        assertThat(secureQueries.contacts(actor,t.tenantId(),
                new ContactSearch(person.id(),null,null),0,10)
                .getContent().getFirst().id()).isEqualTo(contactTwo.id());

        assertThatThrownBy(()->secureQueries.customers(null,t.tenantId(),null,0,10))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureQueries.contacts(null,t.tenantId(),null,0,10))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureQueries.customers(actor,other.tenantId(),null,0,10))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureQueries.contacts(actor,other.tenantId(),null,0,10))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureQueries.contacts(actor,t.tenantId(),null,0,101))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->secureQueries.customers(actor,t.tenantId(),null,-1,10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new CustomerSearch("UNKNOWN",null,null,null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new ContactSearch(null,"UNKNOWN",null))
                .isInstanceOf(IllegalArgumentException.class);

        UUID organizationId=jdbc.queryForObject("""
                SELECT organization_id FROM public.iam_workspace WHERE id=?
                """,UUID.class,t.tenantId());
        var viewer=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "crm-search-viewer-"+UUID.randomUUID(),"Viewer"));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),
                organizationId,viewer.getId(),OrganizationMembershipEntity.Role.VIEWER));
        var viewerActor=verified(viewer.getId());
        assertThat(secureQueries.customers(viewerActor,t.tenantId(),null,0,10).getTotalElements())
                .isEqualTo(2);
        assertThatThrownBy(()->secureQueries.contacts(viewerActor,t.tenantId(),null,0,10))
                .isInstanceOf(SecurityException.class);
    }

    @Test void consentRequestKeyIsIdempotentAndRejectsConflictingPayload() {
        var t=newTenant();
        var other=newTenant();
        var actor=verified(t.actorId());
        var customer=secureCommands.createCompany(actor,t.tenantId(),"Consent Customer",null);
        var contact=secureCommands.addContact(actor,t.tenantId(),customer.id(),
                "Consent","consent@example.kz",null);
        var another=secureCommands.addContact(actor,t.tenantId(),customer.id(),
                "Other","other@example.kz",null);
        var foreignCustomer=secureCommands.createCompany(verified(other.actorId()),
                other.tenantId(),"Other Tenant",null);
        var foreignContact=secureCommands.addContact(verified(other.actorId()),other.tenantId(),
                foreignCustomer.id(),"Foreign","foreign@example.kz",null);
        String request="consent-"+UUID.randomUUID();
        UUID first=secureCommands.recordEmailConsentOnce(actor,t.tenantId(),
                contact.id(),true,"MARKETING","v1","WEB_FORM",request);
        assertThat(secureCommands.recordEmailConsentOnce(actor,t.tenantId(),
                contact.id(),true,"MARKETING","v1","WEB_FORM",request)).isEqualTo(first);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.email_consent_event
                WHERE tenant_id=? AND request_key=?
                """,Integer.class,t.tenantId(),request)).isEqualTo(1);
        assertThatThrownBy(()->secureCommands.recordEmailConsentOnce(actor,t.tenantId(),
                contact.id(),false,"MARKETING","v1","WEB_FORM",request))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->secureCommands.recordEmailConsentOnce(actor,t.tenantId(),
                another.id(),true,"MARKETING","v1","WEB_FORM",request))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->secureCommands.recordEmailConsentOnce(actor,t.tenantId(),
                foreignContact.id(),true,"MARKETING","v1","WEB_FORM","foreign-"+UUID.randomUUID()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->secureCommands.recordEmailConsentOnce(null,t.tenantId(),
                contact.id(),true,"MARKETING","v1","FORM","validkey001"))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureCommands.recordEmailConsentOnce(actor,t.tenantId(),
                contact.id(),true,"MARKETING","v1","WEB_FORM","bad"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact.id(),"MARKETING"))
                .isTrue();
        UUID revoke=secureCommands.recordEmailConsentOnce(actor,t.tenantId(),
                contact.id(),false,"MARKETING","v1","UNSUBSCRIBE","revoke-"+UUID.randomUUID());
        assertThat(revoke).isNotEqualTo(first);
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact.id(),"MARKETING"))
                .isFalse();
        // A previously valid request key is not an authorization capability.
        jdbc.update("UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=?",
                t.actorId());
        assertThatThrownBy(()->secureCommands.recordEmailConsentOnce(actor,t.tenantId(),
                contact.id(),true,"MARKETING","v1","WEB_FORM",request))
                .isInstanceOf(SecurityException.class);
    }

    @Test void postgresConcurrentConsentSubmissionCreatesExactlyOneEvent() throws Exception {
        try(var connection=dataSource.getConnection()){
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                    .toLowerCase().contains("postgresql"));
        }
        var t=newTenant();
        var actor=verified(t.actorId());
        var customer=secureCommands.createCompany(actor,t.tenantId(),"Concurrent Consent",null);
        var contact=secureCommands.addContact(actor,t.tenantId(),customer.id(),
                "Contact","a@example.kz",null);
        var ready=new CountDownLatch(1);
        String key="concurrent-"+UUID.randomUUID();
        try(var executor=Executors.newFixedThreadPool(6)){
            List<Future<UUID>> results=new ArrayList<>();
            for(int i=0;i<12;i++) {
                results.add(executor.submit(()->{
                    if(!ready.await(10,TimeUnit.SECONDS))throw new IllegalStateException("Start");
                    return secureCommands.recordEmailConsentOnce(actor,t.tenantId(),
                            contact.id(),true,"MARKETING","v1","WEB_FORM",key);
                }));
            }
            ready.countDown();
            UUID expected=results.getFirst().get(30,TimeUnit.SECONDS);
            for(Future<UUID> result:results)assertThat(result.get(30,TimeUnit.SECONDS))
                    .isEqualTo(expected);
        }
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.email_consent_event
                WHERE tenant_id=? AND request_key=?
                """,Integer.class,t.tenantId(),key)).isEqualTo(1);
    }


    @Test void consentKeyDoesNotSurviveRollbackAndCanBeRetried() {
        var t=newTenant();
        var actor=verified(t.actorId());
        var company=secureCommands.createCompany(actor,t.tenantId(),"Rollback consent",null);
        var contact=secureCommands.addContact(actor,t.tenantId(),company.id(),
                "Consent user",null,null);
        String key="rollback-"+UUID.randomUUID();
        var tx=new TransactionTemplate(transactions);
        assertThatThrownBy(()->tx.execute(status->{
            secureCommands.recordEmailConsentOnce(actor,t.tenantId(),contact.id(),
                    true,"MARKETING","v1","FORM",key);
            throw new IllegalStateException("injected before commit");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.email_consent_event WHERE tenant_id=? AND request_key=?
                """,Integer.class,t.tenantId(),key)).isZero();
        UUID replay=secureCommands.recordEmailConsentOnce(actor,t.tenantId(),contact.id(),
                true,"MARKETING","v1","FORM",key);
        assertThat(secureCommands.recordEmailConsentOnce(actor,t.tenantId(),contact.id(),
                true,"MARKETING","v1","FORM",key)).isEqualTo(replay);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.email_consent_event WHERE tenant_id=? AND request_key=?
                """,Integer.class,t.tenantId(),key)).isEqualTo(1);
    }

    @Test void customerNameFilterEscapesSqlWildcardsAsLiteralText() {
        var t=newTenant();
        var actor=verified(t.actorId());
        secureCommands.createCompany(actor,t.tenantId(),"Company_100%",null);
        secureCommands.createCompany(actor,t.tenantId(),"CompanyX1000",null);
        assertThat(secureQueries.customers(actor,t.tenantId(),
                new CustomerSearch("COMPANY",null,null,"_100%"),0,10)
                .getTotalElements()).isEqualTo(1);
        assertThat(secureQueries.customers(actor,t.tenantId(),
                new CustomerSearch("COMPANY",null,null,"\\\\"),
                0,10).getTotalElements()).isZero();
        assertThat(secureQueries.customers(actor,t.tenantId(),
                new CustomerSearch("COMPANY",null,null,"company"),0,1)
                .getTotalElements()).isEqualTo(2);
    }

    @Test void contactCiphertextSwapFailsClosedUnderPerRecordAad() {
        var t=newTenant();
        var actor=verified(t.actorId());
        var company=secureCommands.createCompany(actor,t.tenantId(),"AAD test",null);
        var first=secureCommands.addContact(actor,t.tenantId(),company.id(),
                "First secret","first@example.kz",null);
        var second=secureCommands.addContact(actor,t.tenantId(),company.id(),
                "Second secret","second@example.kz",null);
        byte[] stolen=jdbc.queryForObject("""
                SELECT email_envelope FROM crm_pii.contact_secret WHERE tenant_id=? AND contact_id=?
                """,byte[].class,t.tenantId(),first.id());
        jdbc.update("""
                UPDATE crm_pii.contact_secret SET email_envelope=? WHERE tenant_id=? AND contact_id=?
                """,stolen,t.tenantId(),second.id());
        assertThatThrownBy(()->secureQueries.getContact(actor,t.tenantId(),second.id()))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->secureQueries.contacts(actor,t.tenantId(),null,0,10))
                .isInstanceOf(RuntimeException.class);
    }

    @Test void postgresConsentEvidenceRejectsDirectSqlUpdateAndDelete() throws Exception {
        try(var connection=dataSource.getConnection()){
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                    .toLowerCase().contains("postgresql"));
        }
        var t=newTenant();
        var actor=verified(t.actorId());
        var company=secureCommands.createCompany(actor,t.tenantId(),"Audit history",null);
        var contact=secureCommands.addContact(actor,t.tenantId(),company.id(),
                "Audit",null,null);
        UUID event=secureCommands.recordEmailConsentOnce(actor,t.tenantId(),
                contact.id(),true,"MARKETING","v1","FORM","immutable-"+UUID.randomUUID());
        assertThatThrownBy(()->jdbc.update("""
                UPDATE crm.email_consent_event SET granted=FALSE WHERE tenant_id=? AND id=?
                """,t.tenantId(),event)).isInstanceOf(Exception.class)
                .hasMessageContaining("immutable");
        assertThatThrownBy(()->jdbc.update("""
                DELETE FROM crm.email_consent_event WHERE tenant_id=? AND id=?
                """,t.tenantId(),event)).isInstanceOf(Exception.class)
                .hasMessageContaining("immutable");
        assertThat(jdbc.queryForObject("""
                SELECT granted FROM crm.email_consent_event WHERE tenant_id=? AND id=?
                """,Boolean.class,t.tenantId(),event)).isTrue();
    }

    // Use the application's configured MVC message converter, not a separately
    // configured test mapper. This is service + serialization evidence, NOT
    // authenticated HTTP or a claim of full OpenAPI parity.
    @SuppressWarnings("unchecked")
    private java.util.Map<String,Object> r81MvcJson(Object response) throws Exception {
        var media=org.springframework.http.MediaType.APPLICATION_JSON;
        var adapter=webContext.getBean(
                org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter.class);
        var converter=(org.springframework.http.converter.HttpMessageConverter<Object>)
                adapter.getMessageConverters().stream()
                    .filter(c->c.canWrite(response.getClass(),media))
                    .findFirst().orElseThrow();
        var output=new org.springframework.mock.http.MockHttpOutputMessage();
        converter.write(response,media,output);
        return com.jayway.jsonpath.JsonPath.parse(output.getBodyAsString(
                java.nio.charset.StandardCharsets.UTF_8)).read("$");
    }

    // Both shapes are possible until actual MVC configuration is qualified.
    // Report only field names and wire shape; never print bodies or PII.
    private void r81ObserveNullProjection(String operation,String field,java.util.Map<?,?> body) {
        assertThat(body.get(field)).as(operation+" "+field+" must not expose a value").isNull();
        System.out.printf("R81_WIRE_SHAPE operation=%s field=%s shape=%s%n",
                operation,field,body.containsKey(field)?"EXPLICIT_NULL":"OMITTED");
    }

    @Test void r81MvcMutationRedactionAndOpenEndedContractProjection() throws Exception {
        var t=newTenant();
        var actor=verified(t.actorId());
        var person=secureCommands.createPerson(actor,t.tenantId(),"R81 private person",null);
        var changedPerson=secureCommands.updatePerson(actor,t.tenantId(),person.id(),
                "R81 changed person",null,person.rowVersion());
        for(var response:List.of(person,changedPerson)){
            var body=r81MvcJson(response);
            assertThat(body.get("id")).isEqualTo(person.id().toString());
            r81ObserveNullProjection(response==person?"crmCreatepersons":"crmUpdateperson","name",body);
            assertThat(((Number)body.get("rowVersion")).longValue()).isEqualTo(response.rowVersion());
        }
        assertThat(secureQueries.getCustomer(actor,t.tenantId(),person.id()).name())
                .isEqualTo("R81 changed person");
        var company=secureCommands.createCompany(actor,t.tenantId(),"R81 company",null);
        assertThat(r81MvcJson(company).get("name")).isEqualTo("R81 company");
        var personRead=r81MvcJson(secureQueries.getCustomer(actor,t.tenantId(),person.id()));
        assertThat(personRead.get("name")).isEqualTo("R81 changed person");
        var contact=secureCommands.addContact(actor,t.tenantId(),company.id(),
                "R81 private contact","r81-before@example.kz","+77001234567");
        var changedContact=secureCommands.updateContact(actor,t.tenantId(),contact.id(),
                "R81 changed contact","r81-after@example.kz","+77001234568",contact.rowVersion());
        for(var response:List.of(contact,changedContact)){
            var body=r81MvcJson(response);
            assertThat(body.get("id")).isEqualTo(contact.id().toString());
            for(String field:List.of("name","email","phone"))
                r81ObserveNullProjection(response==contact?"crmCreateContact":"crmUpdateContact",field,body);
            assertThat(((Number)body.get("rowVersion")).longValue()).isEqualTo(response.rowVersion());
        }
        assertThat(secureQueries.getContact(actor,t.tenantId(),contact.id()).email())
                .isEqualTo("r81-after@example.kz");

        var asOf=java.time.LocalDate.of(2026,12,11);
        var contract=contractService.create(actor,t.tenantId(),company.id(),"R81-OPEN",
                asOf.minusDays(1),null,asOf);
        var active=contractService.changeStatus(actor,t.tenantId(),contract.id(),
                CustomerContractEntity.Status.ACTIVE,contract.rowVersion(),asOf);
        for(var response:List.of(contract,active)){
            var body=r81MvcJson(response);
            assertThat(body.get("id")).isEqualTo(contract.id().toString());
            r81ObserveNullProjection(response==contract?"crmContractCreate":"crmContractChangeStatus","endsOn",body);
            assertThat(body.get("startsOn")).isEqualTo(asOf.minusDays(1).toString());
        }
        var list=r81MvcJson(CrmHttpPage.from(contractService.list(actor,t.tenantId(),
                company.id(),asOf,30,0,20)));
        assertThat(((Number)list.get("totalElements")).longValue()).isEqualTo(1L);
        var items=(java.util.List<?>)list.get("items");
        assertThat(items).hasSize(1);
        var row=(java.util.Map<?,?>)items.getFirst();
        assertThat(row.get("id")).isEqualTo(contract.id().toString());
        r81ObserveNullProjection("crmContractList","endsOn",row);
        assertThat(row.get("expiryIndicator")).isEqualTo("OPEN_ENDED");

        // Positive controls prevent a blanket omission policy from passing.
        var dated=contractService.create(actor,t.tenantId(),company.id(),"R81-DATED",
                asOf,asOf.plusDays(30),asOf);
        assertThat(r81MvcJson(dated).get("endsOn")).isEqualTo(asOf.plusDays(30).toString());
        assertThat(r81MvcJson(secureQueries.getContact(actor,t.tenantId(),contact.id())).get("name"))
                .isEqualTo("R81 changed contact");
    }

    @Test void uxR412bCurrentKatoRootsHaveUniquePrefixesAndCoverCrmEligibleCodes() {
        var roots=katoReference.regions();
        assertThat(roots).isNotEmpty();
        var prefixes=roots.stream().map(root->root.code().substring(0,2)).toList();
        assertThat(prefixes).doesNotHaveDuplicates();
        var eligible=jdbc.queryForList("""
            SELECT DISTINCT code FROM ref_kato_territory
            WHERE is_deleted=FALSE AND level_no<=3
            """,String.class);
        assertThat(eligible).isNotEmpty();
        assertThat(eligible.stream().map(code->code.substring(0,2)).distinct().toList())
                .containsOnlyElementsOf(prefixes);
    }

    @Test void uxR412bRegionZoneUsesKatoPrefixAndTenantScopedFilter() {
        var t=newTenant();
        var foreign=newTenant();
        String kato=jdbc.queryForObject("""
            SELECT code FROM ref_kato_territory
            WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1
            """,String.class);
        String zone=kato.substring(0,2);
        var actor=verified(t.actorId());
        var company=secureCommands.createCompany(actor,t.tenantId(),"Regional company",kato);
        var person=secureCommands.createPerson(actor,t.tenantId(),"Regional person",kato);
        secureCommands.createCompany(actor,t.tenantId(),"No region",null);
        secureCommands.createCompany(verified(foreign.actorId()),foreign.tenantId(),"Foreign region",kato);
        assertThat(company.regionZoneId()).isEqualTo(zone);
        assertThat(person.regionZoneId()).isEqualTo(zone);
        var filter=new CustomerSearch(null,null,zone,null);
        var result=secureQueries.customers(actor,t.tenantId(),filter,0,20);
        assertThat(result.getTotalElements()).isEqualTo(2);
        assertThat(result.getContent()).extracting(CustomerSummary::id)
                .containsExactlyInAnyOrder(company.id(),person.id());
        assertThat(jdbc.queryForList("""
            SELECT id FROM crm.customer WHERE tenant_id=? AND region_zone_id=?
            """,UUID.class,t.tenantId(),zone))
                .containsExactlyInAnyOrder(company.id(),person.id());
        assertThatThrownBy(()->secureQueries.customers(actor,foreign.tenantId(),filter,0,20))
                .isInstanceOf(SecurityException.class);
        var moved=secureCommands.updateCompany(actor,t.tenantId(),company.id(),"Regional company",null,company.rowVersion());
        assertThat(moved.regionZoneId()).isNull();
        var remaining=secureQueries.customers(actor,t.tenantId(),filter,0,20);
        assertThat(remaining.getTotalElements()).isEqualTo(1);
        assertThat(remaining.getContent()).extracting(CustomerSummary::id).containsExactly(person.id());
    }

    @Test void katoRejectsSubdistrictForCustomer() {
        var t=newTenant();
        assertThatThrownBy(()->crm.createCompany(t.actorId(),t.tenantId(),"Client","433243300"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void tenantIsoR12CategoriesAndContractsScopedPaginationAndCrossTenantFks() {
        var a=newTenant();
        var b=newTenant();
        var actorA=verified(a.actorId());
        var actorB=verified(b.actorId());
        var customerA=secureCommands.createCompany(actorA,a.tenantId(),"A client",null);
        var customerB=secureCommands.createCompany(actorB,b.tenantId(),"B client",null);
        var categoryA=categoryService.create(actorA,a.tenantId(),"WHOLESALE","Wholesale");
        var categoryB=categoryService.create(actorB,b.tenantId(),"WHOLESALE","Wholesale B");
        assertThatThrownBy(()->categoryService.create(actorA,a.tenantId(),"WHOLESALE","Duplicate"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        categoryService.assignPrimary(actorA,a.tenantId(),customerA.id(),categoryA.id());
        assertThat(customerMetadata.findByTenantIdAndId(a.tenantId(),customerA.id())
                .orElseThrow().getPrimaryCategoryId()).isEqualTo(categoryA.id());
        assertThat(categoryService.list(actorA,a.tenantId(),true,0,1).getTotalElements()).isEqualTo(1);
        assertThat(categoryService.list(actorB,b.tenantId(),true,0,1).getContent())
                .extracting(CrmCategoryService.Category::id).containsExactly(categoryB.id());
        assertThat(categoryMetadata.findByTenantIdAndId(a.tenantId(),categoryB.id())).isEmpty();
        assertThatThrownBy(()->categoryService.assignPrimary(actorA,a.tenantId(),customerA.id(),categoryB.id()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->categoryService.assignPrimary(actorA,a.tenantId(),customerB.id(),categoryA.id()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->categoryService.list(actorA,b.tenantId(),true,0,10))
                .isInstanceOf(SecurityException.class);

        var today=java.time.LocalDate.of(2026,11,22);
        var first=contractService.create(actorA,a.tenantId(),customerA.id(),"CN-01",
                today.minusDays(20),today.plusDays(10),today);
        var second=contractService.create(actorA,a.tenantId(),customerA.id(),"CN-02",
                today.minusDays(20),today.plusDays(60),today);
        assertThatThrownBy(()->contractService.create(actorA,a.tenantId(),customerA.id(),
                "CN-01",today,today.plusDays(2),today))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        var foreign=contractService.create(actorB,b.tenantId(),customerB.id(),"CN-01",
                today.minusDays(20),today.plusDays(3),today);
        assertThat(first.expiryIndicator()).isEqualTo(ContractExpiryPolicy.Indicator.DRAFT);
        first=contractService.changeStatus(actorA,a.tenantId(),first.id(),
                CustomerContractEntity.Status.ACTIVE,first.rowVersion(),today);
        assertThat(first.expiryIndicator()).isEqualTo(ContractExpiryPolicy.Indicator.EXPIRING_SOON);
        assertThat(contractService.get(actorA,a.tenantId(),first.id(),today.plusDays(11),30)
                .expiryIndicator()).isEqualTo(ContractExpiryPolicy.Indicator.EXPIRED);
        assertThat(contractService.list(actorA,a.tenantId(),customerA.id(),today,30,0,1)
                .getTotalElements()).isEqualTo(2);
        assertThat(contractService.list(actorA,a.tenantId(),customerA.id(),today,30,1,1)
                .getContent()).hasSize(1);
        assertThat(contractService.list(actorA,a.tenantId(),customerA.id(),today,30,2,1)
                .getContent()).isEmpty();
        assertThat(contractMetadata.findByTenantIdAndId(a.tenantId(),foreign.id())).isEmpty();
        assertThat(contractService.list(actorA,a.tenantId(),customerB.id(),today,30,0,10)
                .getTotalElements()).isZero();
        assertThatThrownBy(()->contractService.create(actorA,a.tenantId(),customerB.id(),
                "FORBIDDEN",today,today.plusDays(1),today)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->contractService.get(actorA,b.tenantId(),foreign.id(),today,30))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->contractService.changeDates(actorA,a.tenantId(),foreign.id(),
                today,today.plusDays(3),0,today)).isInstanceOf(IllegalArgumentException.class);

        // Neither service validation nor JPA can replace these database-level composite FKs.
        assertThatThrownBy(()->jdbc.update(
                "UPDATE crm.customer SET primary_category_id=? WHERE tenant_id=? AND id=?",
                categoryB.id(),a.tenantId(),customerA.id())).isInstanceOf(Exception.class);
        assertThatThrownBy(()->jdbc.update("""
                INSERT INTO crm.customer_contract(tenant_id,id,customer_id,contract_code,starts_on,
                  status,created_at,updated_at) VALUES (?,?,?,'ILLEGAL',?,'DRAFT',now(),now())
                """,a.tenantId(),UUID.randomUUID(),customerB.id(),today)).isInstanceOf(Exception.class);
    }

    @Test void crmR12LifecycleVersionAndDateEdgeCases() {
        var t=newTenant();
        var actor=verified(t.actorId());
        var customer=secureCommands.createCompany(actor,t.tenantId(),"Versioned",null);
        var cat=categoryService.create(actor,t.tenantId(),"ENTERPRISE","Enterprise");
        var originalCat=cat;
        assertThatThrownBy(()->categoryService.rename(actor,t.tenantId(),originalCat.id(),"Changed",99))
                .isInstanceOf(IllegalStateException.class);
        cat=categoryService.archive(actor,t.tenantId(),cat.id(),cat.rowVersion());
        var archivedCat=cat;
        assertThatThrownBy(()->categoryService.assignPrimary(actor,t.tenantId(),customer.id(),archivedCat.id()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(categoryService.list(actor,t.tenantId(),true,0,10).getTotalElements()).isZero();

        var today=java.time.LocalDate.of(2026,11,22);
        assertThatThrownBy(()->contractService.create(actor,t.tenantId(),customer.id(),
                "BAD-DATES",today,today.minusDays(1),today)).isInstanceOf(IllegalArgumentException.class);
        var contract=contractService.create(actor,t.tenantId(),customer.id(),"OPEN-01",
                today.plusDays(1),null,today);
        final var draftContract=contract;
        assertThatThrownBy(()->contractService.changeStatus(actor,t.tenantId(),draftContract.id(),
                CustomerContractEntity.Status.CLOSED,draftContract.rowVersion(),today))
                .isInstanceOf(IllegalStateException.class);
        contract=contractService.changeStatus(actor,t.tenantId(),contract.id(),
                CustomerContractEntity.Status.ACTIVE,contract.rowVersion(),today);
        assertThat(contract.expiryIndicator()).isEqualTo(ContractExpiryPolicy.Indicator.NOT_STARTED);
        assertThat(contractService.get(actor,t.tenantId(),contract.id(),today.plusDays(1),30)
                .expiryIndicator()).isEqualTo(ContractExpiryPolicy.Indicator.OPEN_ENDED);
        final var stale=contract;
        assertThatThrownBy(()->contractService.changeDates(actor,t.tenantId(),stale.id(),
                today,today,stale.rowVersion()-1,today)).isInstanceOf(IllegalStateException.class);
        contract=contractService.changeStatus(actor,t.tenantId(),contract.id(),
                CustomerContractEntity.Status.CLOSED,contract.rowVersion(),today);
        assertThat(contract.expiryIndicator()).isEqualTo(ContractExpiryPolicy.Indicator.CLOSED);
        final var terminal=contract;
        assertThatThrownBy(()->contractService.changeDates(actor,t.tenantId(),terminal.id(),
                today,today,terminal.rowVersion(),today)).isInstanceOf(IllegalStateException.class);
        assertThat(ContractExpiryPolicy.evaluate(CustomerContractEntity.Status.ACTIVE,
                today.minusDays(1),today,today,0))
                .isEqualTo(ContractExpiryPolicy.Indicator.EXPIRING_SOON);
    }


    @Test void crmR12ConcurrentSameVersionUpdatesOnlyOneCanCommit() throws Exception {
        var t=newTenant();
        var actor=verified(t.actorId());
        var customer=secureCommands.createCompany(actor,t.tenantId(),"Concurrent customer",null);
        var category=categoryService.create(actor,t.tenantId(),"CONCURRENT","Initial");
        var today=java.time.LocalDate.of(2026,11,22);
        var contract=contractService.create(actor,t.tenantId(),customer.id(),"CONCURRENT-01",
                today,today.plusDays(90),today);
        try (var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var gate=new CountDownLatch(1);
            List<Callable<Boolean>> writes=List.of(
                    () -> { gate.await(); try { categoryService.rename(actor,t.tenantId(),
                            category.id(),"Name A",category.rowVersion()); return true; }
                            catch (org.springframework.orm.ObjectOptimisticLockingFailureException
                                    | IllegalStateException ex) { return false; } },
                    () -> { gate.await(); try { categoryService.rename(actor,t.tenantId(),
                            category.id(),"Name B",category.rowVersion()); return true; }
                            catch (org.springframework.orm.ObjectOptimisticLockingFailureException
                                    | IllegalStateException ex) { return false; } });
            var f1=executor.submit(writes.get(0));
            var f2=executor.submit(writes.get(1));
            gate.countDown();
            int successes=(f1.get(30,TimeUnit.SECONDS) ? 1 : 0)
                    +(f2.get(30,TimeUnit.SECONDS) ? 1 : 0);
            assertThat(successes).isEqualTo(1);

            var statusGate=new CountDownLatch(1);
            var c1=executor.submit((Callable<Boolean>)() -> {
                statusGate.await();
                try { contractService.changeStatus(actor,t.tenantId(),contract.id(),
                        CustomerContractEntity.Status.ACTIVE,contract.rowVersion(),today); return true; }
                catch (org.springframework.orm.ObjectOptimisticLockingFailureException
                        | IllegalStateException ex) { return false; }
            });
            var c2=executor.submit((Callable<Boolean>)() -> {
                statusGate.await();
                try { contractService.changeStatus(actor,t.tenantId(),contract.id(),
                        CustomerContractEntity.Status.CANCELLED,contract.rowVersion(),today); return true; }
                catch (org.springframework.orm.ObjectOptimisticLockingFailureException
                        | IllegalStateException ex) { return false; }
            });
            statusGate.countDown();
            assertThat((c1.get(30,TimeUnit.SECONDS) ? 1 : 0)
                    +(c2.get(30,TimeUnit.SECONDS) ? 1 : 0)).isEqualTo(1);
        }
        assertThat(categoryService.get(actor,t.tenantId(),category.id()).rowVersion())
                .isEqualTo(category.rowVersion()+1);
        assertThat(contractService.get(actor,t.tenantId(),contract.id(),today,30).rowVersion())
                .isEqualTo(contract.rowVersion()+1);
    }


    @Test void crmR12VerifiedActorAndTenantPermissionsCannotBeBypassed() {
        var t=newTenant();
        var owner=verified(t.actorId());
        var customer=secureCommands.createCompany(owner,t.tenantId(),"RBAC customer",null);
        var category=categoryService.create(owner,t.tenantId(),"RBAC","Protected");
        var today=java.time.LocalDate.of(2026,11,22);
        var contract=contractService.create(owner,t.tenantId(),customer.id(),"RBAC-001",
                today,today.plusDays(60),today);
        UUID orgId=jdbc.queryForObject("SELECT organization_id FROM iam_workspace WHERE id=?",
                UUID.class,t.tenantId());
        var viewer=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "r12-viewer-"+UUID.randomUUID(),"Viewer"));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),orgId,
                viewer.getId(),OrganizationMembershipEntity.Role.VIEWER));
        var readOnlyActor=verified(viewer.getId());
        assertThat(categoryService.get(readOnlyActor,t.tenantId(),category.id()).id())
                .isEqualTo(category.id());
        assertThat(contractService.get(readOnlyActor,t.tenantId(),contract.id(),today,30).id())
                .isEqualTo(contract.id());
        assertThatThrownBy(()->categoryService.create(readOnlyActor,t.tenantId(),"X","X"))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->categoryService.assignPrimary(readOnlyActor,t.tenantId(),
                customer.id(),category.id())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->contractService.changeStatus(readOnlyActor,t.tenantId(),
                contract.id(),CustomerContractEntity.Status.ACTIVE,contract.rowVersion(),today))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->contractService.create(readOnlyActor,t.tenantId(),
                customer.id(),"DENIED",today,today,today)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->categoryService.get(null,t.tenantId(),category.id()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->contractService.list(null,t.tenantId(),null,today,30,0,10))
                .isInstanceOf(SecurityException.class);
    }


    @Test void crmR13CustomerLifecycleEncryptionAuditAndTenantIsolation() {
        var a=newTenant(); var b=newTenant();
        var actorA=verified(a.actorId()); var actorB=verified(b.actorId());
        var person=secureCommands.createPerson(actorA,a.tenantId(),"Original private name",null);
        var company=secureCommands.createCompany(actorA,a.tenantId(),"Original business",null);
        var foreign=secureCommands.createCompany(actorB,b.tenantId(),"Foreign business",null);
        long personV=customerMetadata.findByTenantIdAndId(a.tenantId(),person.id()).orElseThrow().getRowVersion();
        secureCommands.updatePerson(actorA,a.tenantId(),person.id(),"Revised private name",null,personV);
        assertThat(secureQueries.getCustomer(actorA,a.tenantId(),person.id()).name())
                .isEqualTo("Revised private name");
        byte[] stored=jdbc.queryForObject("""
          SELECT name_envelope FROM crm_pii.customer_secret WHERE tenant_id=? AND customer_id=?
          """,byte[].class,a.tenantId(),person.id());
        assertThat(new String(stored,java.nio.charset.StandardCharsets.UTF_8))
                .doesNotContain("Revised private name");
        long companyV=customerMetadata.findByTenantIdAndId(a.tenantId(),company.id()).orElseThrow().getRowVersion();
        secureCommands.updateCompany(actorA,a.tenantId(),company.id(),"Revised business",null,companyV);
        assertThat(secureQueries.getCustomer(actorA,a.tenantId(),company.id()).name())
                .isEqualTo("Revised business");
        var changes=crmHistory.customerHistory(actorA,a.tenantId(),company.id(),20);
        assertThat(changes).hasSize(1);
        assertThat(changes.getFirst().actorId()).isEqualTo(a.actorId());
        assertThat(changes.getFirst().action()).isEqualTo("METADATA_UPDATED");
        assertThat(crmHistory.customerHistory(actorA,a.tenantId(),foreign.id(),20)).isEmpty();
        assertThatThrownBy(()->secureCommands.updateCompany(actorA,a.tenantId(),foreign.id(),
                "No",null,0)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->secureCommands.updateCompany(actorA,b.tenantId(),foreign.id(),
                "No",null,0)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureCommands.updateCompany(actorA,a.tenantId(),company.id(),
                "Stale",null,companyV)).isInstanceOf(IllegalStateException.class);
        secureCommands.archiveCustomer(actorA,a.tenantId(),company.id(),companyV+1);
        assertThat(customerMetadata.findByTenantIdAndId(a.tenantId(),company.id()).orElseThrow()
                .getStatus()).isEqualTo(CrmCustomerEntity.Status.ARCHIVED);
        assertThat(crmHistory.customerHistory(actorA,a.tenantId(),company.id(),20))
                .extracting(CrmHistoryService.CustomerChange::action)
                .containsExactly("ARCHIVED","METADATA_UPDATED");
        assertThatThrownBy(()->secureCommands.updateCompany(actorA,a.tenantId(),company.id(),
                "No",null,companyV+2)).isInstanceOf(IllegalStateException.class);
    }

    @Test void crmR13ContractRenewalImmutableRevisionsAndArchiveGuard() {
        var a=newTenant(); var b=newTenant();
        var actor=verified(a.actorId()); var actorB=verified(b.actorId());
        var customer=secureCommands.createCompany(actor,a.tenantId(),"Term customer",null);
        var foreign=secureCommands.createCompany(actorB,b.tenantId(),"Foreign",null);
        var today=java.time.LocalDate.of(2026,11,22);
        var contract=contractService.create(actor,a.tenantId(),customer.id(),"RENEW-01",
                today,today.plusDays(30),today);
        assertThat(crmHistory.contractHistory(actor,a.tenantId(),contract.id(),20))
                .extracting(CrmHistoryService.ContractRevision::action)
                .containsExactly("CREATED");
        contract=contractService.changeStatus(actor,a.tenantId(),contract.id(),
                CustomerContractEntity.Status.ACTIVE,contract.rowVersion(),today);
        final var active=contract;
        assertThatThrownBy(()->contractService.renew(actor,a.tenantId(),active.id(),
                today.plusDays(25),active.rowVersion(),today))
                .isInstanceOf(IllegalStateException.class);
        contract=contractService.renew(actor,a.tenantId(),contract.id(),
                today.plusDays(90),contract.rowVersion(),today);
        assertThat(contract.endsOn()).isEqualTo(today.plusDays(90));
        assertThat(crmHistory.contractHistory(actor,a.tenantId(),contract.id(),20))
                .extracting(CrmHistoryService.ContractRevision::action)
                .containsExactly("RENEWED","STATUS_CHANGED","CREATED");
        var previous=crmHistory.contractHistory(actor,a.tenantId(),contract.id(),20).get(1);
        assertThat(previous.endsOn()).isEqualTo(today.plusDays(30));
        assertThat(crmHistory.contractHistory(actor,a.tenantId(),UUID.randomUUID(),20)).isEmpty();
        final var renewedContract=contract;
        assertThatThrownBy(()->crmHistory.contractHistory(actor,b.tenantId(),renewedContract.id(),20))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureCommands.archiveCustomer(actor,a.tenantId(),customer.id(),0))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->contractService.create(actor,a.tenantId(),foreign.id(),
                "CROSS",today,today.plusDays(3),today)).isInstanceOf(RuntimeException.class);
        var immutable=crmHistory.contractHistory(actor,a.tenantId(),contract.id(),20).getFirst();
        boolean postgres;
        try(var connection=dataSource.getConnection()) {
            postgres=connection.getMetaData().getDatabaseProductName()
                    .toLowerCase().contains("postgresql");
        } catch(java.sql.SQLException ex) {
            throw new IllegalStateException("Cannot identify database",ex);
        }
        if(postgres) {
            assertThatThrownBy(()->jdbc.update("""
              DELETE FROM crm.contract_revision WHERE tenant_id=? AND id=?
              """,a.tenantId(),immutable.id())).isInstanceOf(Exception.class);
            assertThatThrownBy(()->jdbc.update("""
              UPDATE crm.contract_revision SET action_code='CREATED' WHERE tenant_id=? AND id=?
              """,a.tenantId(),immutable.id())).isInstanceOf(Exception.class);
        }
    }


    @Test void crmR13CapturesLegacyContractBaselineBeforeFirstRenewal() {
        var t=newTenant();
        var actor=verified(t.actorId());
        var customer=secureCommands.createCompany(actor,t.tenantId(),"Legacy contract customer",null);
        var today=java.time.LocalDate.of(2026,11,22);
        UUID oldId=UUID.randomUUID();
        jdbc.update("""
          INSERT INTO crm.customer_contract(tenant_id,id,customer_id,contract_code,
            starts_on,ends_on,status,created_at,updated_at)
          VALUES (?,?,?,?,?,?,'ACTIVE',now(),now())
          """,t.tenantId(),oldId,customer.id(),"LEGACY-R12",
                today.minusDays(30),today.plusDays(15));
        assertThat(crmHistory.contractHistory(actor,t.tenantId(),oldId,10)).isEmpty();
        var renewed=contractService.renew(actor,t.tenantId(),oldId,
                today.plusDays(60),0,today);
        assertThat(renewed.rowVersion()).isEqualTo(1);
        var revisions=crmHistory.contractHistory(actor,t.tenantId(),oldId,10);
        assertThat(revisions).hasSize(2);
        assertThat(revisions).extracting(CrmHistoryService.ContractRevision::action)
                .containsExactly("RENEWED","BASELINE_CAPTURED");
        assertThat(revisions.get(1).endsOn()).isEqualTo(today.plusDays(15));
        assertThat(revisions.get(0).endsOn()).isEqualTo(today.plusDays(60));
        assertThat(revisions.get(1).revisionNo()).isEqualTo(0);
    }


    @Test void crmR13CannotActivateDraftAfterCustomerIsArchived() {
        var t=newTenant();
        var actor=verified(t.actorId());
        var client=secureCommands.createCompany(actor,t.tenantId(),"Draft owner",null);
        var today=java.time.LocalDate.of(2026,11,22);
        var draft=contractService.create(actor,t.tenantId(),client.id(),"DRAFT-ARCHIVE",
                today,today.plusDays(30),today);
        secureCommands.archiveCustomer(actor,t.tenantId(),client.id(),0);
        assertThatThrownBy(()->contractService.changeStatus(actor,t.tenantId(),draft.id(),
                CustomerContractEntity.Status.ACTIVE,draft.rowVersion(),today))
                .isInstanceOf(IllegalStateException.class);
        assertThat(contractService.get(actor,t.tenantId(),draft.id(),today,30).status())
                .isEqualTo(CustomerContractEntity.Status.DRAFT);
    }


    @Test void crmR14ContactCrudEncryptionTenantIsolationAndImmutableAudit() throws Exception {
        var a=newTenant(); var b=newTenant();
        var actorA=verified(a.actorId()); var actorB=verified(b.actorId());
        var customerA=secureCommands.createCompany(actorA,a.tenantId(),"R14 customer A",null);
        var customerB=secureCommands.createCompany(actorB,b.tenantId(),"R14 customer B",null);
        var ca=secureCommands.addContact(actorA,a.tenantId(),customerA.id(),
                "Old A","old@example.kz","+77001001010");
        var cb=secureCommands.addContact(actorB,b.tenantId(),customerB.id(),
                "Old B","b@example.kz","+77002002020");
        var updated=secureCommands.updateContact(actorA,a.tenantId(),ca.id(),
                "New A","new@example.kz",null,0);
        assertThat(updated.name()).isNull();
        assertThat(updated.email()).isNull();
        assertThat(secureQueries.getContact(actorA,a.tenantId(),ca.id()).name()).isEqualTo("New A");
        var envelope=jdbc.queryForObject("""
            SELECT name_envelope FROM crm_pii.contact_secret WHERE tenant_id=? AND contact_id=?
            """,byte[].class,a.tenantId(),ca.id());
        assertThat(new String(envelope,java.nio.charset.StandardCharsets.UTF_8))
                .doesNotContain("New A");
        assertThat(contactMetadata.findByTenantIdAndId(a.tenantId(),ca.id())
                .orElseThrow().getRowVersion()).isEqualTo(1);
        assertThat(crmHistory.contactHistory(actorA,a.tenantId(),ca.id(),10))
                .extracting(CrmHistoryService.ContactChange::action).containsExactly("UPDATED","CREATED");
        assertThat(crmHistory.contactHistory(actorA,a.tenantId(),cb.id(),10)).isEmpty();
        assertThatThrownBy(()->crmHistory.contactHistory(actorA,b.tenantId(),cb.id(),10))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureCommands.updateContact(actorA,a.tenantId(),cb.id(),
                "X",null,null,0)).isInstanceOfSatisfying(CrmNotFoundException.class,e->
                    assertThat(e.code()).isEqualTo(CrmNotFoundException.Code.CONTACT_NOT_FOUND));
        assertThatThrownBy(()->secureCommands.updateContact(actorA,b.tenantId(),cb.id(),
                "X",null,null,0)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureCommands.updateContact(actorA,a.tenantId(),ca.id(),
                "stale",null,null,0)).isInstanceOf(IllegalStateException.class);
        secureCommands.archiveContact(actorA,a.tenantId(),ca.id(),1);
        assertThat(contactMetadata.findByTenantIdAndId(a.tenantId(),ca.id())
                .orElseThrow().getStatus()).isEqualTo(CrmContactEntity.Status.ARCHIVED);
        assertThatThrownBy(()->secureQueries.getContact(actorA,a.tenantId(),ca.id()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->secureCommands.updateContact(actorA,a.tenantId(),ca.id(),
                "No",null,null,2)).isInstanceOf(IllegalStateException.class);
        secureCommands.restoreContact(actorA,a.tenantId(),ca.id(),2);
        assertThat(secureQueries.getContact(actorA,a.tenantId(),ca.id()).name()).isEqualTo("New A");
        assertThat(crmHistory.contactHistory(actorA,a.tenantId(),ca.id(),10))
                .extracting(CrmHistoryService.ContactChange::action)
                .containsExactly("RESTORED","ARCHIVED","UPDATED","CREATED");
        var change=crmHistory.contactHistory(actorA,a.tenantId(),ca.id(),10).getFirst();
        assertThat(change.actorId()).isEqualTo(a.actorId());
        boolean pg;
        try (var connection=dataSource.getConnection()) {
            pg=connection.getMetaData().getDatabaseProductName().toLowerCase().contains("postgresql");
        }
        if(pg) {
            assertThatThrownBy(()->jdbc.update("""
                DELETE FROM crm.contact_change_event WHERE tenant_id=? AND id=?
                """,a.tenantId(),change.id())).isInstanceOf(Exception.class);
        }
    }

    @Test void crmR14CustomerRestoreAndContactParentStatusGuard() {
        var t=newTenant(); var actor=verified(t.actorId());
        var customer=secureCommands.createCompany(actor,t.tenantId(),"Archived parent",null);
        var contact=secureCommands.addContact(actor,t.tenantId(),customer.id(),"Secret",null,null);
        secureCommands.archiveCustomer(actor,t.tenantId(),customer.id(),0);
        assertThatThrownBy(()->secureCommands.recordEmailConsentOnce(actor,t.tenantId(),
                contact.id(),true,"marketing","v1","R14","archivedcontact-r14"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->secureQueries.getContact(actor,t.tenantId(),contact.id()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->secureCommands.updateContact(actor,t.tenantId(),contact.id(),
                "No",null,null,0)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->secureCommands.restoreContact(actor,t.tenantId(),contact.id(),0))
                .isInstanceOf(IllegalStateException.class);
        secureCommands.restoreCustomer(actor,t.tenantId(),customer.id(),1);
        assertThat(secureQueries.getContact(actor,t.tenantId(),contact.id()).name())
                .isEqualTo("Secret");
        assertThat(crmHistory.customerHistory(actor,t.tenantId(),customer.id(),10))
                .extracting(CrmHistoryService.CustomerChange::action)
                .containsExactly("RESTORED","ARCHIVED");
        assertThatThrownBy(()->secureCommands.restoreCustomer(actor,t.tenantId(),customer.id(),1))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test void crmR14TwoWritersSameContactVersionExactlyOneCommits() throws Exception {
        var t=newTenant(); var actor=verified(t.actorId());
        var customer=secureCommands.createCompany(actor,t.tenantId(),"Concurrent contact",null);
        var contact=secureCommands.addContact(actor,t.tenantId(),customer.id(),"First",null,null);
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var gate=new CountDownLatch(1);
            Callable<Boolean> first=()->{
                gate.await();
                try { secureCommands.updateContact(actor,t.tenantId(),contact.id(),
                        "Winner A",null,null,0); return true; }
                catch(IllegalStateException ex) { return false; }
            };
            Callable<Boolean> second=()->{
                gate.await();
                try { secureCommands.updateContact(actor,t.tenantId(),contact.id(),
                        "Winner B",null,null,0); return true; }
                catch(IllegalStateException ex) { return false; }
            };
            var f1=executor.submit(first); var f2=executor.submit(second);
            gate.countDown();
            assertThat((f1.get(30,TimeUnit.SECONDS)?1:0)+(f2.get(30,TimeUnit.SECONDS)?1:0))
                    .isEqualTo(1);
        }
        assertThat(crmHistory.contactHistory(actor,t.tenantId(),contact.id(),10))
                .extracting(CrmHistoryService.ContactChange::action)
                .containsExactly("UPDATED","CREATED");
        assertThat(contactMetadata.findByTenantIdAndId(t.tenantId(),contact.id())
                .orElseThrow().getRowVersion()).isEqualTo(1);
    }


    @Test void urR32CrmWriterRevocationAndForeignTenantLeaveCustomerLedgerUnchanged() {
        var a=newTenant();
        var b=newTenant();
        UUID organization=jdbc.queryForObject("""
                SELECT organization_id FROM public.iam_workspace WHERE id=?
                """,UUID.class,a.tenantId());
        UUID employee=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "ur-r32-crm-"+UUID.randomUUID(),"Limited CRM worker")).getId();
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),
                organization,employee,OrganizationMembershipEntity.Role.MEMBER));
        var actor=verified(employee);
        int before=jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer WHERE tenant_id=?
                """,Integer.class,a.tenantId());
        assertThatThrownBy(()->secureCommands.createCompany(
                actor,a.tenantId(),"Missing grant",null)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureCommands.createCompany(
                actor,b.tenantId(),"Foreign tenant",null)).isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer WHERE tenant_id=?
                """,Integer.class,a.tenantId())).isEqualTo(before);
        var role=roles.createRole(verified(a.actorId()),a.tenantId(),
                "URCRM_"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(),
                "Qualified CRM writer");
        roles.grant(verified(a.actorId()),a.tenantId(),role.id(),DomainPermission.CRM_WRITE);
        roles.assign(verified(a.actorId()),a.tenantId(),employee,role.id());
        roles.enable(verified(a.actorId()),a.tenantId());
        assertThat(secureCommands.createCompany(actor,a.tenantId(),"Allowed company",null).id())
                .isNotNull();
        int admitted=jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer WHERE tenant_id=?
                """,Integer.class,a.tenantId());
        assertThat(admitted).isEqualTo(before+1);
        roles.revoke(verified(a.actorId()),a.tenantId(),role.id(),DomainPermission.CRM_WRITE);
        assertThatThrownBy(()->secureCommands.createCompany(
                actor,a.tenantId(),"Revoked writer",null)).isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer WHERE tenant_id=?
                """,Integer.class,a.tenantId())).isEqualTo(admitted);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.customer WHERE tenant_id=?
                """,Integer.class,b.tenantId())).isZero();
    }

    @Test void crmR14ReadOnlyRoleCannotUpdateArchiveOrRestoreContacts() {
        var t=newTenant(); var actor=verified(t.actorId());
        var customer=secureCommands.createCompany(actor,t.tenantId(),"Role bound",null);
        var contact=secureCommands.addContact(actor,t.tenantId(),customer.id(),"Private",null,null);
        UUID orgId=jdbc.queryForObject("""
            SELECT organization_id FROM iam_workspace WHERE id=?
            """,UUID.class,t.tenantId());
        var viewer=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "r14-viewer-"+UUID.randomUUID(),"Viewer"));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),orgId,
                viewer.getId(),OrganizationMembershipEntity.Role.VIEWER));
        var readonly=verified(viewer.getId());
        assertThat(secureQueries.contactStatus(readonly,t.tenantId(),contact.id()))
                .isEqualTo(CrmContactEntity.Status.ACTIVE);
        assertThatThrownBy(()->secureCommands.updateContact(readonly,t.tenantId(),contact.id(),
                "No",null,null,0)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureCommands.archiveContact(readonly,t.tenantId(),contact.id(),0))
                .isInstanceOf(SecurityException.class);
        secureCommands.archiveContact(actor,t.tenantId(),contact.id(),0);
        assertThat(secureQueries.contactStatus(readonly,t.tenantId(),contact.id()))
                .isEqualTo(CrmContactEntity.Status.ARCHIVED);
        assertThatThrownBy(()->secureCommands.restoreContact(readonly,t.tenantId(),contact.id(),1))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureQueries.contactStatus(null,t.tenantId(),contact.id()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureCommands.restoreContact(null,t.tenantId(),contact.id(),1))
                .isInstanceOf(SecurityException.class);
        assertThat(crmHistory.contactHistory(readonly,t.tenantId(),contact.id(),10))
                .extracting(CrmHistoryService.ContactChange::action).containsExactly("ARCHIVED","CREATED");
    }


    @Test void tcrud02WriteOnlyRoleCanMutateButCannotReceiveOrReadPii() {
        var t=newTenant();
        var owner=verified(t.actorId());
        var role=roles.createRole(verified(t.actorId()),t.tenantId(),
                "PII_"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(),
                "CRM write only");
        roles.grant(verified(t.actorId()),t.tenantId(),role.id(),DomainPermission.CRM_WRITE);
        UUID organization=jdbc.queryForObject("""
            SELECT organization_id FROM public.iam_workspace WHERE id=?
            """,UUID.class,t.tenantId());
        var writer=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "tcrud02-writer-"+UUID.randomUUID(),"CRM limited writer"));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),
                organization,writer.getId(),OrganizationMembershipEntity.Role.MEMBER));
        roles.assign(verified(t.actorId()),t.tenantId(),writer.getId(),role.id());
        roles.enable(verified(t.actorId()),t.tenantId());
        var actor=verified(writer.getId());

        var person=secureCommands.createPerson(actor,t.tenantId(),"Private create person",null);
        assertThat(person.name()).isNull();
        assertThat(person.id()).isNotNull();
        var revised=secureCommands.updatePerson(actor,t.tenantId(),person.id(),
                "Private revised person",null,0);
        assertThat(revised.name()).isNull();

        var company=secureCommands.createCompany(actor,t.tenantId(),"Public company",null);
        // COMPANY organization_label is not personal name data.
        assertThat(company.name()).isEqualTo("Public company");
        var contact=secureCommands.addContact(actor,t.tenantId(),company.id(),
                "Secret contact","secret-write@example.kz","+77001112233");
        assertThat(contact.id()).isNotNull();
        assertThat(contact.name()).isNull();
        assertThat(contact.email()).isNull();
        assertThat(contact.phone()).isNull();
        var changed=secureCommands.updateContact(actor,t.tenantId(),contact.id(),
                "Changed secret","changed-write@example.kz",null,0);
        assertThat(changed.name()).isNull();
        assertThat(changed.email()).isNull();
        assertThat(changed.phone()).isNull();

        assertThatThrownBy(()->secureQueries.getCustomer(actor,t.tenantId(),person.id()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureQueries.getContact(actor,t.tenantId(),contact.id()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureQueries.contacts(actor,t.tenantId(),null,0,10))
                .isInstanceOf(SecurityException.class);
        byte[] stored=jdbc.queryForObject("""
            SELECT name_envelope FROM crm_pii.contact_secret WHERE tenant_id=? AND contact_id=?
            """,byte[].class,t.tenantId(),contact.id());
        assertThat(new String(stored,java.nio.charset.StandardCharsets.UTF_8))
                .doesNotContain("Changed secret");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.contact_change_event
            WHERE tenant_id=? AND contact_id=?
            """,Integer.class,t.tenantId(),contact.id())).isEqualTo(2);
    }


    /** Same global actor, deliberately asymmetric grants in two tenant workspaces. */
    @Test void tcrud03MixedMembershipNeverCarriesCrmPiiOrWriteAcrossTenants() {
        var a=newTenant(); var b=newTenant();
        var ownerA=verified(a.actorId()); var ownerB=verified(b.actorId());
        var customerA=secureCommands.createCompany(ownerA,a.tenantId(),"Shared company",null);
        var customerB=secureCommands.createCompany(ownerB,b.tenantId(),"Shared company",null);
        var contactA=secureCommands.addContact(ownerA,a.tenantId(),customerA.id(),
                "Alpha","alpha@example.kz",null);
        var contactB=secureCommands.addContact(ownerB,b.tenantId(),customerB.id(),
                "Beta","beta@example.kz",null);
        var categoryA=categoryService.create(ownerA,a.tenantId(),"SHARED_CAT","A");
        var categoryB=categoryService.create(ownerB,b.tenantId(),"SHARED_CAT","B");
        var asOf=java.time.LocalDate.of(2026,11,22);
        var contractA=contractService.create(ownerA,a.tenantId(),customerA.id(),"SAME-01",
                asOf,asOf.plusDays(30),asOf);
        var contractB=contractService.create(ownerB,b.tenantId(),customerB.id(),"SAME-01",
                asOf,asOf.plusDays(30),asOf);

        UUID staff=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "tcrud03-staff-"+UUID.randomUUID(),"Multi tenant staff")).getId();
        UUID orgA=jdbc.queryForObject("SELECT organization_id FROM iam_workspace WHERE id=?",
                UUID.class,a.tenantId());
        UUID orgB=jdbc.queryForObject("SELECT organization_id FROM iam_workspace WHERE id=?",
                UUID.class,b.tenantId());
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),orgA,
                staff,OrganizationMembershipEntity.Role.MEMBER));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),orgB,
                staff,OrganizationMembershipEntity.Role.MEMBER));

        var roleA=roles.createRole(verified(a.actorId()),a.tenantId(),
                "STAFF_"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(),"A CRM");
        roles.grant(verified(a.actorId()),a.tenantId(),roleA.id(),DomainPermission.CRM_READ);
        roles.grant(verified(a.actorId()),a.tenantId(),roleA.id(),DomainPermission.CRM_PII_READ);
        roles.grant(verified(a.actorId()),a.tenantId(),roleA.id(),DomainPermission.CRM_WRITE);
        roles.assign(verified(a.actorId()),a.tenantId(),staff,roleA.id());
        roles.enable(verified(a.actorId()),a.tenantId());
        var roleB=roles.createRole(verified(b.actorId()),b.tenantId(),
                "STAFF_"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(),"B metadata");
        roles.grant(verified(b.actorId()),b.tenantId(),roleB.id(),DomainPermission.CRM_READ);
        roles.assign(verified(b.actorId()),b.tenantId(),staff,roleB.id());
        roles.enable(verified(b.actorId()),b.tenantId());

        var mixed=verified(staff);
        assertThat(secureQueries.getContact(mixed,a.tenantId(),contactA.id()).email())
                .isEqualTo("alpha@example.kz");
        var filter=new CustomerSearch("COMPANY","ACTIVE",null,"Shared company");
        assertThat(secureQueries.customers(mixed,a.tenantId(),filter,0,20).getContent())
                .extracting(CustomerSummary::id).contains(customerA.id()).doesNotContain(customerB.id());
        assertThat(secureQueries.customers(mixed,b.tenantId(),filter,0,20).getContent())
                .extracting(CustomerSummary::id).contains(customerB.id()).doesNotContain(customerA.id());
        assertThat(categoryService.get(mixed,a.tenantId(),categoryA.id()).id()).isEqualTo(categoryA.id());
        assertThat(categoryService.get(mixed,b.tenantId(),categoryB.id()).id()).isEqualTo(categoryB.id());
        assertThat(contractService.get(mixed,a.tenantId(),contractA.id(),asOf,30).id())
                .isEqualTo(contractA.id());
        assertThat(contractService.get(mixed,b.tenantId(),contractB.id(),asOf,30).id())
                .isEqualTo(contractB.id());
        assertThatThrownBy(()->secureQueries.getContact(mixed,b.tenantId(),contactB.id()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureQueries.contacts(mixed,b.tenantId(),null,0,10))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureCommands.updateCompany(mixed,b.tenantId(),customerB.id(),
                "Forbidden",null,0)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->categoryService.assignPrimary(mixed,b.tenantId(),
                customerB.id(),categoryB.id())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->contractService.changeDates(mixed,b.tenantId(),contractB.id(),
                asOf,asOf.plusDays(60),contractB.rowVersion(),asOf))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->secureCommands.archiveContact(mixed,a.tenantId(),contactB.id(),0))
                .isInstanceOfSatisfying(CrmNotFoundException.class,e->
                    assertThat(e.code()).isEqualTo(CrmNotFoundException.Code.CONTACT_NOT_FOUND));
        assertThat(crmHistory.contactHistory(mixed,a.tenantId(),contactB.id(),10)).isEmpty();
        assertThatThrownBy(()->secureQueries.contactStatus(mixed,a.tenantId(),contactB.id()))
                .isInstanceOf(IllegalArgumentException.class);
    }


    @Test void crm01aTenantScopedCategoryCreatedWindowAndActiveContractExpiryFilters() {
        var a=newTenant();
        var b=newTenant();
        var actorA=verified(a.actorId());
        var actorB=verified(b.actorId());
        var asOf=java.time.LocalDate.of(2026,11,22);

        var soon=secureCommands.createCompany(actorA,a.tenantId(),"A expiring",null);
        var expired=secureCommands.createCompany(actorA,a.tenantId(),"A expired",null);
        var later=secureCommands.createCompany(actorA,a.tenantId(),"A later",null);
        var open=secureCommands.createCompany(actorA,a.tenantId(),"A open ended",null);
        var unclassified=secureCommands.createCompany(actorA,a.tenantId(),"A other category",null);
        var foreign=secureCommands.createCompany(actorB,b.tenantId(),"B expiring",null);
        var categoryA=categoryService.create(actorA,a.tenantId(),"SHARED","Tenant A category");
        var categoryB=categoryService.create(actorB,b.tenantId(),"SHARED","Tenant B category");
        for(var customer:java.util.List.of(soon,expired,later,open))
            categoryService.assignPrimary(actorA,a.tenantId(),customer.id(),categoryA.id());
        categoryService.assignPrimary(actorB,b.tenantId(),foreign.id(),categoryB.id());

        var soonContract=contractService.create(actorA,a.tenantId(),soon.id(),"A-SOON",
                asOf.minusDays(5),asOf.plusDays(7),asOf);
        contractService.changeStatus(actorA,a.tenantId(),soonContract.id(),
                CustomerContractEntity.Status.ACTIVE,soonContract.rowVersion(),asOf);
        var expiredContract=contractService.create(actorA,a.tenantId(),expired.id(),"A-OLD",
                asOf.minusDays(10),asOf.minusDays(1),asOf);
        contractService.changeStatus(actorA,a.tenantId(),expiredContract.id(),
                CustomerContractEntity.Status.ACTIVE,expiredContract.rowVersion(),asOf);
        var laterContract=contractService.create(actorA,a.tenantId(),later.id(),"A-LATER",
                asOf.minusDays(3),asOf.plusDays(60),asOf);
        contractService.changeStatus(actorA,a.tenantId(),laterContract.id(),
                CustomerContractEntity.Status.ACTIVE,laterContract.rowVersion(),asOf);
        var openContract=contractService.create(actorA,a.tenantId(),open.id(),"A-OPEN",
                asOf.minusDays(3),null,asOf);
        contractService.changeStatus(actorA,a.tenantId(),openContract.id(),
                CustomerContractEntity.Status.ACTIVE,openContract.rowVersion(),asOf);
        var otherContract=contractService.create(actorA,a.tenantId(),unclassified.id(),"A-OTHER",
                asOf.minusDays(2),asOf.plusDays(5),asOf);
        contractService.changeStatus(actorA,a.tenantId(),otherContract.id(),
                CustomerContractEntity.Status.ACTIVE,otherContract.rowVersion(),asOf);
        var foreignContract=contractService.create(actorB,b.tenantId(),foreign.id(),"B-SOON",
                asOf.minusDays(2),asOf.plusDays(7),asOf);
        contractService.changeStatus(actorB,b.tenantId(),foreignContract.id(),
                CustomerContractEntity.Status.ACTIVE,foreignContract.rowVersion(),asOf);

        var upcoming=new CustomerSearch("COMPANY","ACTIVE",null,null,
                "SHARED",null,null,asOf,7);
        var first=secureQueries.customers(actorA,a.tenantId(),upcoming,0,1);
        assertThat(first.getTotalElements()).isEqualTo(1);
        assertThat(first.getContent()).extracting(CustomerSummary::id)
                .containsExactly(soon.id()).doesNotContain(foreign.id());
        assertThat(secureQueries.customers(actorA,a.tenantId(),upcoming,1,1).getContent())
                .isEmpty();
        assertThat(secureQueries.customers(actorB,b.tenantId(),upcoming,0,10).getContent())
                .extracting(CustomerSummary::id).containsExactly(foreign.id());
        assertThat(secureQueries.customers(actorA,a.tenantId(),
                new CustomerSearch("COMPANY",null,null,null,"SHARED",
                        null,null,asOf,0),0,10).getTotalElements()).isZero();
        assertThat(secureQueries.customers(actorA,a.tenantId(),
                new CustomerSearch("COMPANY",null,null,null,"SHARED",
                        null,null,asOf,60),0,10).getContent())
                .extracting(CustomerSummary::id).containsExactlyInAnyOrder(soon.id(),later.id());
        assertThat(secureQueries.customers(actorA,a.tenantId(),
                new CustomerSearch(null,null,null,null,null,null,null,asOf,7),0,10)
                .getContent()).extracting(CustomerSummary::id)
                .containsExactlyInAnyOrder(soon.id(),unclassified.id());

        // CRM-01B — the exact same selected-tenant contract determines the card
        // indicator, and all contract counts are computed on one as-of date.
        var asOfFilter=new CustomerSearch(null,null,null,null,
                null,null,null,asOf,null);
        var projectionA=secureQueries.customers(actorA,a.tenantId(),asOfFilter,0,30)
                .getContent().stream().collect(java.util.stream.Collectors.toMap(
                        CustomerSummary::id,java.util.function.Function.identity()));
        var soonSummary=projectionA.get(soon.id());
        assertThat(soonSummary.categoryCode()).isEqualTo("SHARED");
        assertThat(soonSummary.contractExpiry().contractId()).isEqualTo(soonContract.id());
        assertThat(soonSummary.contractExpiry().daysRemaining()).isEqualTo(7L);
        assertThat(soonSummary.contractExpiry().indicator())
                .isEqualTo(CustomerContractExpiry.Indicator.CRITICAL);
        assertThat(soonSummary.contractExpiry().activeContractCount()).isEqualTo(1L);
        assertThat(soonSummary.contractExpiry().asOfDate()).isEqualTo(asOf);
        assertThat(projectionA.get(expired.id()).contractExpiry().indicator())
                .isEqualTo(CustomerContractExpiry.Indicator.EXPIRED);
        assertThat(projectionA.get(expired.id()).contractExpiry().daysRemaining())
                .isEqualTo(-1L);
        assertThat(projectionA.get(expired.id()).contractExpiry().expiredContractCount())
                .isEqualTo(1L);
        assertThat(projectionA.get(later.id()).contractExpiry().indicator())
                .isEqualTo(CustomerContractExpiry.Indicator.ACTIVE);
        assertThat(projectionA.get(open.id()).contractExpiry().indicator())
                .isEqualTo(CustomerContractExpiry.Indicator.OPEN_ENDED);
        assertThat(projectionA.get(open.id()).contractExpiry().daysRemaining()).isNull();
        assertThat(projectionA.get(unclassified.id()).categoryCode()).isNull();

        var secondExpired=contractService.create(actorA,a.tenantId(),soon.id(),
                "A-SECOND-EXPIRED",asOf.minusDays(10),asOf.minusDays(2),asOf);
        contractService.changeStatus(actorA,a.tenantId(),secondExpired.id(),
                CustomerContractEntity.Status.ACTIVE,secondExpired.rowVersion(),asOf);
        var afterExpired=secureQueries.customers(actorA,a.tenantId(),asOfFilter,0,30)
                .getContent().stream().filter(c->c.id().equals(soon.id()))
                .findFirst().orElseThrow().contractExpiry();
        assertThat(afterExpired.contractId()).isEqualTo(soonContract.id());
        assertThat(afterExpired.indicator()).isEqualTo(CustomerContractExpiry.Indicator.CRITICAL);
        assertThat(afterExpired.activeContractCount()).isEqualTo(1L);
        assertThat(afterExpired.expiredContractCount()).isEqualTo(1L);
        assertThat(secureQueries.customers(actorA,a.tenantId(),
                new CustomerSearch(null,null,null,null),0,1)
                .getContent().getFirst().contractExpiry()).isNull();
        assertThat(secureQueries.customers(actorB,b.tenantId(),asOfFilter,0,30)
                .getContent()).extracting(CustomerSummary::id).containsExactly(foreign.id());
        assertThat(secureQueries.customers(actorB,b.tenantId(),asOfFilter,0,30)
                .getContent().getFirst().contractExpiry().contractId())
                .isEqualTo(foreignContract.id());

        var same=java.sql.Timestamp.from(Instant.parse("2026-01-05T12:00:00Z"));
        jdbc.update("UPDATE crm.customer SET created_at=? WHERE tenant_id=? AND id=?",
                same,a.tenantId(),soon.id());
        jdbc.update("UPDATE crm.customer SET created_at=? WHERE tenant_id=? AND id=?",
                same,b.tenantId(),foreign.id());
        var timeFilter=new CustomerSearch(null,null,null,null,null,
                Instant.parse("2026-01-05T12:00:00Z"),
                Instant.parse("2026-01-05T12:00:01Z"),null,null);
        assertThat(secureQueries.customers(actorA,a.tenantId(),timeFilter,0,1)
                .getContent()).extracting(CustomerSummary::id).containsExactly(soon.id());
        assertThat(secureQueries.customers(actorB,b.tenantId(),timeFilter,0,1)
                .getContent()).extracting(CustomerSummary::id).containsExactly(foreign.id());
        assertThatThrownBy(()->new CustomerSearch(null,null,null,null,
                "SHARED",null,null,null,7)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new CustomerSearch(null,null,null,null,
                "bad code",null,null,null,null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new CustomerSearch(null,null,null,null,
                null,Instant.parse("2026-01-05T12:00:01Z"),
                Instant.parse("2026-01-05T12:00:00Z"),null,null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->secureQueries.customers(actorA,b.tenantId(),upcoming,0,1))
                .isInstanceOf(SecurityException.class);
    }

    @Test void postgresSfcPersonSameVersionWritesOneEncryptedWinner() throws Exception {
        assertSfcCustomerCas(true);
    }

    @Test void postgresSfcCompanySameVersionWritesOneMetadataWinner() throws Exception {
        assertSfcCustomerCas(false);
    }

    private void assertSfcCustomerCas(boolean person) throws Exception {
        try(var connection=dataSource.getConnection()) {
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName()
                    .contains("PostgreSQL"));
        }
        var a=newTenant(); var b=newTenant();
        var actor=verified(a.actorId()); var other=verified(b.actorId());
        String initial="Shared identity name";
        UUID id=(person?secureCommands.createPerson(actor,a.tenantId(),initial,null)
                :secureCommands.createCompany(actor,a.tenantId(),initial,null)).id();
        UUID same=(person?secureCommands.createPerson(actor,a.tenantId(),initial,null)
                :secureCommands.createCompany(actor,a.tenantId(),initial,null)).id();
        UUID foreign=(person?secureCommands.createPerson(other,b.tenantId(),initial,null)
                :secureCommands.createCompany(other,b.tenantId(),initial,null)).id();
        assertThat(java.util.Set.of(id,same,foreign)).hasSize(3);
        byte[] oldCipher=person?sfcPersonEnvelope(a.tenantId(),id):null;
        byte[] sameCipher=person?sfcPersonEnvelope(a.tenantId(),same):null;
        byte[] foreignCipher=person?sfcPersonEnvelope(b.tenantId(),foreign):null;
        var held=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var started=new CountDownLatch(1);
        var tx=new TransactionTemplate(transactions);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var winner=pool.submit(()->tx.execute(status->{
                if(person) secureCommands.updatePerson(actor,a.tenantId(),id,"Committed winner",null,0);
                else secureCommands.updateCompany(actor,a.tenantId(),id,"Committed winner",null,0);
                held.countDown();
                try {
                    if(!release.await(15,TimeUnit.SECONDS))
                        throw new IllegalStateException("Customer CAS barrier timeout");
                } catch(InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return true;
            }));
            try {
                assertThat(held.await(10,TimeUnit.SECONDS)).isTrue();
                var loser=pool.submit(()->{
                    started.countDown();
                    if(person) secureCommands.updatePerson(actor,a.tenantId(),id,"Rejected loser",null,0);
                    else secureCommands.updateCompany(actor,a.tenantId(),id,"Rejected loser",null,0);
                    return true;
                });
                assertThat(started.await(10,TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(()->loser.get(300,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                release.countDown();
                assertThat(winner.get(20,TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(()->loser.get(20,TimeUnit.SECONDS))
                        .isInstanceOf(java.util.concurrent.ExecutionException.class)
                        .hasCauseInstanceOf(IllegalStateException.class)
                        .hasRootCauseMessage("Customer not found, archived or stale");
            } finally {release.countDown();}
        }
        assertThat(secureQueries.getCustomer(actor,a.tenantId(),id).name()).isEqualTo("Committed winner");
        assertThat(secureQueries.getCustomer(actor,a.tenantId(),same).name()).isEqualTo(initial);
        assertThat(secureQueries.getCustomer(other,b.tenantId(),foreign).name()).isEqualTo(initial);
        assertThat(customerMetadata.findByTenantIdAndId(a.tenantId(),id).orElseThrow().getRowVersion()).isEqualTo(1);
        assertThat(customerMetadata.findByTenantIdAndId(a.tenantId(),same).orElseThrow().getRowVersion()).isZero();
        assertThat(customerMetadata.findByTenantIdAndId(b.tenantId(),foreign).orElseThrow().getRowVersion()).isZero();
        assertThat(crmHistory.customerHistory(actor,a.tenantId(),id,10)).singleElement().satisfies(event->{
            assertThat(event.action()).isEqualTo(person?"NAME_UPDATED":"METADATA_UPDATED");
            assertThat(event.previousVersion()).isEqualTo(0L);
            assertThat(event.newVersion()).isEqualTo(1);
        });
        assertThat(crmHistory.customerHistory(actor,a.tenantId(),same,10)).isEmpty();
        assertThat(crmHistory.customerHistory(other,b.tenantId(),foreign,10)).isEmpty();
        if(person) {
            byte[] encrypted=sfcPersonEnvelope(a.tenantId(),id);
            assertThat(encrypted).isNotEqualTo(oldCipher);
            assertThat(new String(encrypted,java.nio.charset.StandardCharsets.UTF_8))
                    .doesNotContain("Committed winner","Rejected loser",initial);
            assertThat(sfcPersonEnvelope(a.tenantId(),same)).containsExactly(sameCipher);
            assertThat(sfcPersonEnvelope(b.tenantId(),foreign)).containsExactly(foreignCipher);
            assertThat(jdbc.queryForObject("""
                    SELECT row_version FROM crm_pii.customer_secret WHERE tenant_id=? AND customer_id=?
                    """,Long.class,a.tenantId(),id)).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                    SELECT organization_label FROM crm.customer WHERE tenant_id=? AND id=?
                    """,String.class,a.tenantId(),id)).isNull();
        }
        assertThat(secureQueries.customers(actor,a.tenantId(),
                new CustomerSearch(person?"PERSON":"COMPANY","ACTIVE",null,null),0,10)
                .getContent()).extracting(CustomerSummary::id).containsExactlyInAnyOrder(id,same);
        assertThat(secureQueries.customers(other,b.tenantId(),null,0,10)
                .getContent()).extracting(CustomerSummary::id).containsExactly(foreign);
    }

    private byte[] sfcPersonEnvelope(UUID tenant,UUID customer) {
        return jdbc.queryForObject("""
                SELECT name_envelope FROM crm_pii.customer_secret WHERE tenant_id=? AND customer_id=?
                """,byte[].class,tenant,customer);
    }

    @Test void postgresSfcContractActivationWinsAgainstCustomerArchive() throws Exception {
        assertSfcArchiveActivation(true);
    }

    @Test void postgresSfcCustomerArchiveWinsAgainstContractActivation() throws Exception {
        assertSfcArchiveActivation(false);
    }

    private void assertSfcArchiveActivation(boolean activateFirst) throws Exception {
        try(var connection=dataSource.getConnection()) {
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
        var t=newTenant();var actor=verified(t.actorId());
        UUID customer=secureCommands.createCompany(actor,t.tenantId(),"Archive race",null).id();
        var date=java.time.LocalDate.of(2026,11,28);
        var draft=contractService.create(actor,t.tenantId(),customer,"SFC-"+UUID.randomUUID(),
                date,date.plusDays(30),date);
        var held=new CountDownLatch(1);var release=new CountDownLatch(1);var started=new CountDownLatch(1);
        var tx=new TransactionTemplate(transactions);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var winner=pool.submit(()->tx.execute(status->{
                if(activateFirst) contractService.changeStatus(actor,t.tenantId(),draft.id(),
                        CustomerContractEntity.Status.ACTIVE,draft.rowVersion(),date);
                else secureCommands.archiveCustomer(actor,t.tenantId(),customer,0);
                held.countDown();
                try {
                    if(!release.await(15,TimeUnit.SECONDS)) throw new IllegalStateException("Archive barrier timeout");
                } catch(InterruptedException e) {
                    Thread.currentThread().interrupt();throw new IllegalStateException(e);
                }
                return true;
            }));
            try {
                assertThat(held.await(10,TimeUnit.SECONDS)).isTrue();
                var loser=pool.submit(()->{
                    started.countDown();
                    if(activateFirst) secureCommands.archiveCustomer(actor,t.tenantId(),customer,0);
                    else contractService.changeStatus(actor,t.tenantId(),draft.id(),
                            CustomerContractEntity.Status.ACTIVE,draft.rowVersion(),date);
                    return true;
                });
                assertThat(started.await(10,TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(()->loser.get(300,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                release.countDown();
                assertThat(winner.get(20,TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(()->loser.get(20,TimeUnit.SECONDS))
                        .isInstanceOf(java.util.concurrent.ExecutionException.class)
                        .hasCauseInstanceOf(IllegalStateException.class)
                        .hasRootCauseMessage(activateFirst?"Customer has active contracts":
                                "Cannot activate contract for archived customer");
            } finally {release.countDown();}
        }
        assertThat(secureQueries.customerStatus(actor,t.tenantId(),customer)).isEqualTo(activateFirst
                ?CrmCustomerEntity.Status.ACTIVE:CrmCustomerEntity.Status.ARCHIVED);
        assertThat(contractService.get(actor,t.tenantId(),draft.id(),date,30).status()).isEqualTo(activateFirst
                ?CustomerContractEntity.Status.ACTIVE:CustomerContractEntity.Status.DRAFT);
        assertThat(crmHistory.customerHistory(actor,t.tenantId(),customer,10)).hasSize(activateFirst?0:1);
        assertThat(crmHistory.contractHistory(actor,t.tenantId(),draft.id(),10))
                .hasSize(activateFirst?2:1);
    }
    @Test void crmFinalPgConsentBeforeCustomerArchive() throws Exception {
        crmFinalConsentArchiveRace(true,true);
    }

    @Test void crmFinalPgCustomerArchiveBeforeConsent() throws Exception {
        crmFinalConsentArchiveRace(true,false);
    }

    @Test void crmFinalPgConsentBeforeContactArchive() throws Exception {
        crmFinalConsentArchiveRace(false,true);
    }

    @Test void crmFinalPgContactArchiveBeforeConsent() throws Exception {
        crmFinalConsentArchiveRace(false,false);
    }

    private void crmFinalConsentArchiveRace(boolean parent,boolean consentFirst) throws Exception {
        try(var connection=dataSource.getConnection()){
            Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName().contains("PostgreSQL"));
        }
        var t=newTenant();var actor=verified(t.actorId());
        UUID customer=secureCommands.createCompany(actor,t.tenantId(),"Consent lifecycle",null).id();
        UUID contact=secureCommands.addContact(actor,t.tenantId(),customer,"Synthetic contact",
                "consent@example.kz",null).id();
        String key="crm-final-"+UUID.randomUUID();
        java.util.function.Supplier<UUID> consent=()->secureCommands.recordEmailConsentOnce(
                actor,t.tenantId(),contact,true,"MARKETING","v1","WEB_FORM",key);
        Runnable archive=()->{
            if(parent)secureCommands.archiveCustomer(actor,t.tenantId(),customer,0);
            else secureCommands.archiveContact(actor,t.tenantId(),contact,0);
        };
        var held=new CountDownLatch(1);var release=new CountDownLatch(1);
        var holderPid=new java.util.concurrent.CompletableFuture<Integer>();
        var waiterPid=new java.util.concurrent.CompletableFuture<Integer>();
        var receipt=new java.util.concurrent.atomic.AtomicReference<UUID>();
        var tx=new TransactionTemplate(transactions);
        try(var pool=Executors.newFixedThreadPool(2)){
            try{
                var first=pool.submit(()->tx.execute(status->{
                    holderPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    if(consentFirst)receipt.set(consent.get());else archive.run();
                    held.countDown();
                    try{
                        if(!release.await(15,TimeUnit.SECONDS))throw new IllegalStateException("Consent race barrier");
                    }catch(InterruptedException e){
                        Thread.currentThread().interrupt();throw new IllegalStateException(e);
                    }
                    return true;
                }));
                assertThat(held.await(10,TimeUnit.SECONDS)).isTrue();
                var second=pool.submit(()->tx.execute(status->{
                    waiterPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()",Integer.class));
                    if(consentFirst)archive.run();else consent.get();
                    return true;
                }));
                int holder=holderPid.get(5,TimeUnit.SECONDS),waiter=waiterPid.get(5,TimeUnit.SECONDS);
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
                boolean blocked=false;
                while(System.nanoTime()<deadline){
                    blocked=Boolean.TRUE.equals(jdbc.queryForObject(
                            "SELECT CAST(? AS INTEGER)=ANY(pg_blocking_pids(?))",Boolean.class,holder,waiter));
                    if(blocked)break;
                    Thread.sleep(20);
                }
                assertThat(blocked).as("actual PostgreSQL lifecycle fence").isTrue();
                release.countDown();
                assertThat(first.get(20,TimeUnit.SECONDS)).isTrue();
                if(consentFirst)assertThat(second.get(20,TimeUnit.SECONDS)).isTrue();
                else assertThatThrownBy(()->second.get(20,TimeUnit.SECONDS))
                        .isInstanceOf(java.util.concurrent.ExecutionException.class)
                        .hasCauseInstanceOf(CrmNotFoundException.class);
            }finally{release.countDown();}
        }
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.email_consent_event WHERE tenant_id=? AND contact_id=?
            """,Integer.class,t.tenantId(),contact)).isEqualTo(consentFirst?1:0);
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isFalse();
        if(consentFirst){
            assertThat(consent.get()).isEqualTo(receipt.get());
            assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isFalse();
        }else{
            assertThatThrownBy(consent::get).isInstanceOf(CrmNotFoundException.class);
            if(parent)secureCommands.restoreCustomer(actor,t.tenantId(),customer,1);
            else secureCommands.restoreContact(actor,t.tenantId(),contact,1);
            UUID accepted=consent.get();
            assertThat(consent.get()).isEqualTo(accepted);
            assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isTrue();
        }
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM crm.email_consent_event WHERE tenant_id=? AND contact_id=?
            """,Integer.class,t.tenantId(),contact)).isEqualTo(1);
    }

    @Test void crmFinalUnsubscribeCategoryAndMailboxIsolation(){
        var a=newTenant();var b=newTenant();var actor=verified(a.actorId());var foreign=verified(b.actorId());
        UUID customer=secureCommands.createCompany(actor,a.tenantId(),"Unsubscribe",null).id();
        UUID contact=secureCommands.addContact(actor,a.tenantId(),customer,"Recipient","old@example.kz",null).id();
        UUID other=secureCommands.createCompany(foreign,b.tenantId(),"Unsubscribe",null).id();
        UUID otherContact=secureCommands.addContact(foreign,b.tenantId(),other,"Recipient","old@example.kz",null).id();
        for(String purpose:List.of("MARKETING","COMPANY_NEWS","ORDER_NOTIFICATION"))
            secureCommands.recordEmailConsentOnce(actor,a.tenantId(),contact,true,purpose,"v1","WEB_FORM",UUID.randomUUID().toString());
        secureCommands.recordEmailConsentOnce(foreign,b.tenantId(),otherContact,true,"MARKETING","v1","WEB_FORM",UUID.randomUUID().toString());
        assertThatThrownBy(()->unsubscribe.issue(foreign,a.tenantId(),contact,CrmEmailUnsubscribeService.Category.MARKETING))
                .isInstanceOf(SecurityException.class);
        String token=unsubscribe.issue(actor,a.tenantId(),contact,CrmEmailUnsubscribeService.Category.MARKETING);
        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        assertThat(jdbc.queryForObject("SELECT token_hash FROM crm.email_unsubscribe_token WHERE tenant_id=? AND contact_id=?",
                String.class,a.tenantId(),contact)).hasSize(64).isNotEqualTo(token);
        assertThat(unsubscribe.unsubscribe("invalid")).isFalse();
        assertThat(unsubscribe.unsubscribe(token)).isTrue();
        assertThat(unsubscribe.unsubscribe(token)).isTrue();
        assertThat(secureQueries.hasEmailConsent(actor,a.tenantId(),contact,"MARKETING")).isFalse();
        assertThat(secureQueries.hasEmailConsent(actor,a.tenantId(),contact,"COMPANY_NEWS")).isTrue();
        assertThat(secureQueries.hasEmailConsent(actor,a.tenantId(),contact,"ORDER_NOTIFICATION")).isTrue();
        assertThat(secureQueries.hasEmailConsent(foreign,b.tenantId(),otherContact,"MARKETING")).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.email_consent_event WHERE tenant_id=? AND contact_id=? AND source='RECIPIENT_UNSUBSCRIBE'",
                Integer.class,a.tenantId(),contact)).isEqualTo(1);
        secureCommands.updateContact(actor,a.tenantId(),contact,"Recipient","new@example.kz",null,0);
        assertThat(unsubscribe.unsubscribe(token)).isFalse();
    }

    @Test void crmFinalUnsubscribeArchivedAndOldLinkReplay(){
        var t=newTenant();var actor=verified(t.actorId());
        UUID customer=secureCommands.createCompany(actor,t.tenantId(),"Old letter",null).id();
        UUID contact=secureCommands.addContact(actor,t.tenantId(),customer,"Recipient","old@example.kz",null).id();
        secureCommands.recordEmailConsentOnce(actor,t.tenantId(),contact,true,"MARKETING","v1","WEB_FORM",UUID.randomUUID().toString());
        String token=unsubscribe.issue(actor,t.tenantId(),contact,CrmEmailUnsubscribeService.Category.MARKETING);
        secureCommands.archiveCustomer(actor,t.tenantId(),customer,0);
        assertThat(unsubscribe.unsubscribe(token)).isTrue();
        secureCommands.restoreCustomer(actor,t.tenantId(),customer,1);
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isFalse();
        secureCommands.recordEmailConsentOnce(actor,t.tenantId(),contact,true,"MARKETING","v2","WEB_FORM",UUID.randomUUID().toString());
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isTrue();
        assertThat(unsubscribe.unsubscribe(token)).isTrue();
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isFalse();
    }

    @Test void crmFinalUnsubscribeOneClickHttp() throws Exception{
        var t=newTenant();var actor=verified(t.actorId());
        UUID customer=secureCommands.createCompany(actor,t.tenantId(),"One-click",null).id();
        UUID contact=secureCommands.addContact(actor,t.tenantId(),customer,"Recipient","http@example.kz",null).id();
        secureCommands.recordEmailConsentOnce(actor,t.tenantId(),contact,true,"MARKETING","v1","WEB_FORM",UUID.randomUUID().toString());
        String token=unsubscribe.issue(actor,t.tenantId(),contact,CrmEmailUnsubscribeService.Category.MARKETING);
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(webContext)
                .addFilters(securityFilter).build();
        String path="/api/v1/public/communications/unsubscribe/"+token;
        var get=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path).secure(true))
                .andReturn().getResponse();
        assertThat(get.getStatus()).isIn(401,403,405);
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isTrue();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).secure(true)
                .contentType("application/x-www-form-urlencoded").param("List-Unsubscribe","Wrong"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isTrue();
        for(String[] invalid:List.of(new String[]{"One-Click","One-Click"},new String[]{"One-Click,"},new String[]{"One-Click,One-Click"})){
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).secure(true)
                    .contentType("application/x-www-form-urlencoded").param("List-Unsubscribe",invalid))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        }
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path+"?List-Unsubscribe=One-Click").secure(true)
                .contentType("application/x-www-form-urlencoded").param("List-Unsubscribe","One-Click"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isTrue();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).secure(true)
                .contentType("application/x-www-form-urlencoded").param("List-Unsubscribe","One-Click"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNoContent())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control","no-store"));
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isFalse();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(path).secure(true)
                .param("List-Unsubscribe","One-Click"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.email_consent_event WHERE tenant_id=? AND contact_id=? AND source='RECIPIENT_UNSUBSCRIBE'",
                Integer.class,t.tenantId(),contact)).isEqualTo(1);
    }

    @Test void crmFinalEmailChangeInvalidatesOldGrantsAndPreservesHistory(){
        var t=newTenant();var actor=verified(t.actorId());
        UUID customer=secureCommands.createCompany(actor,t.tenantId(),"Mailbox lifecycle",null).id();
        UUID contact=secureCommands.addContact(actor,t.tenantId(),customer,"Recipient","old@example.kz",null).id();
        String key="old-mailbox-"+UUID.randomUUID();
        UUID grant=secureCommands.recordEmailConsentOnce(actor,t.tenantId(),contact,true,"MARKETING","v1","WEB_FORM",key);
        secureCommands.recordEmailConsentOnce(actor,t.tenantId(),contact,true,"legacy-purpose","v1","WEB_FORM",UUID.randomUUID().toString());
        secureCommands.recordEmailConsentOnce(actor,t.tenantId(),contact,false,"COMPANY_NEWS","v1","WEB_FORM",UUID.randomUUID().toString());
        String token=unsubscribe.issue(actor,t.tenantId(),contact,CrmEmailUnsubscribeService.Category.MARKETING);
        secureCommands.updateContact(actor,t.tenantId(),contact,"Renamed","old@example.kz","+77001112233",0);
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isTrue();
        secureCommands.updateContact(actor,t.tenantId(),contact,"Renamed","new@example.kz",null,1);
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isFalse();
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"legacy-purpose")).isFalse();
        assertThat(unsubscribe.unsubscribe(token)).isFalse();
        assertThat(secureCommands.recordEmailConsentOnce(actor,t.tenantId(),contact,true,"MARKETING","v1","WEB_FORM",key)).isEqualTo(grant);
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.email_consent_event WHERE tenant_id=? AND contact_id=? AND source='CONTACT_EMAIL_CHANGED'",
                Integer.class,t.tenantId(),contact)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT granted FROM crm.email_consent_event WHERE tenant_id=? AND id=?",
                Boolean.class,t.tenantId(),grant)).isTrue();
        secureCommands.recordEmailConsentOnce(actor,t.tenantId(),contact,true,"MARKETING","v2","WEB_FORM",UUID.randomUUID().toString());
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isTrue();
        secureCommands.updateContact(actor,t.tenantId(),contact,"Renamed",null,null,2);
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isFalse();
        secureCommands.updateContact(actor,t.tenantId(),contact,"Renamed","old@example.kz",null,3);
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isFalse();
    }

    @Test void crmFinalEmailChangeRollbackPreservesConsentAndCapability(){
        var t=newTenant();var actor=verified(t.actorId());
        UUID customer=secureCommands.createCompany(actor,t.tenantId(),"Mailbox rollback",null).id();
        UUID contact=secureCommands.addContact(actor,t.tenantId(),customer,"Recipient","old@example.kz",null).id();
        secureCommands.recordEmailConsentOnce(actor,t.tenantId(),contact,true,"MARKETING","v1","WEB_FORM",UUID.randomUUID().toString());
        String token=unsubscribe.issue(actor,t.tenantId(),contact,CrmEmailUnsubscribeService.Category.MARKETING);
        assertThatThrownBy(()->new TransactionTemplate(transactions).executeWithoutResult(status->{
            secureCommands.updateContact(actor,t.tenantId(),contact,"Recipient","new@example.kz",null,0);
            assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isFalse();
            throw new IllegalStateException("injected mailbox rollback");
        })).hasMessage("injected mailbox rollback");
        assertThat(secureQueries.getContact(actor,t.tenantId(),contact).email()).isEqualTo("old@example.kz");
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.email_consent_event WHERE tenant_id=? AND contact_id=? AND source='CONTACT_EMAIL_CHANGED'",
                Integer.class,t.tenantId(),contact)).isZero();
        assertThat(unsubscribe.unsubscribe(token)).isTrue();
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isFalse();
    }

    @Test void crmFinalPreferenceCapabilityScopeAndEligibility(){
        var t=newTenant();var actor=verified(t.actorId());
        UUID customer=secureCommands.createCompany(actor,t.tenantId(),"Preference scope",null).id();
        UUID contact=secureCommands.addContact(actor,t.tenantId(),customer,"Recipient","pref@example.kz",null).id();
        for(String purpose:List.of("MARKETING","COMPANY_NEWS","ORDER_NOTIFICATION"))
            secureCommands.recordEmailConsentOnce(actor,t.tenantId(),contact,true,purpose,"v1","WEB_FORM",UUID.randomUUID().toString());
        var marketing=CrmEmailUnsubscribeService.Category.MARKETING;
        var news=CrmEmailUnsubscribeService.Category.COMPANY_NEWS;
        String category=unsubscribe.issue(actor,t.tenantId(),contact,marketing);
        String preference=unsubscribe.issuePreferences(actor,t.tenantId(),contact);
        assertThat(unsubscribe.preferences(category)).isNull();
        assertThat(unsubscribe.unsubscribeAll(category)).isFalse();
        assertThat(unsubscribe.unsubscribe(preference)).isFalse();
        assertThat(unsubscribe.preferences(preference)).hasSize(4)
                .contains(new CrmEmailUnsubscribeService.Preference(marketing,true),new CrmEmailUnsubscribeService.Preference(news,true));
        assertThat(unsubscribe.isEligible(actor,t.tenantId(),contact,marketing,"pref@example.kz")).isTrue();
        assertThat(unsubscribe.isEligible(actor,t.tenantId(),contact,marketing,"other@example.kz")).isFalse();
        assertThat(unsubscribe.revokePreferences(preference,java.util.Set.of(marketing))).isTrue();
        assertThat(unsubscribe.isEligible(actor,t.tenantId(),contact,marketing,"pref@example.kz")).isFalse();
        assertThat(unsubscribe.isEligible(actor,t.tenantId(),contact,news,"pref@example.kz")).isTrue();
        secureCommands.archiveCustomer(actor,t.tenantId(),customer,0);
        assertThat(unsubscribe.isEligible(actor,t.tenantId(),contact,news,"pref@example.kz")).isFalse();
        assertThat(unsubscribe.unsubscribeAll(preference)).isTrue();
        assertThat(unsubscribe.unsubscribeAll(preference)).isTrue();
        secureCommands.restoreCustomer(actor,t.tenantId(),customer,1);
        assertThat(unsubscribe.preferences(preference)).allMatch(p->!p.granted());
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"ORDER_NOTIFICATION")).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.email_consent_event WHERE tenant_id=? AND contact_id=? AND source='RECIPIENT_UNSUBSCRIBE'",
                Integer.class,t.tenantId(),contact)).isEqualTo(4);
        secureCommands.updateContact(actor,t.tenantId(),contact,"Recipient","changed@example.kz",null,0);
        assertThat(unsubscribe.preferences(preference)).isNull();
        assertThat(unsubscribe.unsubscribeAll(preference)).isFalse();
    }

    @Test void crmFinalPreferencesHttpOnlyRevokes() throws Exception{
        var t=newTenant();var actor=verified(t.actorId());
        UUID customer=secureCommands.createCompany(actor,t.tenantId(),"Preference HTTP",null).id();
        UUID contact=secureCommands.addContact(actor,t.tenantId(),customer,"Recipient","pref-http@example.kz",null).id();
        for(String purpose:List.of("MARKETING","COMPANY_NEWS"))
            secureCommands.recordEmailConsentOnce(actor,t.tenantId(),contact,true,purpose,"v1","WEB_FORM",UUID.randomUUID().toString());
        String token=unsubscribe.issuePreferences(actor,t.tenantId(),contact);
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(webContext)
                .addFilters(securityFilter).build();
        String root="/api/v1/public/communications/";
        String path=root+"preferences/"+token;
        var result=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path).secure(true))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control","no-store"))
                .andReturn().getResponse().getContentAsString();
        assertThat(result).contains("MARKETING","COMPANY_NEWS","granted")
                .doesNotContain("pref-http@example.kz",contact.toString(),t.tenantId().toString(),token);
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isTrue();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).secure(true)
                .contentType("application/x-www-form-urlencoded").param("category","MARKETING").param("granted","true"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).secure(true)
                .contentType("application/x-www-form-urlencoded").param("category","MARKETING","ORDER_NOTIFICATION"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isTrue();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).secure(true)
                .contentType("application/x-www-form-urlencoded").param("category","MARKETING"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNoContent());
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"MARKETING")).isFalse();
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"COMPANY_NEWS")).isTrue();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(root+"unsubscribe-all/"+token).secure(true)
                .contentType("application/x-www-form-urlencoded").param("action","unsubscribe-all"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNoContent());
        assertThat(secureQueries.hasEmailConsent(actor,t.tenantId(),contact,"COMPANY_NEWS")).isFalse();
    }

    @Test void crmFinalListUnsubscribeIndicatorsAreCurrentAndTenantScoped(){
        var a=newTenant();var b=newTenant();var actor=verified(a.actorId());var foreign=verified(b.actorId());
        UUID customer=secureCommands.createCompany(actor,a.tenantId(),"Opt-out card",null).id();
        UUID first=secureCommands.addContact(actor,a.tenantId(),customer,"First","first@example.kz",null).id();
        UUID second=secureCommands.addContact(actor,a.tenantId(),customer,"Second","second@example.kz",null).id();
        UUID other=secureCommands.createCompany(foreign,b.tenantId(),"Opt-out card",null).id();
        UUID foreignContact=secureCommands.addContact(foreign,b.tenantId(),other,"Other","other@example.kz",null).id();
        secureCommands.recordEmailConsentOnce(foreign,b.tenantId(),foreignContact,false,"PRODUCT_UPDATES","v1","REQUEST",UUID.randomUUID().toString());
        var filter=new CustomerSearch("COMPANY",null,null,"Opt-out card");
        var contactFilter=new ContactSearch(customer,null,null);
        assertThat(secureQueries.customers(actor,a.tenantId(),filter,0,10).getContent())
                .singleElement().satisfies(row->{
                    assertThat(row.hasEmailUnsubscriptions()).isFalse();
                    assertThat(row.emailUnsubscribedCategories()).isEmpty();
                });
        String token=unsubscribe.issue(actor,a.tenantId(),first,CrmEmailUnsubscribeService.Category.MARKETING);
        assertThat(unsubscribe.unsubscribe(token)).isTrue();
        secureCommands.recordEmailConsentOnce(actor,a.tenantId(),first,false,"ORDER_NOTIFICATION","v1","REQUEST",UUID.randomUUID().toString());
        secureCommands.recordEmailConsentOnce(actor,a.tenantId(),second,false,"COMPANY_NEWS","v1","REQUEST",UUID.randomUUID().toString());
        secureCommands.recordEmailConsentOnce(actor,a.tenantId(),second,true,"PRODUCT_UPDATES","v1","WEB_FORM",UUID.randomUUID().toString());
        secureCommands.updateContact(actor,a.tenantId(),second,"Second","changed@example.kz",null,0);
        var cards=secureQueries.contacts(actor,a.tenantId(),contactFilter,0,10).getContent();
        assertThat(cards.stream().filter(row->row.id().equals(first)).findFirst().orElseThrow()
                .emailUnsubscribedCategories()).containsExactly("MARKETING");
        assertThat(cards.stream().filter(row->row.id().equals(second)).findFirst().orElseThrow()
                .emailUnsubscribedCategories()).containsExactly("COMPANY_NEWS");
        assertThat(cards).allMatch(ContactSummary::hasEmailUnsubscriptions);
        var asOfFilter=new CustomerSearch("COMPANY",null,null,"Opt-out card",null,null,null,
                java.time.LocalDate.of(2026,12,3),null);
        assertThat(secureQueries.customers(actor,a.tenantId(),asOfFilter,0,10).getContent())
                .singleElement().satisfies(row->{
                    assertThat(row.hasEmailUnsubscriptions()).isTrue();
                    assertThat(row.emailUnsubscribedCategories()).containsExactly("COMPANY_NEWS","MARKETING");
                    assertThat(row.contractExpiry()).isNotNull();
                });
        secureCommands.recordEmailConsentOnce(actor,a.tenantId(),first,true,"MARKETING","v2","WEB_FORM",UUID.randomUUID().toString());
        assertThat(secureQueries.customers(actor,a.tenantId(),filter,0,10).getContent())
                .singleElement().satisfies(row->assertThat(row.emailUnsubscribedCategories()).containsExactly("COMPANY_NEWS"));
        secureCommands.recordEmailConsentOnce(actor,a.tenantId(),second,true,"COMPANY_NEWS","v2","WEB_FORM",UUID.randomUUID().toString());
        assertThat(secureQueries.customers(actor,a.tenantId(),filter,0,10).getContent())
                .singleElement().satisfies(row->{
                    assertThat(row.hasEmailUnsubscriptions()).isFalse();
                    assertThat(row.emailUnsubscribedCategories()).isEmpty();
                });
    }

    @Test void crmFinalProfileVersionsAndMetadataSupportEditWithoutListReload(){
        var a=newTenant();var b=newTenant();var actor=verified(a.actorId());
        String kato=jdbc.queryForObject("""
            SELECT code FROM ref_kato_territory WHERE is_deleted=FALSE AND level_no<=3 ORDER BY code LIMIT 1
            """,String.class);
        var person=secureCommands.createPerson(actor,a.tenantId(),"Private person",kato);
        var company=secureCommands.createCompany(actor,a.tenantId(),"Company",kato);
        assertThat(person.name()).isNull();
        assertThat(person.rowVersion()).isZero();
        assertThat(person.katoCode()).isEqualTo(kato);
        assertThat(company.rowVersion()).isZero();
        assertThat(company.status()).isEqualTo("ACTIVE");
        var category=categoryService.create(actor,a.tenantId(),"PROFILE_EDIT","Profile edit");
        categoryService.assignPrimary(actor,a.tenantId(),company.id(),category.id(),company.rowVersion());
        var observed=secureQueries.getCustomer(actor,a.tenantId(),company.id());
        assertThat(observed.rowVersion()).isEqualTo(1);
        assertThat(observed.primaryCategoryId()).isEqualTo(category.id());
        assertThat(observed.katoCode()).isEqualTo(kato);
        var changed=secureCommands.updateCompany(actor,a.tenantId(),company.id(),"Updated company",null,observed.rowVersion());
        assertThat(changed.rowVersion()).isEqualTo(2);
        assertThat(changed.primaryCategoryId()).isEqualTo(category.id());
        assertThat(changed.katoCode()).isNull();
        assertThat(secureQueries.getCustomer(actor,a.tenantId(),company.id())).isEqualTo(changed);
        assertThatThrownBy(()->secureCommands.updateCompany(actor,a.tenantId(),company.id(),"Stale",kato,observed.rowVersion()))
                .isInstanceOf(CrmConflictException.class);
        var detail=secureQueries.getCustomer(actor,a.tenantId(),person.id());
        assertThat(detail.name()).isEqualTo("Private person");
        assertThat(detail.rowVersion()).isZero();
        var revised=secureCommands.updatePerson(actor,a.tenantId(),person.id(),"Revised private person",null,detail.rowVersion());
        assertThat(revised.name()).isNull();
        assertThat(revised.rowVersion()).isEqualTo(1);
        assertThat(secureQueries.getCustomer(actor,a.tenantId(),person.id()).name()).isEqualTo("Revised private person");
        var contact=secureCommands.addContact(actor,a.tenantId(),company.id(),"Private contact","edit@example.kz",null);
        assertThat(contact.rowVersion()).isZero();
        assertThat(contact.primary()).isFalse();
        assertThat(contact.name()).isNull();
        var contactDetail=secureQueries.getContact(actor,a.tenantId(),contact.id());
        assertThat(contactDetail.email()).isEqualTo("edit@example.kz");
        assertThat(contactDetail.rowVersion()).isZero();
        var updated=secureCommands.updateContact(actor,a.tenantId(),contact.id(),"New contact","edit@example.kz",null,contactDetail.rowVersion());
        assertThat(updated.rowVersion()).isEqualTo(1);
        assertThat(updated.email()).isNull();
        assertThat(updated.status()).isEqualTo("ACTIVE");
        assertThat(secureQueries.getContact(actor,a.tenantId(),contact.id()).rowVersion()).isEqualTo(1);
        secureCommands.archiveContact(actor,a.tenantId(),contact.id(),updated.rowVersion());
        assertThatThrownBy(()->secureQueries.getContact(actor,a.tenantId(),contact.id())).isInstanceOf(CrmNotFoundException.class);
        secureCommands.restoreContact(actor,a.tenantId(),contact.id(),2);
        assertThat(secureQueries.getContact(actor,a.tenantId(),contact.id()).rowVersion()).isEqualTo(3);
        assertThatThrownBy(()->secureQueries.getCustomer(verified(b.actorId()),b.tenantId(),company.id()))
                .isInstanceOf(CrmNotFoundException.class);
    }

}
