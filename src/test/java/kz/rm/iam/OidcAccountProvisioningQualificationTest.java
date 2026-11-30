package kz.rm.iam;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.context.TestPropertySource;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@Import(OidcAccountProvisioningQualificationTest.SignedIssuer.class)
@TestPropertySource(properties={
    "rm.iam.oidc-provisioning.enabled=true",
    "rm.iam.oidc-provisioning.history-reconciled=true",
    "rm.iam.oidc-provisioning.human-client-id=rm-registration-web",
    "rm.security.oidc.issuer=https://registration.example.test/realms/rm",
    "rm.security.oidc.audience=rm-api",
    "RM_IAM_OIDC_REGISTRATION_KEY_BASE64=AwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwM=",
    "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
})
class OidcAccountProvisioningQualificationTest {
    private static final String ISSUER="https://registration.example.test/realms/rm";
    private static final String CLIENT="rm-registration-web";
    @TestConfiguration(proxyBeanMethods=false)
    static class SignedIssuer {
        static final KeyPair KEYS=keys();
        @Bean JwtDecoder registrationTestDecoder(){
            var decoder=NimbusJwtDecoder.withPublicKey((RSAPublicKey)KEYS.getPublic()).build();
            OidcJwtConfiguration.configureValidation(decoder,ISSUER,"rm-api");
            return decoder;
        }
    }
    @Autowired OidcAccountProvisioningService registration;
    @Autowired JwtDecoder decoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountRepository users;
    @Autowired GlobalAccountDeletionService deletion;
    @Autowired GlobalAccountStatusService accountStatus;
    @Autowired EmailIdentityService emails;
    @Autowired EmailIdentityCrypto crypto;
    @Autowired SelfServiceTenantOnboardingService onboarding;
    @Autowired MyAccessService access;
    @Autowired VerifiedTenantRoleCommands roles;
    private static KeyPair keys(){
        try{var g=KeyPairGenerator.getInstance("RSA");g.initialize(2048);return g.generateKeyPair();}
        catch(GeneralSecurityException ex){throw new IllegalStateException(ex);}
    }
    private static String token(String subject){
        return token(subject,ISSUER,"rm-api",CLIENT,"Bearer",600,SignedIssuer.KEYS.getPrivate());
    }
    private static String token(String sub,String iss,String aud,String client,String typ,int seconds,PrivateKey key){
        try{
            long now=Instant.now().getEpochSecond();
            var enc=Base64.getUrlEncoder().withoutPadding();
            String head="{\"alg\":\"RS256\",\"typ\":\"JWT\"}";
            String body="{\"iss\":\""+iss+"\",\"aud\":[\""+aud+"\"],\"sub\":\""+sub+
                "\",\"azp\":\""+client+"\",\"typ\":\""+typ+
                "\",\"iat\":"+(now-10)+",\"exp\":"+(now+seconds)+",\"email\":\"untrusted@example.kz\",\"realm_access\":{\"roles\":[\"PLATFORM_ADMIN\"]}}";
            String payload=enc.encodeToString(head.getBytes(StandardCharsets.UTF_8))+"."+
                enc.encodeToString(body.getBytes(StandardCharsets.UTF_8));
            var signer=Signature.getInstance("SHA256withRSA");signer.initSign(key);
            signer.update(payload.getBytes(StandardCharsets.US_ASCII));
            return payload+"."+enc.encodeToString(signer.sign());
        }catch(GeneralSecurityException ex){throw new IllegalStateException(ex);}
    }
    private static String subject(){return "registration-"+UUID.randomUUID();}
    private OidcActorResolver resolver(){return new OidcActorResolver(decoder,users);}
    private VerifiedActor admin(){
        String sub=subject();UUID id=UUID.randomUUID();
        users.saveAndFlush(new UserAccountEntity(id,sub,"Operator fixture"));
        jdbc.update("""
                INSERT INTO public.iam_global_role_assignment (id,user_id,role,granted_at)
                VALUES (?,?,'PLATFORM_ADMIN',?)
                """,UUID.randomUUID(),id,Timestamp.from(Instant.now()));
        var operator=resolver().resolve(token(sub));
        reconcile(operator);
        return operator;
    }
    private void reconcile(VerifiedActor operator){
        for(int i=0;i<1000;i++){
            if(!registration.reconcileRetiredSubjects(operator,100).pending())return;
        }
        throw new AssertionError("History reconciliation did not converge");
    }
    private int accounts(String subject){
        return jdbc.queryForObject("SELECT count(*) FROM public.iam_user_account WHERE external_subject=?",Integer.class,subject);
    }
    private int receipts(UUID id){
        return jdbc.queryForObject("SELECT count(*) FROM public.iam_oidc_registration_receipt WHERE account_id=?",Integer.class,id);
    }
    @Test void signedRegistrationThenLoginEmailAndFirstEnterprise(){
        var operator=admin();String sub=subject(),bearer=token(sub);
        assertThatThrownBy(()->resolver().resolve(bearer)).isInstanceOf(SecurityException.class);
        assertThat(accounts(sub)).isZero();
        var receipt=registration.approve(operator,bearer);
        assertThat(registration.approve(operator,bearer)).isEqualTo(receipt);
        assertThat(accounts(sub)).isEqualTo(1);assertThat(receipts(receipt.accountId())).isEqualTo(1);
        var actor=resolver().resolve(bearer);
        assertThat(actor.userId()).isEqualTo(receipt.accountId());
        assertThat(access.myTenants(actor)).isEmpty();
        assertThat(access.myGlobalRoles(actor)).isEmpty();
        assertThat(emails.myVerificationStatus(actor).emailVerified()).isFalse();
        UUID tenant=UUID.randomUUID();
        assertThatThrownBy(()->onboarding.createFirstTenant(actor,tenant,"New LLP","New","KZ"))
            .isInstanceOf(SecurityException.class);
        String email=subject()+"@example.kz";
        emails.requestInitialVerification(actor,email);
        var proof=jdbc.query("""
                SELECT c.id,c.token_envelope FROM public.iam_email_verification_challenge c
                JOIN public.iam_email_identity e ON e.id=c.email_identity_id
                WHERE e.user_id=? AND c.purpose='REGISTRATION'
                """,rs->rs.next()?new Object[]{rs.getObject(1,UUID.class),rs.getBytes(2)}:null,actor.userId());
        assertThat(proof).isNotNull();
        assertThat(emails.verifyRegistration((UUID)proof[0],crypto.decrypt((byte[])proof[1]))).isTrue();
        onboarding.createFirstTenant(actor,tenant,"New LLP","New","KZ");
        assertThat(access.myEffectiveAccess(actor,tenant).permissions()).containsExactly(DomainPermission.TENANT_RBAC_MANAGE);
        var role=roles.createRole(actor,tenant,"SELLER","Seller");
        roles.grant(actor,tenant,role.id(),DomainPermission.SALES_ORDER_READ);
        roles.assignOwnWorkingRole(actor,tenant,role.id());
        assertThat(access.myEffectiveAccess(actor,tenant).permissions()).containsExactlyInAnyOrder(
            DomainPermission.TENANT_RBAC_MANAGE,DomainPermission.SALES_ORDER_READ);
    }
    @Test void rejectsInvalidProofsAndNonAdministratorWithoutCreatingAccount(){
        var operator=admin();String sub=subject();
        String ordinary=subject();users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),ordinary,"Ordinary"));
        var human=resolver().resolve(token(ordinary));
        assertThatThrownBy(()->registration.approve(human,token(sub))).isInstanceOf(SecurityException.class);
        for(String proof:java.util.List.of(
            token(sub,"https://foreign.example.test","rm-api",CLIENT,"Bearer",600,SignedIssuer.KEYS.getPrivate()),
            token(sub,ISSUER,"foreign-api",CLIENT,"Bearer",600,SignedIssuer.KEYS.getPrivate()),
            token(sub,ISSUER,"rm-api","rm-service","Bearer",600,SignedIssuer.KEYS.getPrivate()),
            token(sub,ISSUER,"rm-api",CLIENT,"ID",600,SignedIssuer.KEYS.getPrivate()),
            token(sub,ISSUER,"rm-api",CLIENT,"Bearer",-300,SignedIssuer.KEYS.getPrivate()),
            token(sub,ISSUER,"rm-api",CLIENT,"Bearer",3600,SignedIssuer.KEYS.getPrivate()),
            token(sub,ISSUER,"rm-api",CLIENT,"Bearer",600,keys().getPrivate()))){
            assertThatThrownBy(()->registration.approve(operator,proof)).isInstanceOf(SecurityException.class);
            assertThat(accounts(sub)).isZero();
        }
        assertThatThrownBy(()->registration.approve(operator,token(ordinary))).isInstanceOf(SecurityException.class);
        assertThat(accounts(ordinary)).isEqualTo(1);
    }
    @Test void suspensionAndDeletionCannotBeUndoneByRegistrationReplay(){
        var operator=admin();String sub=subject(),bearer=token(sub);
        var receipt=registration.approve(operator,bearer);
        accountStatus.suspendAccount(operator,receipt.accountId());
        assertThatThrownBy(()->registration.approve(operator,bearer)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->resolver().resolve(bearer)).isInstanceOf(SecurityException.class);
        accountStatus.restoreAccount(operator,receipt.accountId());
        assertThat(registration.approve(operator,bearer)).isEqualTo(receipt);
        deletion.deleteAccount(operator,receipt.accountId(),"delete-"+UUID.randomUUID());
        assertThatThrownBy(()->registration.approve(operator,bearer)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->resolver().resolve(bearer)).isInstanceOf(SecurityException.class);
        assertThat(accounts(sub)).isZero();assertThat(receipts(receipt.accountId())).isEqualTo(1);
        assertThat(users.findById(receipt.accountId()).orElseThrow().getStatus()).isEqualTo(UserAccountEntity.Status.DELETED);
    }
    @Test void legacyDeletedSubjectCannotObtainNewRegistrationEvenAfterAcknowledgement(){
        var operator=admin();String sub=subject();UUID id=UUID.randomUUID();
        users.saveAndFlush(new UserAccountEntity(id,sub,"Legacy"));
        deletion.deleteAccount(operator,id,"delete-"+UUID.randomUUID());
        jdbc.update("""
            UPDATE public.iam_deletion_oidc_revocation_outbox SET state='ACKNOWLEDGED',acknowledged_at=?
            WHERE target_user_id=?
            """,Timestamp.from(Instant.now()),id);
        assertThatThrownBy(()->registration.approve(operator,token(sub))).isInstanceOf(SecurityException.class);
        reconcile(operator);
        assertThatThrownBy(()->registration.approve(operator,token(sub))).isInstanceOf(SecurityException.class);
        assertThat(accounts(sub)).isZero();assertThat(receipts(id)).isZero();
    }
    @Test void concurrentSameSubjectApprovalCreatesOneAccountAndReceipt() throws Exception{
        var operator=admin();String sub=subject(),bearer=token(sub);
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            Callable<OidcAccountProvisioningService.Receipt> call=()->{
                if(!start.await(10,TimeUnit.SECONDS))throw new AssertionError("start timeout");
                return registration.approve(operator,bearer);
            };
            var a=pool.submit(call);var b=pool.submit(call);start.countDown();
            var first=a.get(30,TimeUnit.SECONDS);
            assertThat(b.get(30,TimeUnit.SECONDS)).isEqualTo(first);
            assertThat(accounts(sub)).isEqualTo(1);assertThat(receipts(first.accountId())).isEqualTo(1);
        }
    }

    @Test void newDeletionRequiresBoundedReconciliationAndIndexedDenialSurvivesAcknowledgedPurge(){
        var operator=admin();
        String retiredA=subject(),retiredB=subject(),newSubject=subject();
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        users.saveAndFlush(new UserAccountEntity(a,retiredA,"Legacy A"));
        users.saveAndFlush(new UserAccountEntity(b,retiredB,"Legacy B"));
        deletion.deleteAccount(operator,a,"delete-"+UUID.randomUUID());
        deletion.deleteAccount(operator,b,"delete-"+UUID.randomUUID());
        assertThatThrownBy(()->registration.approve(operator,token(newSubject)))
            .hasMessage("OIDC registration history requires reconciliation");
        assertThat(accounts(newSubject)).isZero();
        assertThatThrownBy(()->registration.reconcileRetiredSubjects(operator,0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->registration.reconcileRetiredSubjects(operator,501)).isInstanceOf(IllegalArgumentException.class);
        assertThat(registration.reconcileRetiredSubjects(operator,1))
            .isEqualTo(new OidcAccountProvisioningService.HistoryProgress(1,true));
        assertThat(registration.reconcileRetiredSubjects(operator,1))
            .isEqualTo(new OidcAccountProvisioningService.HistoryProgress(1,false));
        assertThat(registration.reconcileRetiredSubjects(operator,1))
            .isEqualTo(new OidcAccountProvisioningService.HistoryProgress(0,false));
        jdbc.update("""
            UPDATE public.iam_deletion_oidc_revocation_outbox SET state='ACKNOWLEDGED',acknowledged_at=?
            WHERE target_user_id IN (?,?)
            """,Timestamp.from(Instant.now()),a,b);
        assertThat(jdbc.update("DELETE FROM public.iam_deletion_oidc_revocation_outbox WHERE target_user_id IN (?,?)",a,b))
            .isEqualTo(2);
        assertThatThrownBy(()->registration.approve(operator,token(retiredA))).hasMessage("OIDC registration unavailable");
        assertThatThrownBy(()->registration.approve(operator,token(retiredB))).hasMessage("OIDC registration unavailable");
        assertThat(accounts(retiredA)).isZero();assertThat(accounts(retiredB)).isZero();
        assertThat(registration.approve(operator,token(newSubject)).accountId()).isNotNull();
    }

    @Test void postgresUnindexedOutboxCannotBeErasedAndRetirementIndexIsImmutable(){
        org.junit.jupiter.api.Assumptions.assumeTrue(Boolean.TRUE.equals(jdbc.execute(
            (org.springframework.jdbc.core.ConnectionCallback<Boolean>)c->c.getMetaData().getDatabaseProductName()
                .toLowerCase(java.util.Locale.ROOT).contains("postgresql"))));
        var operator=admin();String sub=subject();UUID id=UUID.randomUUID();
        users.saveAndFlush(new UserAccountEntity(id,sub,"Legacy"));
        deletion.deleteAccount(operator,id,"delete-"+UUID.randomUUID());
        UUID event=jdbc.queryForObject("""
            SELECT deletion_event_id FROM public.iam_deletion_oidc_revocation_outbox WHERE target_user_id=?
            """,UUID.class,id);
        jdbc.update("""
            UPDATE public.iam_deletion_oidc_revocation_outbox SET state='ACKNOWLEDGED',acknowledged_at=?
            WHERE deletion_event_id=?
            """,Timestamp.from(Instant.now()),event);
        assertThatThrownBy(()->jdbc.update("DELETE FROM public.iam_deletion_oidc_revocation_outbox WHERE deletion_event_id=?",event))
            .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE public.iam_deletion_oidc_revocation_outbox SET provider_subject_envelope=? WHERE deletion_event_id=?",
            crypto.encryptOidcSubject(subject()),event)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        reconcile(operator);
        assertThatThrownBy(()->jdbc.update("DELETE FROM public.iam_oidc_retired_subject WHERE deletion_event_id=?",event))
            .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->jdbc.update("UPDATE public.iam_oidc_retired_subject SET subject_fingerprint=? WHERE deletion_event_id=?",
            "0".repeat(64),event)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(()->jdbc.execute("TRUNCATE public.iam_oidc_retired_subject"))
            .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(jdbc.update("DELETE FROM public.iam_deletion_oidc_revocation_outbox WHERE deletion_event_id=?",event)).isEqualTo(1);
        assertThatThrownBy(()->registration.approve(operator,token(sub))).hasMessage("OIDC registration unavailable");
    }
}
