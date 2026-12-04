package kz.rm.iam;

import kz.rm.crm.AuthenticatedCrmCommands;
import kz.rm.organization.AuthenticatedOrganizationLocations;
import kz.rm.organization.OrganizationLocationEntity.Type;
import kz.rm.simulation.enterprise.VirtualEnterpriseCatalog.Profile;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Provisions simulation data through application commands in their normal transactions. */
final class VirtualEnterpriseProvisioningFixture {

    record Account(UUID id, NativeSessionService.LoginSession session) {}

    record Staff(Account account, String role) {}

    record Enterprise(Profile profile, UUID tenant, Account owner, List<Staff> employees,
                      List<UUID> warehouses, List<UUID> outlets, List<UUID> customers) {}

    static final String CRM_OPERATOR = "VE_CRM_OPERATOR";
    static final String LOCATION_OPERATOR = "VE_LOCATION_OPERATOR";

    private final EmailIdentityService emailIdentities;
    private final EmailIdentityCrypto emailCrypto;
    private final NativeSessionService sessions;
    private final SelfServiceTenantOnboardingService onboarding;
    private final TenantReadinessService readiness;
    private final TenantMemberEnrollmentService enrollment;
    private final VerifiedTenantRoleCommands roles;
    private final AuthenticatedOrganizationLocations locations;
    private final AuthenticatedCrmCommands crm;
    private final JdbcTemplate jdbc;

    VirtualEnterpriseProvisioningFixture(EmailIdentityService emailIdentities, EmailIdentityCrypto emailCrypto,
            NativeSessionService sessions, SelfServiceTenantOnboardingService onboarding,
            TenantReadinessService readiness, TenantMemberEnrollmentService enrollment,
            VerifiedTenantRoleCommands roles, AuthenticatedOrganizationLocations locations,
            AuthenticatedCrmCommands crm, JdbcTemplate jdbc) {
        this.emailIdentities = emailIdentities;
        this.emailCrypto = emailCrypto;
        this.sessions = sessions;
        this.onboarding = onboarding;
        this.readiness = readiness;
        this.enrollment = enrollment;
        this.roles = roles;
        this.locations = locations;
        this.crm = crm;
        this.jdbc = jdbc;
    }

    Enterprise provision(Profile profile, String kato, int customerCount) {
        if (customerCount < 2 || customerCount > profile.customers()) {
            throw new IllegalArgumentException("Customer count outside the profile budget");
        }
        Account owner = register();
        UUID tenant = UUID.randomUUID();
        String displayName = profile.id() + " " + profile.name();
        sessions.withActor(owner.session().token(),
                actor -> onboarding.createFirstTenant(actor, tenant, displayName + " LLP", displayName, "KZ"));
        sessions.withActor(owner.session().token(), actor -> readiness.prepare(actor, tenant));
        UUID crmRole = createRole(owner, tenant, CRM_OPERATOR,
                DomainPermission.CRM_READ, DomainPermission.CRM_WRITE);
        UUID locationRole = createRole(owner, tenant, LOCATION_OPERATOR,
                DomainPermission.ORGANIZATION_LOCATION_READ, DomainPermission.ORGANIZATION_LOCATION_WRITE);

        List<Staff> employees = new ArrayList<>();
        for (int index = 0; index < profile.employees(); index++) {
            Account employee = register();
            boolean crmOperator = index % 2 == 0;
            enroll(owner, tenant, employee, crmOperator ? crmRole : locationRole);
            employees.add(new Staff(employee, crmOperator ? CRM_OPERATOR : LOCATION_OPERATOR));
        }

        Account locationOperator = employees.get(1).account();
        List<UUID> warehouses = createLocations(locationOperator, tenant, Type.WAREHOUSE,
                profile.warehouses(), kato);
        List<UUID> outlets = createLocations(locationOperator, tenant, Type.POINT_OF_SALE,
                profile.outlets(), kato);

        Account crmOperator = employees.getFirst().account();
        List<UUID> customers = new ArrayList<>();
        for (int index = 1; index <= customerCount; index++) {
            String name = profile.id() + " Customer " + index;
            boolean company = index % 2 == 0;
            UUID id = sessions.withActor(crmOperator.session().token(), actor -> company
                    ? crm.createCompany(actor, tenant, name, kato).id()
                    : crm.createPerson(actor, tenant, name, kato).id());
            customers.add(id);
        }
        return new Enterprise(profile, tenant, owner, List.copyOf(employees), warehouses, outlets,
                List.copyOf(customers));
    }

    private Account register() {
        String email = "ve-" + UUID.randomUUID() + "@example.test";
        String password = UUID.randomUUID().toString();
        emailIdentities.registerNativeEmail(email);
        record RegistrationProof(UUID userId, UUID challengeId, byte[] envelope) {}
        RegistrationProof proof = jdbc.query("""
                SELECT e.user_id, c.id, c.token_envelope
                FROM public.iam_email_identity e
                JOIN public.iam_email_verification_challenge c ON c.email_identity_id = e.id
                WHERE e.active_lookup_hmac = ? AND c.purpose = 'NATIVE_REGISTRATION'
                """, (rs, row) -> new RegistrationProof(rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class), rs.getBytes(3)), emailCrypto.lookup(email)).getFirst();
        emailIdentities.confirmNativeRegistration(proof.challengeId(),
                emailCrypto.decrypt(proof.envelope()), password);
        return new Account(proof.userId(), sessions.login(email, password));
    }

    private UUID createRole(Account owner, UUID tenant, String code, DomainPermission... permissions) {
        return sessions.withActor(owner.session().token(), actor -> {
            var role = roles.createRole(actor, tenant, code, code);
            for (DomainPermission permission : permissions) {
                roles.grant(actor, tenant, role.id(), permission);
            }
            return role.id();
        });
    }

    private void enroll(Account owner, UUID tenant, Account employee, UUID role) {
        Set<UUID> participants = Set.of(employee.id());
        var invitation = sessions.withActorAndAccounts(owner.session().token(), participants,
                actor -> enrollment.inviteVersioned(actor, tenant, employee.id()));
        sessions.withActor(employee.session().token(), actor -> enrollment.acceptVersioned(actor, tenant,
                invitation.invitationId(), invitation.generation(), invitation.rowVersion()));
        sessions.withActorAndAccounts(owner.session().token(), participants, actor -> {
            roles.assign(actor, tenant, employee.id(), role);
            return null;
        });
    }

    private List<UUID> createLocations(Account employee, UUID tenant, Type type, int count, String kato) {
        List<UUID> ids = new ArrayList<>();
        for (int index = 1; index <= count; index++) {
            String name = (type == Type.WAREHOUSE ? "Warehouse " : "Outlet ") + index;
            UUID id = sessions.withActor(employee.session().token(),
                    actor -> locations.create(actor, tenant, type, name, kato, null).id());
            ids.add(id);
        }
        return List.copyOf(ids);
    }
}
