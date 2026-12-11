package kz.rm.files;

import kz.rm.iam.*;
import kz.rm.crm.AuthenticatedCrmCommands;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.Duration;
import java.sql.Timestamp;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@Import(FilesR10bQualificationTest.SyntheticScannerConfiguration.class)
class FilesR10bQualificationTest {
    @TestConfiguration
    static class SyntheticScannerConfiguration {
        @Bean @Primary SyntheticScanner syntheticFileScanner() {return new SyntheticScanner();}
    }
    static class SyntheticScanner implements FileScanPort {
        final AtomicReference<Verdict> next=new AtomicReference<>(Verdict.CLEAN);
        final AtomicReference<Runnable> beforeVerdict=new AtomicReference<>();
        @Override public Verdict scan(String privateStagingKey) {
            Runnable hook=beforeVerdict.getAndSet(null);
            if(hook!=null)hook.run();
            return next.get();
        }
    }

    @Autowired UserAccountRepository users;
    @Autowired OrganizationRepository organizations;
    @Autowired WorkspaceRepository workspaces;
    @Autowired OrganizationMembershipRepository memberships;
    @Autowired VerifiedTenantRoleCommands roles;
    @Autowired AuthenticatedFilesCommands files;
    @Autowired FileUploadCompletionService completion;
    @Autowired FileStoragePort storage;
    @Autowired SyntheticScanner scanner;
    @Autowired FileRecoveryService recovery;
    @Autowired AuthenticatedCrmCommands crm;
    @Autowired kz.rm.crm.AuthenticatedCrmQueries crmQueries;
    @Autowired IamManagementQueryService management;
    @Autowired AuthenticatedFilesAttachments attachments;
    @Autowired FileAttachmentService attachmentService;
    @Autowired FileMetadataService metadata;
    @Autowired AuthenticatedFilesBinaryReads binaryReads;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.context.ApplicationContext applicationContext;
    @Value("${rm.files.local-root:${java.io.tmpdir}/rm-files-synthetic}") String localRoot;

