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
@Import(OidcAtomicRetirementQualificationTest.SignedIssuer.class)
@TestPropertySource(properties={
    "rm.iam.oidc-provisioning.enabled=true",
    "rm.iam.oidc-retirement.atomic-write-enabled=true",
    "rm.iam.oidc-provisioning.history-reconciled=true",
    "rm.iam.oidc-provisioning.human-client-id=rm-registration-web",
    "rm.security.oidc.issuer=https://registration.example.test/realms/rm",
    "rm.security.oidc.audience=rm-api",
    "RM_IAM_OIDC_REGISTRATION_KEY_BASE64=AwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwMDAwM=",
    "RM_KMS_ROOT_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_ENCRYPTION_KEY_BASE64=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "RM_IAM_EMAIL_LOOKUP_KEY_BASE64=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
})
class OidcAtomicRetirementQualificationTest {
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
    @Test void atomicDeletionDeniesRetiredSubjectWithoutBlockingUnrelatedRegistration(){
        var operator=admin();String retired=subject(),fresh=subject();
        UUID id=UUID.randomUUID();
        users.saveAndFlush(new UserAccountEntity(id,retired,"Legacy"));
        String request="delete-"+UUID.randomUUID();
        deletion.deleteAccount(operator,id,request);
        deletion.deleteAccount(operator,id,request);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM public.iam_oidc_retired_subject r
            JOIN public.iam_deletion_oidc_revocation_outbox o ON o.deletion_event_id=r.deletion_event_id
            WHERE o.target_user_id=?
            """,Integer.class,id)).isEqualTo(1);
        assertThat(registration.reconcileRetiredSubjects(operator,100))
            .isEqualTo(new OidcAccountProvisioningService.HistoryProgress(0,false));
        assertThatThrownBy(()->registration.approve(operator,token(retired)))
            .hasMessage("OIDC registration unavailable");
        assertThat(accounts(retired)).isZero();
        assertThat(registration.approve(operator,token(fresh)).accountId()).isNotNull();
    }

    @Test void atomicDeletionRollsBackWhenConfiguredKeyCannotBeUsed(){
        var operator=admin();String retired=subject();UUID id=UUID.randomUUID();
        users.saveAndFlush(new UserAccountEntity(id,retired,"Legacy"));
        Object target=org.springframework.test.util.AopTestUtils.getUltimateTargetObject(deletion);
        Object original=org.springframework.test.util.ReflectionTestUtils.getField(target,"retirementKey");
        try {
            org.springframework.test.util.ReflectionTestUtils.setField(target,"retirementKey",
                Base64.getEncoder().encodeToString(new byte[32]));
            assertThatThrownBy(()->deletion.deleteAccount(operator,id,"delete-"+UUID.randomUUID()))
                .isInstanceOf(SecurityException.class);
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(target,"retirementKey",original);
        }
        assertThat(accounts(retired)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_account_deletion_event WHERE target_user_id=?",
            Integer.class,id)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_deletion_oidc_revocation_outbox WHERE target_user_id=?",
            Integer.class,id)).isZero();
    }
}
