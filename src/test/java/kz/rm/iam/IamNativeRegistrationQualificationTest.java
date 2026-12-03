package kz.rm.iam;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import java.sql.Timestamp;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@TestPropertySource(properties={
    "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
    "RM_IAM_NATIVE_SESSION_KEY_BASE64=AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI=",
    "RM_IAM_PROFILE_ENCRYPTION_KEY_BASE64=AwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwM=",
    "RM_IAM_PHONE_LOOKUP_KEY_BASE64=BAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQ=",
    "RM_IAM_NATIVE_RATE_KEY_BASE64=BQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQU="
})
class IamNativeRegistrationQualificationTest {
    @Autowired EmailIdentityService emails;
    @Autowired NativeSessionService sessions;
    @Autowired NativeAuthRateLimiter limits;
    @Autowired NativeAuthHttpAdmission ingress;
    @Autowired MyAccessService access;
    @Autowired SelfServiceTenantOnboardingService onboarding;
    @Autowired TenantMemberEnrollmentService enrollment;
    @Autowired VerifiedTenantRoleCommands roleCommands;
    @Autowired TenantAuthorization authorization;
    @Autowired GlobalUserProfileService profiles;
    @Autowired TenantOwnershipTransferService ownership;
    @Autowired GlobalAccountStatusService accountStatus;
    @Autowired GlobalAccountDeletionService deletion;
    @Autowired EmailIdentityCrypto crypto;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired UserAccountRepository users;
    private static final String PASSWORD="a long test password 123";
    private record Proof(UUID userId,UUID identityId,UUID challengeId,String token) {}
    private String email(){return "native-"+UUID.randomUUID()+"@example.kz";}
    private Proof proof(String email){
        return jdbc.query("""
            SELECT e.user_id,e.id,c.id,c.token_envelope
            FROM public.iam_email_identity e JOIN public.iam_email_verification_challenge c
              ON c.email_identity_id=e.id
            WHERE e.active_lookup_hmac=? AND c.purpose='NATIVE_REGISTRATION'
            ORDER BY c.created_at DESC,c.id DESC
            """,rs->{if(!rs.next())throw new AssertionError("Missing native proof");
                return new Proof(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                    rs.getObject(3,UUID.class),crypto.decrypt(rs.getBytes(4)));},crypto.lookup(email));
    }
    private String status(UUID userId){
        return jdbc.queryForObject("SELECT status FROM public.iam_user_account WHERE id=?",String.class,userId);
    }
    private String hash(UUID userId){
        return jdbc.queryForObject("SELECT password_hash FROM public.iam_native_credential WHERE user_id=?",String.class,userId);
    }
    @Test void proofAndPasswordActivateAtomicallyWithoutOidcLink(){
        String email=email(); emails.registerNativeEmail(email);
        Proof p=proof(email); assertThat(status(p.userId())).isEqualTo("PENDING");
        assertThat(hash(p.userId())).isNull();
        emails.registerNativeEmail(email.toUpperCase());
        assertThat(proof(email).challengeId()).isEqualTo(p.challengeId());
        assertThatThrownBy(()->emails.verifyRegistration(p.challengeId(),p.token())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->emails.verifyEmail(p.challengeId(),p.token())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->emails.findOrProvision(email)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->emails.queueVerification(p.identityId())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->emails.confirmNativeRegistration(p.challengeId(),p.token(),"short")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->emails.confirmNativeRegistration(p.challengeId(),UUID.randomUUID().toString(),PASSWORD)).isInstanceOf(SecurityException.class);
        assertThat(status(p.userId())).isEqualTo("PENDING");
        emails.confirmNativeRegistration(p.challengeId(),p.token(),PASSWORD);
        assertThat(status(p.userId())).isEqualTo("ACTIVE");
        assertThat(hash(p.userId())).startsWith("$argon2id$").doesNotContain(PASSWORD);
        assertThat(emails.matchesNativePassword(email,PASSWORD)).isTrue();
        assertThat(emails.matchesNativePassword(email,"wrong password")).isFalse();
        assertThat(jdbc.queryForObject("SELECT external_subject FROM public.iam_user_account WHERE id=?",String.class,p.userId())).isNull();
        assertThatThrownBy(()->emails.confirmNativeRegistration(p.challengeId(),p.token(),"another long password")).isInstanceOf(SecurityException.class);
        emails.registerNativeEmail(email);
        assertThat(emails.matchesNativePassword(email,PASSWORD)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_verification_event WHERE challenge_id=?",Integer.class,p.challengeId())).isEqualTo(1);
    }
    @Test void existingCheckoutAndOidcAreNotAdopted(){
        String checkout=email(); var existing=emails.findOrProvision(checkout);
        emails.registerNativeEmail(checkout);
        UUID oidc=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),"oidc-"+UUID.randomUUID(),"Test")).getId();
        String linked=email();
        emails.requestInitialVerification(new VerifiedActor(oidc,java.time.Instant.now().plusSeconds(300)),linked);
        emails.registerNativeEmail(linked);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_native_credential WHERE user_id IN (?,?)",Integer.class,existing.userId(),oidc)).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM public.iam_email_verification_challenge c
            JOIN public.iam_email_identity e ON e.id=c.email_identity_id
            WHERE e.user_id IN (?,?) AND c.purpose='NATIVE_REGISTRATION'
            """,Integer.class,existing.userId(),oidc)).isZero();
    }
    @Test void rollbackPreservesPendingProofAndAllowsRetry(){
        String email=email(); emails.registerNativeEmail(email); Proof p=proof(email);
        tx.executeWithoutResult(s->{emails.confirmNativeRegistration(p.challengeId(),p.token(),PASSWORD);s.setRollbackOnly();});
        assertThat(status(p.userId())).isEqualTo("PENDING");
        assertThat(hash(p.userId())).isNull();
        assertThat(jdbc.queryForObject("SELECT consumed_at FROM public.iam_email_verification_challenge WHERE id=?",Timestamp.class,p.challengeId())).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_verification_event WHERE challenge_id=?",Integer.class,p.challengeId())).isZero();
        emails.confirmNativeRegistration(p.challengeId(),p.token(),PASSWORD);
        assertThat(emails.matchesNativePassword(email,PASSWORD)).isTrue();
    }
    @Test void concurrentConfirmationInstallsExactlyOnePassword() throws Exception {
        String email=email(); emails.registerNativeEmail(email); Proof p=proof(email);
        var go=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{go.await(5,TimeUnit.SECONDS);try{emails.confirmNativeRegistration(p.challengeId(),p.token(),PASSWORD);return true;}catch(SecurityException ex){return false;}});
            var b=pool.submit(()->{go.await(5,TimeUnit.SECONDS);try{emails.confirmNativeRegistration(p.challengeId(),p.token(),"another long password");return true;}catch(SecurityException ex){return false;}});
            go.countDown();
            boolean first=a.get(30,TimeUnit.SECONDS),second=b.get(30,TimeUnit.SECONDS);
            assertThat(first).isNotEqualTo(second);
            assertThat(emails.matchesNativePassword(email,first?PASSWORD:"another long password")).isTrue();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_verification_event WHERE challenge_id=?",Integer.class,p.challengeId())).isEqualTo(1);
    }
    @Test void concurrentInitialRegistrationCreatesOnePendingAccountAndDelivery() throws Exception {
        String address=email();
        var go=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{if(!go.await(5,TimeUnit.SECONDS))throw new AssertionError("start timeout"); emails.registerNativeEmail(address);return null;});
            var b=pool.submit(()->{if(!go.await(5,TimeUnit.SECONDS))throw new AssertionError("start timeout"); emails.registerNativeEmail(address.toUpperCase(java.util.Locale.ROOT));return null;});
            go.countDown();
            a.get(30,TimeUnit.SECONDS);b.get(30,TimeUnit.SECONDS);
        }
        Proof p=proof(address);
        assertPendingRegistrationFootprint(address,p);
        emails.confirmNativeRegistration(p.challengeId(),p.token(),PASSWORD);
        assertThat(status(p.userId())).isEqualTo("ACTIVE");
        assertThat(emails.matchesNativePassword(address,PASSWORD)).isTrue();
    }

    @Test void initialRegistrationRollbackLeavesNoIdentityOrDependentRowsAndAllowsRetry(){
        String address=email();
        Proof rolledBack=tx.execute(s->{
            emails.registerNativeEmail(address);
            Proof p=proof(address);
            assertPendingRegistrationFootprint(address,p);
            s.setRollbackOnly();
            return p;
        });
        assertThat(rolledBack).isNotNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_user_account WHERE id=?",Integer.class,rolledBack.userId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_native_credential WHERE user_id=?",Integer.class,rolledBack.userId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_identity WHERE id=? OR active_lookup_hmac=?",Integer.class,rolledBack.identityId(),crypto.lookup(address))).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_verification_challenge WHERE id=? OR email_identity_id=?",Integer.class,rolledBack.challengeId(),rolledBack.identityId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_delivery_outbox WHERE challenge_id=? OR email_identity_id=?",Integer.class,rolledBack.challengeId(),rolledBack.identityId())).isZero();
        emails.registerNativeEmail(address);
        Proof fresh=proof(address);
        assertThat(fresh.userId()).isNotEqualTo(rolledBack.userId());
        assertPendingRegistrationFootprint(address,fresh);
        assertThatThrownBy(()->emails.confirmNativeRegistration(rolledBack.challengeId(),rolledBack.token(),PASSWORD)).isInstanceOf(SecurityException.class);
        emails.confirmNativeRegistration(fresh.challengeId(),fresh.token(),PASSWORD);
        assertThat(emails.matchesNativePassword(address,PASSWORD)).isTrue();
    }

    private void assertPendingRegistrationFootprint(String address,Proof p){
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_identity WHERE active_lookup_hmac=?",Integer.class,crypto.lookup(address))).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM public.iam_user_account u
            JOIN public.iam_email_identity e ON e.user_id=u.id
            JOIN public.iam_native_credential c ON c.user_id=u.id
            WHERE u.id=? AND u.status='PENDING' AND u.principal_kind='HUMAN'
              AND u.external_subject IS NULL AND e.id=? AND e.pending_owner_id=u.id
              AND e.lifecycle_state='PENDING' AND e.pending_reason='REGISTRATION'
              AND e.verified_at IS NULL AND c.status='PENDING' AND c.password_hash IS NULL
            """,Integer.class,p.userId(),p.identityId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_verification_challenge WHERE email_identity_id=? AND purpose='NATIVE_REGISTRATION'",Integer.class,p.identityId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_delivery_outbox WHERE email_identity_id=?",Integer.class,p.identityId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_delivery_outbox WHERE challenge_id=? AND state='PENDING'",Integer.class,p.challengeId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_org_membership WHERE user_id=?",Integer.class,p.userId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_native_session WHERE user_id=?",Integer.class,p.userId())).isZero();
    }

    @Test void suspendedAccountCannotMatchPassword(){
        String email=email(); emails.registerNativeEmail(email); Proof p=proof(email);
        emails.confirmNativeRegistration(p.challengeId(),p.token(),PASSWORD);
        jdbc.update("UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=?",p.userId());
        assertThat(emails.matchesNativePassword(email,PASSWORD)).isFalse();
    }

    private static final String NEW_PASSWORD="another strong test password";
    private Proof resetProof(String email){
        return jdbc.query("""
            SELECT e.user_id,e.id,c.id,c.token_envelope
            FROM public.iam_email_identity e JOIN public.iam_email_verification_challenge c
              ON c.email_identity_id=e.id
            WHERE e.active_lookup_hmac=? AND c.purpose='PASSWORD_RESET' AND c.consumed_at IS NULL
            ORDER BY c.created_at DESC,c.id DESC
            """,rs->{if(!rs.next())throw new AssertionError("Missing reset proof");
                return new Proof(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                    rs.getObject(3,UUID.class),crypto.decrypt(rs.getBytes(4)));},crypto.lookup(email));
    }
    private long generation(UUID userId){
        return jdbc.queryForObject("SELECT credential_version FROM public.iam_native_credential WHERE user_id=?",Long.class,userId);
    }
    private Proof activate(String email){
        emails.registerNativeEmail(email); Proof p=proof(email);
        emails.confirmNativeRegistration(p.challengeId(),p.token(),PASSWORD);return p;
    }
    @Test void passwordChangeRejectsWrongProofAndInvalidatesPendingReset(){
        String email=email(); Proof p=activate(email);
        emails.requestNativePasswordReset(email); Proof reset=resetProof(email);
        assertThatThrownBy(()->emails.changeNativePassword(email,"wrong",NEW_PASSWORD)).isInstanceOf(SecurityException.class);
        assertThat(generation(p.userId())).isEqualTo(1);
        emails.changeNativePassword(email,PASSWORD,NEW_PASSWORD);
        assertThat(generation(p.userId())).isEqualTo(2);
        assertThat(emails.matchesNativePassword(email,PASSWORD)).isFalse();
        assertThat(emails.matchesNativePassword(email,NEW_PASSWORD)).isTrue();
        assertThatThrownBy(()->emails.confirmNativePasswordReset(reset.challengeId(),reset.token(),PASSWORD)).isInstanceOf(SecurityException.class);
    }
    @Test void resetIsPurposeBoundSingleUseAndAtomic(){
        String email=email(); Proof p=activate(email);
        emails.requestNativePasswordReset(email); Proof reset=resetProof(email);
        emails.requestNativePasswordReset(email);
        assertThat(resetProof(email).challengeId()).isEqualTo(reset.challengeId());
        assertThatThrownBy(()->emails.verifyEmail(reset.challengeId(),reset.token())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->emails.confirmNativeRegistration(reset.challengeId(),reset.token(),NEW_PASSWORD)).isInstanceOf(SecurityException.class);
        tx.executeWithoutResult(s->{emails.confirmNativePasswordReset(reset.challengeId(),reset.token(),NEW_PASSWORD);s.setRollbackOnly();});
        assertThat(generation(p.userId())).isEqualTo(1);
        assertThat(resetProof(email).challengeId()).isEqualTo(reset.challengeId());
        emails.confirmNativePasswordReset(reset.challengeId(),reset.token(),NEW_PASSWORD);
        Timestamp consumed=jdbc.queryForObject("SELECT consumed_at FROM public.iam_email_verification_challenge WHERE id=?",Timestamp.class,reset.challengeId());
        Timestamp expires=jdbc.queryForObject("SELECT expires_at FROM public.iam_email_verification_challenge WHERE id=?",Timestamp.class,reset.challengeId());
        assertThat(consumed).isNotNull().isBefore(expires);
        assertThat(generation(p.userId())).isEqualTo(2);
        assertThat(emails.matchesNativePassword(email,NEW_PASSWORD)).isTrue();
        assertThat(emails.matchesNativePassword(email,PASSWORD)).isFalse();
        assertThatThrownBy(()->emails.confirmNativePasswordReset(reset.challengeId(),reset.token(),PASSWORD)).isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_verification_event WHERE challenge_id=? AND purpose='PASSWORD_RESET'",Integer.class,reset.challengeId())).isEqualTo(1);
    }
    @Test void resetRequestDoesNotProvisionOrAdoptOtherAccounts(){
        String absent=email(),checkout=email(),pending=email();
        var c=emails.findOrProvision(checkout);
        emails.registerNativeEmail(pending);Proof p=proof(pending);
        for(String address:java.util.List.of(absent,checkout,pending))emails.requestNativePasswordReset(address);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_identity WHERE active_lookup_hmac=?",Integer.class,crypto.lookup(absent))).isZero();
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM public.iam_email_verification_challenge ch
            JOIN public.iam_email_identity e ON e.id=ch.email_identity_id
            WHERE e.user_id IN (?,?) AND ch.purpose='PASSWORD_RESET'
            """,Integer.class,c.userId(),p.userId())).isZero();
    }
    @Test void concurrentResetOnlyOneWinner() throws Exception {
        String email=email();Proof p=activate(email);
        emails.requestNativePasswordReset(email);Proof reset=resetProof(email);
        var go=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{go.await(5,TimeUnit.SECONDS);try{emails.confirmNativePasswordReset(reset.challengeId(),reset.token(),NEW_PASSWORD);return true;}catch(SecurityException ex){return false;}});
            var b=pool.submit(()->{go.await(5,TimeUnit.SECONDS);try{emails.confirmNativePasswordReset(reset.challengeId(),reset.token(),"different strong password");return true;}catch(SecurityException ex){return false;}});
            go.countDown();
            boolean first=a.get(30,TimeUnit.SECONDS),second=b.get(30,TimeUnit.SECONDS);
            assertThat(first).isNotEqualTo(second);
            assertThat(emails.matchesNativePassword(email,first?NEW_PASSWORD:"different strong password")).isTrue();
        }
        assertThat(generation(p.userId())).isEqualTo(2);
    }
    @Test void expiredOrSuspendedResetCannotChangePassword(){
        String email=email();Proof p=activate(email);
        emails.requestNativePasswordReset(email);Proof reset=resetProof(email);
        var login=sessions.login(email,PASSWORD);
        jdbc.update("UPDATE public.iam_email_verification_challenge SET expires_at=? WHERE id=?",Timestamp.from(java.time.Instant.now().minusSeconds(1)),reset.challengeId());
        assertThatThrownBy(()->emails.confirmNativePasswordReset(reset.challengeId(),reset.token(),NEW_PASSWORD)).isInstanceOf(SecurityException.class);
        assertThat(generation(p.userId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT consumed_at FROM public.iam_email_verification_challenge WHERE id=?",Timestamp.class,reset.challengeId())).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_email_verification_event WHERE challenge_id=? AND purpose='PASSWORD_RESET'",Long.class,reset.challengeId())).isZero();
        assertThat(sessions.withActor(login.token(),VerifiedActor::userId)).isEqualTo(p.userId());
        emails.requestNativePasswordReset(email);Proof next=resetProof(email);
        jdbc.update("UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=?",p.userId());
        assertThatThrownBy(()->emails.confirmNativePasswordReset(next.challengeId(),next.token(),NEW_PASSWORD)).isInstanceOf(SecurityException.class);
        assertThat(generation(p.userId())).isEqualTo(1);
    }

    @Test void nativeSessionLoginLogoutAndActorScope(){
        String email=email();Proof p=activate(email);
        assertThatThrownBy(()->sessions.login(email,"wrong")).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->sessions.login(email(),"wrong")).isInstanceOf(SecurityException.class);
        var first=sessions.login(email,PASSWORD);
        var second=sessions.login(email,PASSWORD);
        assertThat(first.token()).isNotEqualTo(second.token());
        assertThat(first.toString()).doesNotContain(first.token());
        assertThat(sessions.withActor(first.token(),VerifiedActor::userId)).isEqualTo(p.userId());
        assertThat(sessions.withActor(first.token(),access::myTenants)).isEmpty();
        VerifiedActor escaped=sessions.withActor(first.token(),actor->actor);
        assertThatThrownBy(escaped::userId).isInstanceOf(SecurityException.class);
        sessions.logout(first.token());sessions.logout(first.token());
        assertThatThrownBy(()->sessions.withActor(first.token(),VerifiedActor::userId)).isInstanceOf(SecurityException.class);
        assertThat(sessions.withActor(second.token(),VerifiedActor::userId)).isEqualTo(p.userId());
    }

    @Test void changePasswordRevokesAllSessionsAndRejectsCrossAccount(){
        String email=email(), other=email();Proof p=activate(email);activate(other);
        var first=sessions.login(email,PASSWORD);var second=sessions.login(email,PASSWORD);
        assertThatThrownBy(()->sessions.changePassword(first.token(),other,PASSWORD,NEW_PASSWORD)).isInstanceOf(SecurityException.class);
        sessions.changePassword(first.token(),email,PASSWORD,NEW_PASSWORD);
        assertThatThrownBy(()->sessions.withActor(first.token(),VerifiedActor::userId)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->sessions.withActor(second.token(),VerifiedActor::userId)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->sessions.login(email,PASSWORD)).isInstanceOf(SecurityException.class);
        assertThat(sessions.withActor(sessions.login(email,NEW_PASSWORD).token(),VerifiedActor::userId)).isEqualTo(p.userId());
    }

    @Test void resetAndExpiryRejectSessions(){
        String email=email();Proof p=activate(email);
        var first=sessions.login(email,PASSWORD);
        emails.requestNativePasswordReset(email);Proof reset=resetProof(email);
        emails.confirmNativePasswordReset(reset.challengeId(),reset.token(),NEW_PASSWORD);
        assertThatThrownBy(()->sessions.withActor(first.token(),VerifiedActor::userId)).isInstanceOf(SecurityException.class);
        var next=sessions.login(email,NEW_PASSWORD);
        jdbc.update("""
            UPDATE public.iam_native_session SET created_at=?,last_activity_at=?
            WHERE user_id=? AND revoked_at IS NULL
            """,Timestamp.from(java.time.Instant.now().minusSeconds(4000)),Timestamp.from(java.time.Instant.now().minusSeconds(2000)),p.userId());
        assertThatThrownBy(()->sessions.withActor(next.token(),VerifiedActor::userId)).isInstanceOf(SecurityException.class);
    }

    @Test void logoutWaitsForAdmittedTransactionAndRejectsLaterCommands() throws Exception {
        String email=email();Proof p=activate(email);var login=sessions.login(email,PASSWORD);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var logoutStarted=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var command=pool.submit(()->sessions.withActor(login.token(),actor->{
                entered.countDown();
                try {if(!release.await(10,TimeUnit.SECONDS))throw new AssertionError("release timeout");}
                catch(InterruptedException ex){Thread.currentThread().interrupt();throw new AssertionError(ex);}
                return actor.userId();
            }));
            try {
                assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();
                var logout=pool.submit(()->{logoutStarted.countDown();sessions.logout(login.token());});
                assertThat(logoutStarted.await(5,TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(()->logout.get(200,TimeUnit.MILLISECONDS)).isInstanceOf(java.util.concurrent.TimeoutException.class);
                release.countDown();
                assertThat(command.get(15,TimeUnit.SECONDS)).isEqualTo(p.userId());
                logout.get(15,TimeUnit.SECONDS);
            } finally {release.countDown();}
        }
        assertThatThrownBy(()->sessions.withActor(login.token(),VerifiedActor::userId)).isInstanceOf(SecurityException.class);
    }

    @Test void nativeOwnerCreatesTenantAndNativeEmployeeJoinsWithExplicitGrant(){
        String ownerEmail=email(),employeeEmail=email();
        Proof owner=activate(ownerEmail), employee=activate(employeeEmail);
        var ownerLogin=sessions.login(ownerEmail,PASSWORD);
        var employeeLogin=sessions.login(employeeEmail,PASSWORD);
        UUID tenant=UUID.randomUUID(),otherTenant=UUID.randomUUID();
        var created=sessions.withActor(ownerLogin.token(),a->onboarding.createFirstTenant(a,tenant,"Native legal","Native shop","KZ"));
        assertThat(created.ownerUserId()).isEqualTo(owner.userId());
        var replay=sessions.withActor(ownerLogin.token(),a->onboarding.createFirstTenant(a,tenant,"Native legal","Native shop","KZ"));
        assertThat(replay).isEqualTo(created);
        assertThat(sessions.withActor(ownerLogin.token(),a->onboarding.createAdditionalTenant(a,otherTenant,"Other legal","Other shop","KZ")).tenantId()).isEqualTo(otherTenant);
        assertThat(sessions.withActor(employeeLogin.token(),access::myTenants)).isEmpty();
        var invited=sessions.withActorAndAccounts(ownerLogin.token(),java.util.Set.of(employee.userId()),
            a->enrollment.invite(a,tenant,employee.userId()));
        assertThat(invited.status()).isEqualTo("INVITED");
        assertThat(sessions.withActor(employeeLogin.token(),a->enrollment.accept(a,tenant)).status()).isEqualTo("ACTIVE");
        assertThatThrownBy(()->sessions.withActor(employeeLogin.token(),a->authorization.requireForCommand(a.userId(),tenant,DomainPermission.INVENTORY_STOCK_READ))).isInstanceOf(SecurityException.class);
        var role=sessions.withActor(ownerLogin.token(),a->roleCommands.createRole(a,tenant,"NATIVE_STOCK","Native stock"));
        sessions.withActor(ownerLogin.token(),a->{roleCommands.grant(a,tenant,role.id(),DomainPermission.INVENTORY_STOCK_READ);return null;});
        sessions.withActorAndAccounts(ownerLogin.token(),java.util.Set.of(employee.userId()),a->{roleCommands.assign(a,tenant,employee.userId(),role.id());return null;});
        boolean admitted=sessions.withActor(employeeLogin.token(),a->authorization.requireForCommand(a.userId(),tenant,DomainPermission.INVENTORY_STOCK_READ).validForCurrentTransaction());
        assertThat(admitted).isTrue();
        assertThatThrownBy(()->sessions.withActor(employeeLogin.token(),a->authorization.requireForCommand(a.userId(),otherTenant,DomainPermission.INVENTORY_STOCK_READ))).isInstanceOf(SecurityException.class);
        sessions.logout(employeeLogin.token());
        assertThatThrownBy(()->sessions.withActor(employeeLogin.token(),a->authorization.requireForCommand(a.userId(),tenant,DomainPermission.INVENTORY_STOCK_READ))).isInstanceOf(SecurityException.class);
    }

    @Test void checkoutOnlyAndUnboundActorCannotUseNativeOnboarding(){
        String email=email();Proof p=activate(email);
        assertThatThrownBy(()->onboarding.createFirstTenant(new VerifiedActor(p.userId(),java.time.Instant.now().plusSeconds(120)),UUID.randomUUID(),"Legal","Shop","KZ")).isInstanceOf(SecurityException.class);
        String checkout=email();var c=emails.findOrProvision(checkout);
        emails.queueVerification(c.identityId());
        var proof=jdbc.query("""
            SELECT id,token_envelope FROM public.iam_email_verification_challenge
            WHERE email_identity_id=? AND purpose='CHECKOUT'
            """,rs->{if(!rs.next())throw new AssertionError("missing checkout proof");
            return new Proof(c.userId(),c.identityId(),rs.getObject(1,UUID.class),crypto.decrypt(rs.getBytes(2)));},c.identityId());
        emails.verifyEmail(proof.challengeId(),proof.token());
        assertThatThrownBy(()->onboarding.createFirstTenant(new VerifiedActor(c.userId(),java.time.Instant.now().plusSeconds(120)),UUID.randomUUID(),"Legal","Shop","KZ")).isInstanceOf(SecurityException.class);
    }

    @Test void sessionInventoryAndRemoteRevocationAreAccountScoped(){
        String email=email(), other=email();activate(email);activate(other);
        var first=sessions.login(email,PASSWORD);
        var second=sessions.login(email,PASSWORD);
        var foreign=sessions.login(other,PASSWORD);
        var own=sessions.mySessions(first.token());
        assertThat(own).hasSize(2);
        assertThat(own.stream().filter(NativeSessionService.SessionView::current).count()).isEqualTo(1);
        UUID otherSession=own.stream().filter(v->!v.current()).findFirst().orElseThrow().id();
        UUID foreignId=sessions.mySessions(foreign.token()).getFirst().id();
        assertThatThrownBy(()->sessions.revokeOwnSession(first.token(),foreignId)).isInstanceOf(SecurityException.class);
        sessions.revokeOwnSession(first.token(),otherSession);
        sessions.revokeOwnSession(first.token(),otherSession);
        assertThat(sessions.mySessions(first.token())).hasSize(1);
        assertThatThrownBy(()->sessions.withActor(second.token(),VerifiedActor::userId)).isInstanceOf(SecurityException.class);
        assertThat(sessions.mySessions(foreign.token())).hasSize(1);
        sessions.logoutAll(first.token());
        assertThatThrownBy(()->sessions.mySessions(first.token())).isInstanceOf(SecurityException.class);
    }

    private Proof changeProof(String address){
        return jdbc.query("""
            SELECT e.user_id,e.id,c.id,c.token_envelope
            FROM public.iam_email_identity e JOIN public.iam_email_verification_challenge c
              ON c.email_identity_id=e.id
            WHERE e.active_lookup_hmac=? AND c.purpose='CHANGE_EMAIL' AND c.consumed_at IS NULL
            ORDER BY c.created_at DESC,c.id DESC
            """,rs->{if(!rs.next())throw new AssertionError("Missing change proof");
                return new Proof(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                    rs.getObject(3,UUID.class),crypto.decrypt(rs.getBytes(4)));},crypto.lookup(address));
    }

    @Test void nativeEmailChangePreservesIdentityAndRevokesOldSessionsAndReset(){
        String old=email(),next=email(),cancelled=email(),foreign=email();
        Proof p=activate(old);activate(foreign);
        var login=sessions.login(old,PASSWORD);
        emails.requestNativePasswordReset(old);Proof reset=resetProof(old);
        assertThatThrownBy(()->sessions.requestEmailChange(login.token(),foreign)).isInstanceOf(SecurityException.class);
        sessions.requestEmailChange(login.token(),cancelled);Proof cancelledProof=changeProof(cancelled);
        sessions.cancelEmailChange(login.token());
        assertThat(jdbc.queryForObject("SELECT state FROM public.iam_email_delivery_outbox WHERE challenge_id=?",String.class,cancelledProof.challengeId())).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT consumed_at FROM public.iam_email_verification_challenge WHERE id=?",Timestamp.class,cancelledProof.challengeId())).isNotNull();
        assertThatThrownBy(()->sessions.confirmEmailChange(login.token(),cancelledProof.challengeId(),cancelledProof.token())).isInstanceOf(SecurityException.class);
        sessions.requestEmailChange(login.token(),next);Proof change=changeProof(next);
        assertThat(emails.matchesNativePassword(old,PASSWORD)).isTrue();
        assertThat(emails.matchesNativePassword(next,PASSWORD)).isFalse();
        assertThatThrownBy(()->emails.verifyEmail(change.challengeId(),change.token())).isInstanceOf(SecurityException.class);
        sessions.confirmEmailChange(login.token(),change.challengeId(),change.token());
        assertThat(generation(p.userId())).isEqualTo(2);
        assertThatThrownBy(()->sessions.withActor(login.token(),VerifiedActor::userId)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->emails.confirmNativePasswordReset(reset.challengeId(),reset.token(),NEW_PASSWORD)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->sessions.login(old,PASSWORD)).isInstanceOf(SecurityException.class);
        UUID sameUser=sessions.withActor(sessions.login(next,PASSWORD).token(),VerifiedActor::userId);
        assertThat(sameUser).isEqualTo(p.userId());
        assertThat(jdbc.queryForObject("SELECT lifecycle_state FROM public.iam_email_identity WHERE id=?",String.class,p.identityId())).isEqualTo("HISTORICAL");
    }

    @Test void nativeProfileInitializeUpdateAndVersionConflict(){
        String email=email();Proof p=activate(email);var login=sessions.login(email,PASSWORD);
        assertThatThrownBy(()->sessions.withActor(login.token(),profiles::myProfile))
                .isInstanceOf(IamProfileException.class);
        var created=sessions.withActor(login.token(),a->profiles.saveOwnProfile(a,"Native profile",null,0));
        assertThat(created.userId()).isEqualTo(p.userId());
        var updated=sessions.withActor(login.token(),a->profiles.saveOwnProfile(a,"Updated",null,created.rowVersion()));
        assertThat(updated.rowVersion()).isEqualTo(created.rowVersion()+1);
        assertThatThrownBy(()->sessions.withActor(login.token(),a->profiles.saveOwnProfile(a,"Stale",null,created.rowVersion())))
            .isInstanceOfSatisfying(IamProfileException.class,ex->assertThat(ex.code()).isEqualTo(IamProfileException.Code.PROFILE_VERSION_CONFLICT));
        var read=sessions.withActor(login.token(),profiles::myProfile);
        assertThat(read).isEqualTo(updated);
    }

    @Test void nativeOwnershipTransferPreservesOneOwner(){
        String first=email(),second=email();Proof old=activate(first),next=activate(second);
        var a=sessions.login(first,PASSWORD);var b=sessions.login(second,PASSWORD);
        UUID tenant=UUID.randomUUID();
        var created=sessions.withActor(a.token(),actor->onboarding.createFirstTenant(actor,tenant,"Transfer legal","Transfer shop","KZ"));
        sessions.withActorAndAccounts(a.token(),java.util.Set.of(next.userId()),actor->enrollment.invite(actor,tenant,next.userId()));
        sessions.withActor(b.token(),actor->enrollment.accept(actor,tenant));
        var request=sessions.withActorAndAccounts(a.token(),java.util.Set.of(next.userId()),actor->ownership.requestTransfer(actor,tenant,next.userId()));
        var accepted=sessions.withActorAndAccounts(b.token(),java.util.Set.of(old.userId()),actor->ownership.acceptTransfer(actor,tenant,request.id()));
        assertThat(accepted.state()).isEqualTo("ACCEPTED");
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM public.iam_org_membership WHERE organization_id=? AND role='OWNER' AND status='ACTIVE'
            """,Integer.class,created.organizationId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            SELECT role FROM public.iam_org_membership WHERE organization_id=? AND user_id=?
            """,String.class,created.organizationId(),next.userId())).isEqualTo("OWNER");
    }

    /** Fixture only: existing trusted OIDC administrator, not a Native admin grant. */
    private VerifiedActor lifecycleAdmin(){
        UUID id=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),"oidc-lifecycle-"+UUID.randomUUID(),"Admin")).getId();
        jdbc.update("""
            INSERT INTO public.iam_global_role_assignment(id,user_id,role,granted_at)
            VALUES (?,?,'PLATFORM_ADMIN',?)
            """,UUID.randomUUID(),id,Timestamp.from(java.time.Instant.now()));
        return new VerifiedActor(id,java.time.Instant.now().plusSeconds(300));
    }

    @Test void nativeSuspensionRestoreAndDeletionNeverResurrectAccess(){
        String email=email(),next=email();Proof p=activate(email);
        VerifiedActor admin=lifecycleAdmin();
        var first=sessions.login(email,PASSWORD);
        var second=sessions.login(email,PASSWORD);
        sessions.withActor(first.token(),a->profiles.saveOwnProfile(a,"Lifecycle profile",null,0));
        emails.requestNativePasswordReset(email);Proof reset=resetProof(email);
        sessions.requestEmailChange(first.token(),next);Proof change=changeProof(next);
        accountStatus.suspendAccount(admin,p.userId());
        accountStatus.suspendAccount(admin,p.userId());
        assertThat(status(p.userId())).isEqualTo("SUSPENDED");
        assertThat(generation(p.userId())).isEqualTo(2);
        assertThatThrownBy(()->sessions.login(email,PASSWORD))
            .isInstanceOfSatisfying(IamAccessException.class,ex->assertThat(ex.code()).isEqualTo(IamAccessException.Code.INVALID_CREDENTIALS));
        assertThatThrownBy(()->sessions.mySessions(first.token())).isInstanceOf(SecurityException.class);
        accountStatus.restoreAccount(admin,p.userId());
        accountStatus.restoreAccount(admin,p.userId());
        assertThat(status(p.userId())).isEqualTo("ACTIVE");
        assertThatThrownBy(()->sessions.mySessions(first.token())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->sessions.mySessions(second.token())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->emails.confirmNativePasswordReset(reset.challengeId(),reset.token(),NEW_PASSWORD)).isInstanceOf(SecurityException.class);
        var fresh=sessions.login(email,PASSWORD);
        assertThatThrownBy(()->sessions.confirmEmailChange(fresh.token(),change.challengeId(),change.token())).isInstanceOf(SecurityException.class);
        var read=sessions.withActor(fresh.token(),profiles::myProfile);
        assertThat(read.displayName()).isEqualTo("Lifecycle profile");
        String key="delete-"+UUID.randomUUID();
        deletion.deleteAccount(admin,p.userId(),key);
        deletion.deleteAccount(admin,p.userId(),key);
        assertThat(status(p.userId())).isEqualTo("DELETED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_native_session WHERE user_id=?",Integer.class,p.userId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_native_credential WHERE user_id=?",Integer.class,p.userId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM iam_pii.user_profile_secret WHERE user_id=?",Integer.class,p.userId())).isZero();
        assertThat(jdbc.queryForObject("SELECT lifecycle_state FROM public.iam_email_identity WHERE id=?",String.class,p.identityId())).isEqualTo("HISTORICAL");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_account_deletion_event WHERE target_user_id=?",Integer.class,p.userId())).isEqualTo(1);
        assertThatThrownBy(()->sessions.mySessions(fresh.token())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->accountStatus.restoreAccount(admin,p.userId())).isInstanceOf(IamLifecycleException.class);
        assertThatThrownBy(()->deletion.deleteAccount(admin,p.userId(),"different-"+UUID.randomUUID())).isInstanceOf(IamLifecycleException.class);
        assertThatThrownBy(()->sessions.login(email,PASSWORD)).isInstanceOf(SecurityException.class);
    }

    @Test void deletionRequestKeyCannotEraseAnotherAccount(){
        String firstEmail=email(),secondEmail=email();
        Proof first=activate(firstEmail),second=activate(secondEmail);
        VerifiedActor admin=lifecycleAdmin();
        var session=sessions.login(secondEmail,PASSWORD);
        emails.requestNativePasswordReset(secondEmail);
        Proof reset=resetProof(secondEmail);
        String key="delete-bound-"+UUID.randomUUID();
        deletion.deleteAccount(admin,first.userId(),key);
        deletion.deleteAccount(admin,first.userId(),key);
        assertThatThrownBy(()->deletion.deleteAccount(admin,second.userId(),key))
            .isInstanceOfSatisfying(IamLifecycleException.class,e->assertThat(e.code())
                .isEqualTo(IamLifecycleException.Code.DELETION_REQUEST_CONFLICT));
        assertThat(status(second.userId())).isEqualTo("ACTIVE");
        assertThat(generation(second.userId())).isEqualTo(1);
        assertThat(sessions.withActor(session.token(),VerifiedActor::userId)).isEqualTo(second.userId());
        assertThat(jdbc.queryForObject("SELECT consumed_at FROM public.iam_email_verification_challenge WHERE id=?",
            Timestamp.class,reset.challengeId())).isNull();
        assertThat(jdbc.queryForObject("SELECT lifecycle_state FROM public.iam_email_identity WHERE id=?",
            String.class,second.identityId())).isEqualTo("CURRENT");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_account_deletion_event WHERE target_user_id=?",
            Long.class,second.userId())).isZero();
    }

    @Test void nativeOwnerMustTransferBeforeGlobalSuspensionOrDeletion(){
        String email=email();Proof p=activate(email);var login=sessions.login(email,PASSWORD);
        var admin=lifecycleAdmin();
        UUID tenant=UUID.randomUUID();
        sessions.withActor(login.token(),a->onboarding.createFirstTenant(a,tenant,"Protected legal","Protected shop","KZ"));
        assertThatThrownBy(()->accountStatus.suspendAccount(admin,p.userId()))
            .isInstanceOfSatisfying(IamAccessException.class,ex->assertThat(ex.code()).isEqualTo(IamAccessException.Code.OWNER_TRANSFER_REQUIRED));
        assertThatThrownBy(()->deletion.deleteAccount(admin,p.userId(),"protected-"+UUID.randomUUID()))
            .isInstanceOfSatisfying(IamAccessException.class,ex->assertThat(ex.code()).isEqualTo(IamAccessException.Code.OWNER_TRANSFER_REQUIRED));
        assertThat(status(p.userId())).isEqualTo("ACTIVE");
        UUID admitted=sessions.withActor(login.token(),VerifiedActor::userId);
        assertThat(admitted).isEqualTo(p.userId());
    }

    @Test void cookiePreflightDoesNotExtendSessionAndCannotBypassRevocation(){
        String email=email();Proof p=activate(email);
        var login=sessions.login(email,PASSWORD);
        Timestamp before=jdbc.queryForObject("SELECT last_activity_at FROM public.iam_native_session WHERE user_id=?",Timestamp.class,p.userId());
        sessions.verifySessionCookie(login.token());
        assertThat(jdbc.queryForObject("SELECT last_activity_at FROM public.iam_native_session WHERE user_id=?",Timestamp.class,p.userId())).isEqualTo(before);
        sessions.logout(login.token());
        assertThatThrownBy(()->sessions.verifySessionCookie(login.token())).isInstanceOf(IamAccessException.class);
        assertThatThrownBy(()->sessions.withActor(login.token(),VerifiedActor::userId)).isInstanceOf(IamAccessException.class);
    }

    @Test void concurrentRateAdmissionSharesOneIdentityBudgetAcrossOperations() throws Exception {
        String address=email();
        long window=java.time.Instant.now().getEpochSecond()/60+2;
        // Same synthetic fixed-window fixture as the failed-login quota test.
        jdbc.update("UPDATE public.iam_native_auth_rate SET window_start=?,attempts=0",window);
        try {
            var go=new CountDownLatch(1);
            try(var pool=Executors.newFixedThreadPool(8)){
                var futures=new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();
                for(int i=0;i<8;i++){
                    final int index=i;
                    futures.add(pool.submit(()->{
                        if(!go.await(5,TimeUnit.SECONDS))throw new AssertionError("start timeout");
                        return limits.acquire(index%2==0?NativeAuthRateLimiter.Operation.LOGIN:
                            NativeAuthRateLimiter.Operation.REGISTER,"192.0.2.32",address);
                    }));
                }
                go.countDown();
                int admitted=0;
                for(var future:futures)if(future.get(30,TimeUnit.SECONDS))admitted++;
                assertThat(admitted).isEqualTo(5);
            }
            for(String scope:java.util.List.of("GLOBAL","SOURCE","SUBJECT")){
                assertThat(jdbc.queryForObject("SELECT sum(attempts) FROM public.iam_native_auth_rate WHERE scope=?",Long.class,scope)).isEqualTo(5L);
            }
            assertThat(limits.acquire(NativeAuthRateLimiter.Operation.RESET_REQUEST,"192.0.2.33",address)).isFalse();
        } finally {
            jdbc.update("UPDATE public.iam_native_auth_rate SET window_start=0,attempts=0");
        }
    }

    @Test void failedLoginAttemptsCommitQuotaOutsideCredentialTransaction(){
        String email=email();
        var request=new org.springframework.mock.web.MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.31");
        // Synthetic fixed-window test: push existing counters into a known
        // future window to avoid wall-clock boundary flakes. Restore afterwards.
        // Tests share the Spring context, not parallel fixture mutation.
        long window=java.time.Instant.now().getEpochSecond()/60+2;
        jdbc.update("UPDATE public.iam_native_auth_rate SET window_start=?,attempts=0",window);
        try {
            for(int i=0;i<5;i++)assertThatThrownBy(()->ingress.login(request,email,"wrong"))
                .isInstanceOf(IamAccessException.class);
            assertThatThrownBy(()->ingress.login(request,email,"wrong")).isInstanceOf(NativeRateLimitException.class);
            assertThat(jdbc.queryForObject("SELECT attempts FROM public.iam_native_auth_rate WHERE scope='GLOBAL' AND bucket=0",Integer.class)).isEqualTo(5);
        } finally {
            jdbc.update("UPDATE public.iam_native_auth_rate SET window_start=0,attempts=0");
        }
    }
}