    private record Setup(UUID owner,UUID uploader,UUID tenant,VerifiedActor actor) {}
    private Setup setup() {
        var owner=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "files-b-owner-"+UUID.randomUUID(),"Owner"));
        var uploader=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),
                "files-b-user-"+UUID.randomUUID(),"Uploader"));
        var organization=organizations.saveAndFlush(new OrganizationEntity(UUID.randomUUID(),
                "Synthetic Storage","Synthetic","KZ"));
        var space=workspaces.saveAndFlush(WorkspaceEntity.organization(UUID.randomUUID(),organization.getId()));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),organization.getId(),
                owner.getId(),OrganizationMembershipEntity.Role.OWNER));
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),organization.getId(),
                uploader.getId(),OrganizationMembershipEntity.Role.MEMBER));
        jdbc.update("UPDATE public.iam_workspace SET status='ACTIVE' WHERE id=?",space.getId());
        var role=roles.createRole(verified(owner.getId()),space.getId(),
                "FILE_"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(),
                "Uploader");
        roles.grant(verified(owner.getId()),space.getId(),role.id(),DomainPermission.FILES_UPLOAD);
        roles.grant(verified(owner.getId()),space.getId(),role.id(),DomainPermission.FILES_READ);
        roles.grant(verified(owner.getId()),space.getId(),role.id(),DomainPermission.FILES_ATTACH);
        roles.grant(verified(owner.getId()),space.getId(),role.id(),DomainPermission.FILES_DETACH);
        roles.grant(verified(owner.getId()),space.getId(),role.id(),DomainPermission.CRM_READ);
        roles.grant(verified(owner.getId()),space.getId(),role.id(),DomainPermission.CRM_WRITE);
        roles.grant(verified(owner.getId()),space.getId(),role.id(),DomainPermission.CRM_PII_READ);
        roles.assign(verified(owner.getId()),space.getId(),uploader.getId(),role.id());
        roles.enable(verified(owner.getId()),space.getId());
        String sub=jdbc.queryForObject("SELECT external_subject FROM public.iam_user_account WHERE id=?",
                String.class,uploader.getId());
        org.springframework.security.oauth2.jwt.JwtDecoder decoder=token->
                org.springframework.security.oauth2.jwt.Jwt.withTokenValue(token)
                .header("alg","RS256").subject(sub).issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300)).build();
        return new Setup(owner.getId(),uploader.getId(),space.getId(),
                new OidcActorResolver(decoder,users).resolve("synthetic-only"));
    }
    private VerifiedActor verified(UUID id) {
        String sub=jdbc.queryForObject(
                "SELECT external_subject FROM public.iam_user_account WHERE id=?",
                String.class,id);
        org.springframework.security.oauth2.jwt.JwtDecoder decoder=token->
                org.springframework.security.oauth2.jwt.Jwt.withTokenValue(token)
                        .header("alg","RS256").subject(sub).issuedAt(Instant.now())
                        .expiresAt(Instant.now().plusSeconds(300)).build();
        return new OidcActorResolver(decoder,users).resolve("synthetic-owner-token");
    }
    private static byte[] pdf() {
        return "%PDF-1.4\n1 0 obj\n<< >>\nendobj\n%%EOF\n"
                .getBytes(StandardCharsets.US_ASCII);
    }
    private FileUploadIntent draft(Setup setup,byte[] bytes) {
        return files.begin(setup.actor(),setup.tenant(),"application/pdf",
                bytes.length,"file-"+UUID.randomUUID());
    }
    private int storageCount(Setup setup,UUID fileId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM crm.file_storage WHERE tenant_id=? AND file_id=?
                """,Integer.class,setup.tenant(),fileId);
    }

    @Test void syntheticPdfStreamsAndBecomesAvailableOnlyAfterCleanScan() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var s=setup();
        byte[] content=pdf();
        var intent=draft(s,content);
        assertThat(storageCount(s,intent.fileId())).isZero();
        var done=completion.acceptAndComplete(s.actor(),s.tenant(),intent.fileId(),
                new ByteArrayInputStream(content));
        assertThat(done.state()).isEqualTo("AVAILABLE");
        assertThat(done.scanStatus()).isEqualTo("CLEAN");
        String sha=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        assertThat(jdbc.queryForObject("""
                SELECT sha256 FROM crm.file_object WHERE tenant_id=? AND id=?
                """,String.class,s.tenant(),intent.fileId())).isEqualTo(sha);
        String key=jdbc.queryForObject("""
                SELECT storage_key FROM crm.file_storage WHERE tenant_id=? AND file_id=?
                """,String.class,s.tenant(),intent.fileId());
        assertThat(key).startsWith(s.tenant()+"/"+intent.fileId()+"/final-");
        assertThat(storage.exists(key)).isTrue();
        // Existing AVAILABLE file is immutable, never consumes replacement bytes.
        assertThat(completion.acceptAndComplete(s.actor(),s.tenant(),intent.fileId(),
                new ByteArrayInputStream("overwrite".getBytes(StandardCharsets.UTF_8))))
                .isEqualTo(done);
        assertThat(storageCount(s,intent.fileId())).isEqualTo(1);
    }

    @Test void scannerInfectedAndTimeoutFailClosedWithoutStoragePromotion() throws Exception {
        var s=setup();
        byte[] bytes=pdf();
        var intent=draft(s,bytes);
        scanner.next.set(FileScanPort.Verdict.INFECTED);
        assertThatThrownBy(()->completion.acceptAndComplete(s.actor(),s.tenant(),intent.fileId(),
                new ByteArrayInputStream(bytes))).isInstanceOf(IOException.class);
        assertThat(storageCount(s,intent.fileId())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?
                """,String.class,s.tenant(),intent.fileId())).isEqualTo("REJECTED");
        assertThatThrownBy(()->completion.acceptAndComplete(s.actor(),s.tenant(),intent.fileId(),
                new ByteArrayInputStream(bytes))).isInstanceOf(IllegalStateException.class);
        var retryable=draft(s,bytes);
        scanner.next.set(FileScanPort.Verdict.ERROR);
        assertThatThrownBy(()->completion.acceptAndComplete(s.actor(),s.tenant(),retryable.fileId(),
                new ByteArrayInputStream(bytes))).isInstanceOf(IOException.class);
        assertThat(storageCount(s,retryable.fileId())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?
                """,String.class,s.tenant(),retryable.fileId())).isEqualTo("STAGED");
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        assertThat(completion.acceptAndComplete(s.actor(),s.tenant(),retryable.fileId(),
                new ByteArrayInputStream(bytes)).state()).isEqualTo("AVAILABLE");
    }

    @Test void wrongSignatureShortReadAndOversizeNeverPublish() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var s=setup();
        byte[] bytes=pdf();
        var bad=draft(s,bytes);
        assertThatThrownBy(()->completion.acceptAndComplete(s.actor(),s.tenant(),bad.fileId(),
                new ByteArrayInputStream(new byte[bytes.length]))).isInstanceOf(IOException.class);
        assertThat(storageCount(s,bad.fileId())).isZero();
        var truncated=draft(s,bytes);
        assertThatThrownBy(()->completion.acceptAndComplete(s.actor(),s.tenant(),truncated.fileId(),
                new ByteArrayInputStream("%PDF-".getBytes(StandardCharsets.US_ASCII))))
                .isInstanceOf(IOException.class);
        assertThat(storageCount(s,truncated.fileId())).isZero();
        var over=draft(s,bytes);
        byte[] extra=new byte[bytes.length+1];
        System.arraycopy(bytes,0,extra,0,bytes.length);
        assertThatThrownBy(()->completion.acceptAndComplete(s.actor(),s.tenant(),over.fileId(),
                new ByteArrayInputStream(extra))).isInstanceOf(IOException.class);
        assertThat(storageCount(s,over.fileId())).isZero();
    }

    @Test void interruptedStreamCanRetryWithSameIntent() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var s=setup();
        byte[] content=pdf();
        var intent=draft(s,content);
        InputStream faulty=new ByteArrayInputStream(content) {
            int reads=0;
            @Override public synchronized int read(byte[] b,int off,int len) {
                if(++reads>1)throw new IllegalStateException("Synthetic read abort");
                return super.read(b,off,Math.min(len,5));
            }
        };
        assertThatThrownBy(()->completion.acceptAndComplete(s.actor(),s.tenant(),intent.fileId(),faulty))
                .isInstanceOf(IllegalStateException.class);
        assertThat(storageCount(s,intent.fileId())).isZero();
        var retry=completion.acceptAndComplete(s.actor(),s.tenant(),intent.fileId(),
                new ByteArrayInputStream(content));
        assertThat(retry.state()).isEqualTo("AVAILABLE");
    }

    @Test void urR32FilesTenantAndRevocationNeverPromoteUnapprovedBytes() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var a=setup();
        var b=setup();
        byte[] bytes=pdf();
        var deniedIntent=draft(a,bytes);
        var stream=new InputStream() {
            @Override public int read() {
                throw new AssertionError("Unauthorized command must not consume stream");
            }
        };
        assertThatThrownBy(()->completion.acceptAndComplete(a.actor(),b.tenant(),
                deniedIntent.fileId(),stream)).isInstanceOf(SecurityException.class);
        assertThat(storageCount(a,deniedIntent.fileId())).isZero();
        assertThat(storageCount(b,deniedIntent.fileId())).isZero();
        jdbc.update("""
                DELETE FROM public.iam_tenant_role_permission
                WHERE tenant_id=? AND permission_code='FILES_UPLOAD'
                """,a.tenant());
        assertThatThrownBy(()->completion.acceptAndComplete(a.actor(),a.tenant(),
                deniedIntent.fileId(),stream)).isInstanceOf(SecurityException.class);
        assertThat(storageCount(a,deniedIntent.fileId())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?
                """,String.class,a.tenant(),deniedIntent.fileId())).isEqualTo("STAGED");

        var allowed=setup();
        var intent=draft(allowed,bytes);
        assertThat(completion.acceptAndComplete(allowed.actor(),allowed.tenant(),
                intent.fileId(),new ByteArrayInputStream(bytes)).state()).isEqualTo("AVAILABLE");
        assertThat(storageCount(allowed,intent.fileId())).isEqualTo(1);
    }

    @Test void wrongTenantAndRevokedPermissionNeverReadBinaryStream() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var s=setup();
        var foreign=setup();
        byte[] content=pdf();
        var intent=draft(s,content);
        InputStream forbidden=new InputStream() {
            @Override public int read() {throw new AssertionError("No bytes may be read");}
        };
        assertThatThrownBy(()->completion.acceptAndComplete(s.actor(),foreign.tenant(),
                intent.fileId(),forbidden)).isInstanceOf(SecurityException.class);
        jdbc.update("""
                DELETE FROM public.iam_tenant_role_permission
                WHERE tenant_id=? AND permission_code='FILES_UPLOAD'
                """,s.tenant());
        assertThatThrownBy(()->completion.acceptAndComplete(s.actor(),s.tenant(),
                intent.fileId(),forbidden)).isInstanceOf(SecurityException.class);
        assertThat(storageCount(s,intent.fileId())).isZero();
    }

    @Test void restartCanReopenPersistedFinalBlobByServerKey() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var s=setup();
        byte[] bytes=pdf();
        var intent=draft(s,bytes);
        completion.acceptAndComplete(s.actor(),s.tenant(),intent.fileId(),
                new ByteArrayInputStream(bytes));
        String persisted=jdbc.queryForObject("""
                SELECT storage_key FROM crm.file_storage WHERE tenant_id=? AND file_id=?
                """,String.class,s.tenant(),intent.fileId());
        // Simulate a newly initialized adapter on the same persistent volume.
        var reinitialized=new LocalFileStorage(localRoot);
        assertThat(reinitialized.exists(persisted)).isTrue();
    }

    @Test void permissionRevokedAfterScanBeforeSqlCommitCannotPublish() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var s=setup();
        byte[] bytes=pdf();
        var intent=draft(s,bytes);
        scanner.beforeVerdict.set(()->jdbc.update("""
                UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=?
                """,s.uploader()));
        assertThatThrownBy(()->completion.acceptAndComplete(s.actor(),s.tenant(),
                intent.fileId(),new ByteArrayInputStream(bytes)))
                .isInstanceOf(SecurityException.class);
        assertThat(storageCount(s,intent.fileId())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?
                """,String.class,s.tenant(),intent.fileId())).isEqualTo("STAGED");
    }


    @Test void concurrentCompletionIsFencedBeforeSecondStreamIsRead() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var s=setup();
        byte[] bytes=pdf();
        var intent=draft(s,bytes);
        CountDownLatch scanned=new CountDownLatch(1);
        CountDownLatch release=new CountDownLatch(1);
        scanner.beforeVerdict.set(()->{
            scanned.countDown();
            try {
                if(!release.await(15,TimeUnit.SECONDS))
                    throw new IllegalStateException("Concurrent test synchronization timed out");
            } catch(InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(ex);
            }
        });
        try(var pool=Executors.newFixedThreadPool(2)) {
            var first=pool.submit(()->completion.acceptAndComplete(
                    s.actor(),s.tenant(),intent.fileId(),new ByteArrayInputStream(bytes)));
            assertThat(scanned.await(15,TimeUnit.SECONDS)).isTrue();
            InputStream forbidden=new InputStream(){
                @Override public int read(){throw new AssertionError("Concurrent loser must not read bytes");}
            };
            assertThatThrownBy(()->completion.acceptAndComplete(
                    s.actor(),s.tenant(),intent.fileId(),forbidden))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("already processing");
            release.countDown();
            assertThat(first.get(15,TimeUnit.SECONDS).state()).isEqualTo("AVAILABLE");
        } finally {
            release.countDown();
            scanner.beforeVerdict.set(null);
        }
        assertThat(storageCount(s,intent.fileId())).isEqualTo(1);
        assertThat(completion.acceptAndComplete(s.actor(),s.tenant(),intent.fileId(),
                new ByteArrayInputStream(new byte[0])).state()).isEqualTo("AVAILABLE");
    }

    @Test void crashAfterPromoteBeforeSqlCommitIsReconciledAndRetrySucceeds() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var s=setup();
        byte[] bytes=pdf();
        var intent=draft(s,bytes);
        var claim=metadata.claim(s.uploader(),s.tenant(),intent.fileId());
        var staged=storage.stage(s.tenant(),intent.fileId(),new ByteArrayInputStream(bytes),
                bytes.length,"application/pdf");
        String orphan=storage.promote(s.tenant(),intent.fileId(),staged);
        assertThat(new LocalFileStorage(localRoot).exists(orphan)).isTrue();
        assertThat(storageCount(s,intent.fileId())).isZero();
        // Simulates process death and passage of the configured processing TTL.
        jdbc.update("""
                UPDATE crm.file_object SET processing_started_at=?
                WHERE tenant_id=? AND id=?
                """,Timestamp.from(Instant.now().minus(Duration.ofMinutes(20))),
                s.tenant(),intent.fileId());
        var swept=recovery.reconcileOne(s.tenant(),intent.fileId());
        assertThat(swept.outcome()).isEqualTo("CLEANED");
        assertThat(swept.removed()).isGreaterThanOrEqualTo(1);
        assertThat(storage.exists(orphan)).isFalse();
        assertThatThrownBy(()->metadata.finalizeClean(s.uploader(),s.tenant(),
                intent.fileId(),claim.token(),staged,orphan))
                .isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("""
                SELECT scan_status FROM crm.file_object WHERE tenant_id=? AND id=?
                """,String.class,s.tenant(),intent.fileId())).isEqualTo("NOT_SCANNED");
        assertThat(completion.acceptAndComplete(s.actor(),s.tenant(),intent.fileId(),
                new ByteArrayInputStream(bytes)).state()).isEqualTo("AVAILABLE");
        assertThat(storageCount(s,intent.fileId())).isEqualTo(1);
    }

    @Test void activeClaimIsNotSweptAndStaleWorkerCannotCommit() throws Exception {
        var s=setup();
        byte[] bytes=pdf();
        var intent=draft(s,bytes);
        var claim=metadata.claim(s.uploader(),s.tenant(),intent.fileId());
        assertThat(recovery.reconcileOne(s.tenant(),intent.fileId()).outcome()).isEqualTo("BUSY");
        assertThatThrownBy(()->metadata.claim(s.uploader(),s.tenant(),intent.fileId()))
                .isInstanceOf(IllegalStateException.class);
        metadata.release(s.uploader(),s.tenant(),intent.fileId(),claim.token());
        assertThat(metadata.claim(s.uploader(),s.tenant(),intent.fileId()).token())
                .isNotEqualTo(claim.token());
    }

    @Test void corruptAvailableBlobIsQuarantinedWithoutFalseSuccess() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var s=setup();
        byte[] bytes=pdf();
        var intent=draft(s,bytes);
        completion.acceptAndComplete(s.actor(),s.tenant(),intent.fileId(),
                new ByteArrayInputStream(bytes));
        String key=jdbc.queryForObject("""
                SELECT storage_key FROM crm.file_storage WHERE tenant_id=? AND file_id=?
                """,String.class,s.tenant(),intent.fileId());
        byte[] changed=bytes.clone();
        changed[changed.length-1]^=1; // same size, different digest
        java.nio.file.Files.write(java.nio.file.Path.of(localRoot).resolve(key),changed);
        assertThatThrownBy(()->completion.acceptAndComplete(s.actor(),s.tenant(),
                intent.fileId(),new ByteArrayInputStream(bytes)))
                .isInstanceOf(IOException.class).hasMessageContaining("integrity");
        assertThat(jdbc.queryForObject("""
                SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?
                """,String.class,s.tenant(),intent.fileId())).isEqualTo("REJECTED");
        assertThat(jdbc.queryForObject("""
                SELECT scan_status FROM crm.file_object WHERE tenant_id=? AND id=?
                """,String.class,s.tenant(),intent.fileId())).isEqualTo("ERROR");
    }

    @Test void missingAvailableBlobIsQuarantinedByRecovery() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var s=setup();
        byte[] bytes=pdf();
        var intent=draft(s,bytes);
        completion.acceptAndComplete(s.actor(),s.tenant(),intent.fileId(),
                new ByteArrayInputStream(bytes));
        String key=jdbc.queryForObject("""
                SELECT storage_key FROM crm.file_storage WHERE tenant_id=? AND file_id=?
                """,String.class,s.tenant(),intent.fileId());
        storage.delete(key);
        assertThat(recovery.reconcileOne(s.tenant(),intent.fileId()).outcome())
                .isEqualTo("QUARANTINED");
        assertThat(jdbc.queryForObject("""
                SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?
                """,String.class,s.tenant(),intent.fileId())).isEqualTo("REJECTED");
        assertThatThrownBy(()->completion.acceptAndComplete(s.actor(),s.tenant(),
                intent.fileId(),new ByteArrayInputStream(bytes)))
                .isInstanceOf(IllegalStateException.class);
    }


    @Test void recoveryBatchIsTenantScopedAndSkipsActiveProcessing() throws Exception {
        var s=setup();
        var foreign=setup();
        byte[] bytes=pdf();
        var mine=draft(s,bytes);
        var theirs=draft(foreign,bytes);
        var myStage=storage.stage(s.tenant(),mine.fileId(),
                new ByteArrayInputStream(bytes),bytes.length,"application/pdf");
        var foreignStage=storage.stage(foreign.tenant(),theirs.fileId(),
                new ByteArrayInputStream(bytes),bytes.length,"application/pdf");
        assertThat(storage.exists(myStage.key())).isTrue();
        assertThat(storage.exists(foreignStage.key())).isTrue();
        var myClaim=metadata.claim(s.uploader(),s.tenant(),mine.fileId());
        var busy=recovery.reconcileBatch(s.tenant(),10);
        assertThat(busy.busy()).isEqualTo(1);
        assertThat(storage.exists(myStage.key())).isTrue();
        metadata.release(s.uploader(),s.tenant(),mine.fileId(),myClaim.token());
        var cleaned=recovery.reconcileBatch(s.tenant(),10);
        assertThat(cleaned.examined()).isEqualTo(1);
        assertThat(cleaned.cleaned()).isEqualTo(1);
        assertThat(storage.exists(myStage.key())).isFalse();
        assertThat(storage.exists(foreignStage.key())).isTrue();
        assertThatThrownBy(()->recovery.reconcileBatch(s.tenant(),101))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->recovery.reconcileBatch(null,1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void boundedRecoveryCursorVisitsAllCandidateFiles() throws Exception {
        var s=setup();
        byte[] bytes=pdf();
        var first=draft(s,bytes);
        var second=draft(s,bytes);
        var stagedFirst=storage.stage(s.tenant(),first.fileId(),
                new ByteArrayInputStream(bytes),bytes.length,"application/pdf");
        var stagedSecond=storage.stage(s.tenant(),second.fileId(),
                new ByteArrayInputStream(bytes),bytes.length,"application/pdf");
        var pageOne=recovery.reconcileBatch(s.tenant(),1);
        assertThat(pageOne.examined()).isEqualTo(1);
        assertThat(pageOne.nextCreatedAt()).isNotNull();
        assertThat(pageOne.nextFileId()).isNotNull();
        var pageTwo=recovery.reconcileBatch(s.tenant(),
                pageOne.nextCreatedAt(),pageOne.nextFileId(),1);
        assertThat(pageTwo.examined()).isEqualTo(1);
        assertThat(pageTwo.nextFileId()).isNotEqualTo(pageOne.nextFileId());
        var empty=recovery.reconcileBatch(s.tenant(),
                pageTwo.nextCreatedAt(),pageTwo.nextFileId(),1);
        assertThat(empty.examined()).isZero();
        assertThat(storage.exists(stagedFirst.key())).isFalse();
        assertThat(storage.exists(stagedSecond.key())).isFalse();
    }


    @Test void crmCustomerAttachmentLifecycleRequiresTypedOwnerAndSeparatePermissions() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var s=setup();
        var other=setup();
        UUID customer=crm.createCompany(s.actor(),s.tenant(),"Files Synthetic Customer",null).id();
        UUID otherCustomer=crm.createCompany(other.actor(),other.tenant(),
                "Foreign Customer",null).id();
        byte[] bytes=pdf();
        var intent=draft(s,bytes);
        assertThatThrownBy(()->attachments.attachCustomer(s.actor(),s.tenant(),
                intent.fileId(),customer,"CONTRACT"))
                .isInstanceOf(SecurityException.class);
        completion.acceptAndComplete(s.actor(),s.tenant(),intent.fileId(),
                new ByteArrayInputStream(bytes));
        assertThatThrownBy(()->attachments.attachCustomer(s.actor(),s.tenant(),
                intent.fileId(),otherCustomer,"CONTRACT"))
                .isInstanceOf(SecurityException.class);
        var id=attachments.attachCustomer(s.actor(),s.tenant(),
                intent.fileId(),customer,"CONTRACT");
        assertThat(attachments.attachCustomer(s.actor(),s.tenant(),
                intent.fileId(),customer,"CONTRACT")).isEqualTo(id);
        assertThat(attachments.listCustomer(s.actor(),s.tenant(),customer,10))
                .extracting(FileAttachmentSummary::attachmentId).containsExactly(id);
        assertThatThrownBy(()->attachments.listCustomer(other.actor(),other.tenant(),
                customer,10)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->attachments.attachCustomer(null,s.tenant(),
                intent.fileId(),customer,"CONTRACT")).isInstanceOf(SecurityException.class);
        attachments.detachCustomer(s.actor(),s.tenant(),id);
        attachments.detachCustomer(s.actor(),s.tenant(),id);
        assertThat(attachments.listCustomer(s.actor(),s.tenant(),customer,10)).isEmpty();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM crm.file_storage
                 WHERE tenant_id=? AND file_id=? AND state='ACTIVE'
                """,Integer.class,s.tenant(),intent.fileId())).isEqualTo(1);
    }

    @Test void crmDocumentAccessRequiresPiiAndFileReadNotOnlyTenantMembership() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var s=setup();
        UUID customer=crm.createCompany(s.actor(),s.tenant(),"Private Documents",null).id();
        byte[] bytes=pdf();
        var intent=draft(s,bytes);
        completion.acceptAndComplete(s.actor(),s.tenant(),intent.fileId(),
                new ByteArrayInputStream(bytes));
        attachments.attachCustomer(s.actor(),s.tenant(),intent.fileId(),customer,"INTERNAL");
        jdbc.update("""
                DELETE FROM public.iam_tenant_role_permission
                 WHERE tenant_id=? AND permission_code='CRM_PII_READ'
                """,s.tenant());
        assertThatThrownBy(()->attachments.listCustomer(s.actor(),s.tenant(),customer,10))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->attachments.attachCustomer(s.actor(),s.tenant(),
                intent.fileId(),customer,"INTERNAL"))
                .isInstanceOf(SecurityException.class);
        jdbc.update("""
                DELETE FROM public.iam_tenant_role_permission
                 WHERE tenant_id=? AND permission_code='FILES_READ'
                """,s.tenant());
        assertThatThrownBy(()->attachments.listCustomer(s.actor(),s.tenant(),customer,10))
                .isInstanceOf(SecurityException.class);
    }

    @Test void authorizedPlaintextCustomerReadIsScopedAndImmediatelyRevoked() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var s=setup();
        UUID customer=crm.createCompany(s.actor(),s.tenant(),"Synthetic Binary Reader",null).id();
        byte[] payload=pdf();
        var intent=draft(s,payload);
        completion.acceptAndComplete(s.actor(),s.tenant(),intent.fileId(),
                new ByteArrayInputStream(payload));
        UUID attachment=attachments.attachCustomer(s.actor(),s.tenant(),
                intent.fileId(),customer,"INVOICE");
        var download=new java.io.ByteArrayOutputStream();
        assertThat(binaryReads.copyCustomerAttachment(s.actor(),s.tenant(),attachment,download))
                .isEqualTo(payload.length);
        assertThat(download.toByteArray()).isEqualTo(payload);
        var foreign=setup();
        var denied=new java.io.ByteArrayOutputStream();
        assertThatThrownBy(()->binaryReads.copyCustomerAttachment(
                foreign.actor(),foreign.tenant(),attachment,denied))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(denied.size()).isZero();
        jdbc.update("""
                DELETE FROM public.iam_tenant_role_permission
                 WHERE tenant_id=? AND permission_code='FILES_READ'
                """,s.tenant());
        var revoked=new java.io.ByteArrayOutputStream();
        assertThatThrownBy(()->binaryReads.copyCustomerAttachment(
                s.actor(),s.tenant(),attachment,revoked))
                .isInstanceOf(SecurityException.class);
        assertThat(revoked.size()).isZero();
    }

    /** Actual owner transactions at a deterministic point inside the storage IO.
     * Scanner/identity are existing synthetic fixtures; no DB state bypass. */
    @Test void oidcHttpReadRechecksLiveGrantAndDetachedAttachmentAfterStorageIo() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var s=setup();
        var owner=verified(s.owner());
        UUID role=roles.listRoles(owner,s.tenant()).stream()
            .filter(r->roles.listGrants(owner,s.tenant(),r.id()).contains(DomainPermission.FILES_READ))
            .findFirst().orElseThrow().id();
        UUID customer=crm.createCompany(s.actor(),s.tenant(),"OIDC HTTP read fence",null).id();
        byte[] content=pdf();
        var intent=draft(s,content);
        completion.acceptAndComplete(s.actor(),s.tenant(),intent.fileId(),new ByteArrayInputStream(content));
        UUID link=attachments.attachCustomer(s.actor(),s.tenant(),intent.fileId(),customer,"DOCUMENT");
        assertThat(binaryReads.readCustomerAttachmentForHttp(s.actor(),s.tenant(),link)).isEqualTo(content);
        var intercepted=org.mockito.Mockito.mock(FileStoragePort.class,
            org.mockito.AdditionalAnswers.delegatesTo(storage));
        var read=new AuthenticatedFilesBinaryReads(attachmentService,intercepted,metadata);
        var hook=new AtomicReference<Runnable>();
        org.mockito.Mockito.doAnswer(invocation->{
            storage.streamVerified(invocation.getArgument(0),invocation.getArgument(1),
                invocation.getArgument(2),invocation.getArgument(3));
            var action=hook.getAndSet(null);
            if(action!=null)action.run();
            return null;
        }).when(intercepted).streamVerified(org.mockito.ArgumentMatchers.eq(s.tenant()),
            org.mockito.ArgumentMatchers.eq(intent.fileId()),org.mockito.ArgumentMatchers.anyString(),
            org.mockito.ArgumentMatchers.any(java.io.OutputStream.class));
        hook.set(()->roles.revoke(owner,s.tenant(),role,DomainPermission.FILES_READ));
        assertThatThrownBy(()->read.readCustomerAttachmentForHttp(s.actor(),s.tenant(),link))
            .isInstanceOf(SecurityException.class);
        assertThat(hook.get()).isNull();
        roles.grant(owner,s.tenant(),role,DomainPermission.FILES_READ);
        assertThat(read.readCustomerAttachmentForHttp(s.actor(),s.tenant(),link)).isEqualTo(content);
        hook.set(()->attachments.detachCustomer(s.actor(),s.tenant(),link));
        assertThatThrownBy(()->read.readCustomerAttachmentForHttp(s.actor(),s.tenant(),link))
            .isInstanceOfAny(SecurityException.class,IllegalArgumentException.class);
        assertThat(hook.get()).isNull();
        assertThat(jdbc.queryForObject("""
            SELECT state||'|'||scan_status FROM crm.file_object WHERE tenant_id=? AND id=?
            """,String.class,s.tenant(),intent.fileId())).isEqualTo("AVAILABLE|CLEAN");
        assertThat(attachments.listCustomer(s.actor(),s.tenant(),customer,10)).isEmpty();
    }

    @Test void unavailableDefaultScannerNeverClaimsClean() {
        assertThat(new UnavailableFileScanner().scan("synthetic")).isEqualTo(FileScanPort.Verdict.ERROR);
    }

    @Test void tcrud03BinaryReadDoesNotWriteAnyBytesForWrongOwnerOrMissingPiiPermission()
            throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var a=setup(); var b=setup();
        UUID customerA=crm.createCompany(a.actor(),a.tenant(),"Private owner A",null).id();
        UUID customerB=crm.createCompany(b.actor(),b.tenant(),"Private owner B",null).id();
        byte[] bytes=pdf();
        var intent=draft(a,bytes);
        completion.acceptAndComplete(a.actor(),a.tenant(),intent.fileId(),
                new ByteArrayInputStream(bytes));
        UUID link=attachments.attachCustomer(a.actor(),a.tenant(),intent.fileId(),
                customerA,"INVOICE");
        // The caller knows the exact attachment UUID but cannot select another tenant.
        var crossTenantSink=new java.io.ByteArrayOutputStream();
        assertThatThrownBy(()->binaryReads.copyCustomerAttachment(
                b.actor(),b.tenant(),link,crossTenantSink))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(crossTenantSink.size()).isZero();

        // Another same-tenant CRM customer is not an alternative owner of the same attachment.
        var original=attachments.listCustomer(a.actor(),a.tenant(),customerA,10);
        assertThat(original).isNotEmpty();
        assertThat(attachments.listCustomer(b.actor(),b.tenant(),customerB,10)).isEmpty();

        var nullActorSink=new java.io.ByteArrayOutputStream();
        assertThatThrownBy(()->binaryReads.copyCustomerAttachment(null,a.tenant(),link,nullActorSink))
                .isInstanceOf(SecurityException.class);
        assertThat(nullActorSink.size()).isZero();

        // FILES_READ alone is not sufficient for classified CRM customer documents.
        jdbc.update("""
            DELETE FROM public.iam_tenant_role_permission
            WHERE tenant_id=? AND permission_code='CRM_PII_READ'
            """,a.tenant());
        var piiDeniedSink=new java.io.ByteArrayOutputStream();
        assertThatThrownBy(()->binaryReads.copyCustomerAttachment(
                a.actor(),a.tenant(),link,piiDeniedSink))
                .isInstanceOf(SecurityException.class);
        assertThat(piiDeniedSink.size()).isZero();
    }

    @Test void crmAvatarVisibilityAndReplacementReusePrivateFileLifecycle() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var a=setup();var b=setup();
        var customer=crm.createCompany(a.actor(),a.tenant(),"Avatar customer",null);
        var reader=users.saveAndFlush(new UserAccountEntity(UUID.randomUUID(),"avatar-reader-"+UUID.randomUUID(),"Avatar reader"));
        UUID org=jdbc.queryForObject("SELECT organization_id FROM public.iam_workspace WHERE id=?",UUID.class,a.tenant());
        memberships.saveAndFlush(new OrganizationMembershipEntity(UUID.randomUUID(),org,reader.getId(),OrganizationMembershipEntity.Role.MEMBER));
        var readerRole=roles.createRole(verified(a.owner()),a.tenant(),"AVATAR_READER","Avatar reader");
        roles.grant(verified(a.owner()),a.tenant(),readerRole.id(),DomainPermission.FILES_READ);
        roles.assign(verified(a.owner()),a.tenant(),reader.getId(),readerRole.id());
        var coworker=verified(reader.getId());

        var png=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(16,16,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",png);
        byte[] bytes=png.toByteArray();
        UUID first=uploadAvatarFixture(a,bytes);
        UUID second=uploadAvatarFixture(a,bytes);
        UUID third=uploadAvatarFixture(a,bytes);
        var employee=attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.EMPLOYEE,a.uploader(),first,0);
        var tenantOwner=verified(a.owner());
        assertThat(management.members(tenantOwner,a.tenant(),a.uploader(),null,null,0,10).items())
                .singleElement().satisfies(row->assertThat(row.avatar()).isNull());
        roles.assignOwnWorkingRole(tenantOwner,a.tenant(),readerRole.id());
        assertThat(management.members(tenantOwner,a.tenant(),a.uploader(),null,null,0,10).items())
                .singleElement().satisfies(row->assertThat(row.avatar()).isEqualTo(employee));
        assertThat(management.member(tenantOwner,a.tenant(),a.uploader()).member().avatar()).isEqualTo(employee);
        assertThat(management.members(verified(b.owner()),b.tenant(),a.uploader(),null,null,0,10).items()).isEmpty();
        assertThat(attachments.avatar(coworker,a.tenant(),AvatarOwner.EMPLOYEE,a.uploader())).isEqualTo(employee);
        assertThat(attachmentService.authorizeNativeAttachmentRead(coworker,a.tenant(),employee.attachmentId(),a.uploader()).fileId()).isEqualTo(first);
        assertThatThrownBy(()->attachments.avatar(b.actor(),b.tenant(),AvatarOwner.EMPLOYEE,a.uploader()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->attachments.changeAvatar(coworker,a.tenant(),AvatarOwner.EMPLOYEE,a.uploader(),second,employee.rowVersion()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id(),first,0))
                .isInstanceOf(SecurityException.class);
        var logo=attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id(),second,0);
        assertThatThrownBy(()->attachments.avatar(coworker,a.tenant(),AvatarOwner.CUSTOMER,customer.id()))
                .isInstanceOf(SecurityException.class);
        roles.grant(verified(a.owner()),a.tenant(),readerRole.id(),DomainPermission.CRM_READ);
        var filter=new kz.rm.crm.dto.CustomerSearch("COMPANY",null,null,"Avatar customer");
        assertThat(crmQueries.customers(coworker,a.tenant(),filter,0,10).getContent())
                .singleElement().satisfies(row->assertThat(row.avatar()).isNull());
        roles.grant(verified(a.owner()),a.tenant(),readerRole.id(),DomainPermission.CRM_PII_READ);
        assertThat(crmQueries.customers(coworker,a.tenant(),filter,0,10).getContent())
                .singleElement().satisfies(row->assertThat(row.avatar()).isEqualTo(logo));
        assertThat(crmQueries.customers(b.actor(),b.tenant(),filter,0,10).getContent()).isEmpty();
        assertThat(attachments.avatar(coworker,a.tenant(),AvatarOwner.CUSTOMER,customer.id())).isEqualTo(logo);
        assertThatThrownBy(()->attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id(),third,0))
                .isInstanceOf(GalleryConflict.class);
        var replaced=attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id(),third,logo.rowVersion());
        assertThat(logo.rowVersion()).isEqualTo(1);
        assertThat(replaced.rowVersion()).isEqualTo(3);
        assertThat(replaced.attachmentId()).isNotEqualTo(logo.attachmentId());
        assertThatThrownBy(()->attachmentService.authorizeNativeAttachmentRead(coworker,a.tenant(),logo.attachmentId(),null))
                .isInstanceOf(IllegalArgumentException.class);
        var removed=attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id(),null,replaced.rowVersion());
        assertThat(removed.attachmentId()).isNull();
        assertThat(removed.rowVersion()).isEqualTo(4);
        assertThat(crmQueries.customers(coworker,a.tenant(),filter,0,10).getContent())
                .singleElement().satisfies(row->assertThat(row.avatar()).isNull());
        assertThat(attachments.avatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id())).isEqualTo(removed);
        assertThatThrownBy(()->attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id(),second,0))
                .isInstanceOf(GalleryConflict.class);
        assertThat(attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id(),null,removed.rowVersion())).isEqualTo(removed);
        assertThatThrownBy(()->attachments.attachCustomer(a.actor(),a.tenant(),second,customer.id(),"DOCUMENT"))
                .isInstanceOf(SecurityException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_attachment WHERE tenant_id=? AND owner_id=? AND detached_at IS NOT NULL",
                Long.class,a.tenant(),customer.id())).isEqualTo(2);
        roles.revoke(tenantOwner,a.tenant(),readerRole.id(),DomainPermission.FILES_READ);
        assertThatThrownBy(()->attachments.avatar(coworker,a.tenant(),AvatarOwner.EMPLOYEE,a.uploader()))
                .isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->attachmentService.authorizeNativeAttachmentRead(coworker,a.tenant(),employee.attachmentId(),a.uploader()))
                .isInstanceOf(SecurityException.class);
        assertThat(management.member(tenantOwner,a.tenant(),a.uploader()).member().avatar()).isNull();
        roles.grant(tenantOwner,a.tenant(),readerRole.id(),DomainPermission.FILES_READ);
        assertThat(attachments.avatar(coworker,a.tenant(),AvatarOwner.EMPLOYEE,a.uploader())).isEqualTo(employee);
        // Status guard regression (not a full separation/rehire workflow).
        jdbc.update("UPDATE public.iam_org_membership SET status='SUSPENDED' WHERE organization_id=? AND user_id=?",org,a.uploader());
        assertThatThrownBy(()->attachments.avatar(coworker,a.tenant(),AvatarOwner.EMPLOYEE,a.uploader())).isInstanceOf(SecurityException.class);
        jdbc.update("UPDATE public.iam_org_membership SET status='LEFT' WHERE organization_id=? AND user_id=?",org,a.uploader());
        assertThatThrownBy(()->attachments.avatar(coworker,a.tenant(),AvatarOwner.EMPLOYEE,a.uploader())).isInstanceOf(SecurityException.class);
        jdbc.update("UPDATE public.iam_org_membership SET status='ACTIVE' WHERE organization_id=? AND user_id=?",org,a.uploader());
        assertThat(attachments.avatar(coworker,a.tenant(),AvatarOwner.EMPLOYEE,a.uploader())).isEqualTo(employee);
        jdbc.update("UPDATE public.iam_user_account SET status='SUSPENDED' WHERE id=?",a.uploader());
        assertThat(management.members(tenantOwner,a.tenant(),a.uploader(),null,null,0,10).items())
                .singleElement().satisfies(row->assertThat(row.avatar()).isNull());
        assertThatThrownBy(()->attachmentService.authorizeNativeAttachmentRead(coworker,a.tenant(),employee.attachmentId(),a.uploader()))
                .isInstanceOf(SecurityException.class);
    }

    @Test void concurrentAvatarReplacementAndRemovalPreserveSingleActiveReference() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var a=setup();
        var customer=crm.createCompany(a.actor(),a.tenant(),"Concurrent avatar",null);
        var png=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(16,16,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",png);
        UUID first=uploadAvatarFixture(a,png.toByteArray());
        UUID second=uploadAvatarFixture(a,png.toByteArray());
        UUID third=uploadAvatarFixture(a,png.toByteArray());
        var initial=attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id(),first,0);
        for(int round=0;round<2;round++){
            var before=attachments.avatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id());
            UUID left=before.fileId().equals(second)?first:second;
            UUID right=round==0?third:null;
            CountDownLatch ready=new CountDownLatch(2);
            CountDownLatch start=new CountDownLatch(1);
            try(var pool=Executors.newFixedThreadPool(2)){
                var one=pool.submit(()->raceAvatar(a,customer.id(),left,before.rowVersion(),ready,start));
                var two=pool.submit(()->raceAvatar(a,customer.id(),right,before.rowVersion(),ready,start));
                try{
                    assertThat(ready.await(15,TimeUnit.SECONDS)).isTrue();
                    start.countDown();
                    var x=one.get(30,TimeUnit.SECONDS);
                    var y=two.get(30,TimeUnit.SECONDS);
                    assertThat((x==null?0:1)+(y==null?0:1)).isEqualTo(1);
                    var winner=x==null?y:x;
                    assertThat(attachments.avatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id())).isEqualTo(winner);
                    assertThat(winner.rowVersion()).isEqualTo(before.rowVersion()+(winner.attachmentId()==null?1:2));
                    assertThat(jdbc.queryForObject("""
                        SELECT count(*) FROM crm.file_attachment
                        WHERE tenant_id=? AND owner_id=? AND purpose='AVATAR' AND detached_at IS NULL
                        """,Long.class,a.tenant(),customer.id())).isEqualTo(winner.attachmentId()==null?0L:1L);
                    assertThatThrownBy(()->attachmentService.authorizeNativeAttachmentRead(a.actor(),a.tenant(),before.attachmentId(),null))
                            .isInstanceOf(IllegalArgumentException.class);
                }finally{start.countDown();}
            }
        }
        assertThatThrownBy(()->attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id(),first,initial.rowVersion()))
                .isInstanceOf(GalleryConflict.class);
    }

    private AvatarReference raceAvatar(Setup a,UUID customer,UUID file,long version,
                                       CountDownLatch ready,CountDownLatch start)throws InterruptedException{
        ready.countDown();
        if(!start.await(15,TimeUnit.SECONDS))throw new AssertionError("Avatar race start timed out");
        try{return attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer,file,version);}
        catch(GalleryConflict expected){return null;}
    }

    @Test void avatarOffboardRacesWithReplacementAndRevokesAccess() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var a=setup();
        var owner=verified(a.owner());
        var role=roles.createRole(owner,a.tenant(),"AVATAR_OFFBOARD","Avatar offboard");
        roles.grant(owner,a.tenant(),role.id(),DomainPermission.FILES_READ);
        roles.assignOwnWorkingRole(owner,a.tenant(),role.id());
        var png=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(16,16,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",png);
        UUID first=uploadAvatarFixture(a,png.toByteArray()),second=uploadAvatarFixture(a,png.toByteArray());
        var old=attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.EMPLOYEE,a.uploader(),first,0);
        long version=management.member(owner,a.tenant(),a.uploader()).member().rowVersion();
        var separation=applicationContext.getBean(TenantEmployeeSeparationService.class);
        CountDownLatch ready=new CountDownLatch(2),start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var replace=pool.submit(()->{
                ready.countDown();
                if(!start.await(15,TimeUnit.SECONDS))throw new AssertionError("Replacement start timed out");
                try{return attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.EMPLOYEE,a.uploader(),second,old.rowVersion());}
                catch(SecurityException denied){return null;}
            });
            var dismiss=pool.submit(()->{
                ready.countDown();
                if(!start.await(15,TimeUnit.SECONDS))throw new AssertionError("Offboard start timed out");
                return separation.offboard(owner,a.tenant(),a.uploader(),version);
            });
            try{
                assertThat(ready.await(15,TimeUnit.SECONDS)).isTrue();
                start.countDown();
                var changed=replace.get(30,TimeUnit.SECONDS);
                assertThat(dismiss.get(30,TimeUnit.SECONDS).rowVersion()).isEqualTo(version+1);
                var member=management.member(owner,a.tenant(),a.uploader()).member();
                assertThat(member.status()).isEqualTo("LEFT");
                assertThat(member.avatar()).isNull();
                assertThatThrownBy(()->attachments.avatar(owner,a.tenant(),AvatarOwner.EMPLOYEE,a.uploader()))
                        .isInstanceOf(SecurityException.class);
                UUID active=changed==null?old.attachmentId():changed.attachmentId();
                assertThatThrownBy(()->attachmentService.authorizeNativeAttachmentRead(owner,a.tenant(),active,a.uploader()))
                        .isInstanceOf(SecurityException.class);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM public.iam_tenant_user_role WHERE tenant_id=? AND user_id=?",
                        Long.class,a.tenant(),a.uploader())).isZero();
            }finally{start.countDown();}
        }
    }

    @Test void avatarProjectionExecutesOneHistoryQueryForEveryBoundedNonemptyPage() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var a=setup();
        var customer=crm.createCompany(a.actor(),a.tenant(),"Projection budget",null);
        var png=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(16,16,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",png);
        var expected=attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id(),
                uploadAvatarFixture(a,png.toByteArray()),0);
        var employee=attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.EMPLOYEE,a.uploader(),
                uploadAvatarFixture(a,png.toByteArray()),0);
        var counted=org.mockito.Mockito.spy(new JdbcTemplate(java.util.Objects.requireNonNull(jdbc.getDataSource())));
        var authorization=applicationContext.getBean(TenantAuthorization.class);
        var projection=new AvatarProjection(counted,authorization);
        var tx=new org.springframework.transaction.support.TransactionTemplate(
                applicationContext.getBean(org.springframework.transaction.PlatformTransactionManager.class));
        for(var type:AvatarOwner.values()){
            for(int size:new int[]{0,1,10,25,50,100}){
                var ids=new java.util.ArrayList<UUID>();
                if(size>0)ids.add(type==AvatarOwner.CUSTOMER?customer.id():type==AvatarOwner.EMPLOYEE?a.uploader():UUID.randomUUID());
                while(ids.size()<size)ids.add(UUID.randomUUID());
                org.mockito.Mockito.clearInvocations(counted);
                var result=tx.execute(status->projection.read(authorization.requireForCommand(
                        a.uploader(),a.tenant(),DomainPermission.CRM_READ),type,ids));
                long queries=org.mockito.Mockito.mockingDetails(counted).getInvocations().stream()
                        .filter(call->call.getMethod().getName().equals("query") && call.getArguments().length>0
                                && call.getArgument(0) instanceof String sql && sql.contains("WITH history AS"))
                        .filter(call->call.getMethod().getParameterCount()==3
                                && call.getMethod().getParameterTypes()[1]==org.springframework.jdbc.core.RowCallbackHandler.class)
                        .count();
                assertThat(queries).as("avatar query budget %s size=%s",type,size).isEqualTo(size==0?0:1);
                if(size==0 || type==AvatarOwner.CONTACT)assertThat(result).isEmpty();
                else assertThat(result).containsEntry(ids.getFirst(),type==AvatarOwner.CUSTOMER?expected:employee);
            }
        }
    }

    @Test void avatarReplacementRollbackPreservesReferenceAndHistory() throws Exception {
        scanner.next.set(FileScanPort.Verdict.CLEAN);
        var a=setup();
        var customer=crm.createCompany(a.actor(),a.tenant(),"Avatar rollback",null);
        var png=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(16,16,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",png);
        UUID first=uploadAvatarFixture(a,png.toByteArray()),second=uploadAvatarFixture(a,png.toByteArray());
        var before=attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id(),first,0);
        var tx=new org.springframework.transaction.support.TransactionTemplate(
                applicationContext.getBean(org.springframework.transaction.PlatformTransactionManager.class));
        tx.executeWithoutResult(status->{
            var tentative=attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id(),second,before.rowVersion());
            assertThat(tentative.rowVersion()).isEqualTo(3);
            assertThat(tentative.fileId()).isEqualTo(second);
            status.setRollbackOnly();
        });
        assertThat(attachments.avatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id())).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM crm.file_attachment WHERE tenant_id=? AND owner_id=? AND purpose='AVATAR'",
                Long.class,a.tenant(),customer.id())).isEqualTo(1);
        assertThat(attachmentService.authorizeNativeAttachmentRead(a.actor(),a.tenant(),before.attachmentId(),null).fileId()).isEqualTo(first);
        assertThat(attachments.changeAvatar(a.actor(),a.tenant(),AvatarOwner.CUSTOMER,customer.id(),second,before.rowVersion()).rowVersion()).isEqualTo(3);
    }

    private UUID uploadAvatarFixture(Setup setup,byte[] bytes)throws IOException{
        var draft=files.begin(setup.actor(),setup.tenant(),"image/png",bytes.length,"avatar-"+UUID.randomUUID());
        return completion.acceptAndComplete(setup.actor(),setup.tenant(),draft.fileId(),new ByteArrayInputStream(bytes)).fileId();
    }

}
