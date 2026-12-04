package kz.rm.files;

import kz.rm.iam.TenantAuthorization;
import kz.rm.iam.VerifiedActor;
import kz.rm.intelligence.TrustedReportFile;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.io.*;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic scanner only. Actual renderer/KMS/storage/PG and owner permission path. */
public final class ReportUploadQualificationEvidence {
    private ReportUploadQualificationEvidence(){}
    public static TrustedReportUpload uploaderFor(ApplicationContext context, TrustedReportFile report) {
        FileScanPort scanner = new FileScanPort() {
            public Verdict scan(String key) { throw new AssertionError("Expected report stream"); }
            public Verdict scanAuthenticated(InputStream in, long length) {
                try (var expected = report.open()) {
                    assertEquals(report.size(), length);
                    assertArrayEquals(expected.readAllBytes(), in.readAllBytes());
                    return Verdict.CLEAN;
                } catch (IOException error) { throw new UncheckedIOException(error); }
            }
        };
        return new TrustedReportUpload(context.getBean(JdbcTemplate.class), context.getBean(TenantAuthorization.class),
            context.getBean(PlainReportStorage.class), scanner, context.getBean(PlatformTransactionManager.class));
    }

    public static void verify(ApplicationContext context,JdbcTemplate jdbc,PlatformTransactionManager manager,
                              VerifiedActor actor,VerifiedActor foreign,TrustedReportFile report,
                              java.util.function.Supplier<TrustedReportFile> restart,
                              Runnable grantAttach,Runnable revokeAttach)throws IOException{
        var encrypted=context.getBean(PlainReportStorage.class);
        var scanned=new AtomicInteger();
        var deny=new java.util.concurrent.atomic.AtomicBoolean(true);
        FileScanPort scanner=new FileScanPort(){
            public Verdict scan(String key){throw new AssertionError("V0 scanner path");}
            public Verdict scanAuthenticated(InputStream in,long length){
                try(var expected=report.open()){
                    assertEquals(report.size(),length);
                    assertArrayEquals(expected.readAllBytes(),in.readAllBytes());
                    scanned.incrementAndGet();return deny.get()?Verdict.ERROR:Verdict.CLEAN;
                }catch(IOException e){throw new UncheckedIOException(e);}
            }
        };
        var upload=new TrustedReportUpload(jdbc,context.getBean(TenantAuthorization.class),encrypted,scanner,manager);
        assertThrows(SecurityException.class,()->upload.upload(foreign,report));
        assertEquals(0,scanned.get());
        assertThrows(IOException.class,()->upload.upload(actor,report));
        assertEquals(1,scanned.get());
        UUID pending=jdbc.queryForObject("SELECT file_id FROM reporting.int_report_file_intent WHERE tenant_id=? AND instance_id=?",
            UUID.class,report.tenant(),report.instance());
        assertNotNull(pending);
        var raw=context.getBean(FileStoragePort.class);
        var recovery=context.getBean(FileRecoveryService.class);
        var initialOrphans=raw.listKeys(report.tenant(),pending);
        assertFalse(initialOrphans.isEmpty());
        assertEquals("REPLAY_REQUIRED",recovery.reconcileOne(report.tenant(),pending).outcome());
        for(String orphan:initialOrphans)assertTrue(raw.exists(orphan));

        // New owner-side materializer, new capability and new FILES service;
        // persisted source evidence is the authority, not a fresh live read.
        TrustedReportFile restored=restart.get();
        assertEquals(report.instance(),restored.instance());
        assertEquals(report.dataset(),restored.dataset());
        assertEquals(report.sha256(),restored.sha256());
        try(var a=report.open();var b=restored.open()){assertArrayEquals(a.readAllBytes(),b.readAllBytes());}
        var restarted=new TrustedReportUpload(jdbc,context.getBean(TenantAuthorization.class),
            new PlainReportStorage(raw),scanner,manager);
        deny.set(false);

        // Real PG error at AVAILABLE update, after ciphertext promotion. The
        // pointer insert rolls back with it; do not delete the final object.
        String constraint="ck_p41a_"+pending.toString().replace("-","");
        jdbc.execute("ALTER TABLE crm.file_object ADD CONSTRAINT "+constraint+
            " CHECK (id <> '"+pending+"'::uuid OR state <> 'AVAILABLE')");
        try{
            assertThrows(org.springframework.dao.DataAccessException.class,()->restarted.upload(actor,restored));
            assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.file_storage WHERE tenant_id=? AND file_id=?",
                Long.class,report.tenant(),pending));
            assertEquals("STAGED",jdbc.queryForObject("SELECT state FROM crm.file_object WHERE tenant_id=? AND id=?",
                String.class,report.tenant(),pending));
        }finally{jdbc.execute("ALTER TABLE crm.file_object DROP CONSTRAINT "+constraint);}
        var abandoned=raw.listKeys(report.tenant(),pending);
        assertTrue(abandoned.stream().anyMatch(k->k.contains("/final-")));
        assertEquals("REPLAY_REQUIRED",recovery.reconcileOne(report.tenant(),pending).outcome());
        for(String orphan:abandoned)assertTrue(raw.exists(orphan));

        // Two service instances share PG and storage. Second worker must not
        // enter scanning while first owns the durable claim.
        var entered=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        FileScanPort delayed=new FileScanPort(){
            public Verdict scan(String key){throw new AssertionError("V0 scanner path");}
            public Verdict scanAuthenticated(InputStream in,long length){
                entered.countDown();
                try{if(!release.await(15,java.util.concurrent.TimeUnit.SECONDS))return Verdict.ERROR;}
                catch(InterruptedException ex){Thread.currentThread().interrupt();return Verdict.ERROR;}
                return scanner.scanAuthenticated(in,length);
            }
        };
        var worker=new TrustedReportUpload(jdbc,context.getBean(TenantAuthorization.class),encrypted,delayed,manager);
        TrustedReportUpload.Receipt receipt;
        try(var pool=java.util.concurrent.Executors.newSingleThreadExecutor()){
            var first=pool.submit(()->worker.upload(actor,restored));
            try{
                assertTrue(entered.await(15,java.util.concurrent.TimeUnit.SECONDS));
                assertThrows(IllegalStateException.class,()->restarted.upload(actor,restored));
                // Owner test fixture advances only the lease age. The second
                // instance takes a NEW token and independently scans and commits.
                assertEquals(1,jdbc.update("""
                    UPDATE crm.file_object SET processing_started_at=clock_timestamp()-interval '16 minutes'
                    WHERE tenant_id=? AND id=? AND state='STAGED' AND scan_status='SCANNING'
                    """,report.tenant(),pending));
                receipt=restarted.upload(actor,restored);
            }catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IOException(ex);}
            finally{release.countDown();}
            // The original worker may finish ciphertext IO but must fail its
            // stale database CAS; it cannot alter or delete the winning pointer.
            var stale=assertThrows(java.util.concurrent.ExecutionException.class,
                ()->first.get(30,java.util.concurrent.TimeUnit.SECONDS));
            assertInstanceOf(IllegalStateException.class,stale.getCause());
        }
        assertEquals(pending,receipt.fileId());
        assertEquals(4,scanned.get());
        // Lost response simulation: second service reads exact durable receipt.
        assertEquals(receipt,restarted.upload(actor,restart.get()));
        assertEquals(4,scanned.get());
        UUID id=receipt.fileId();
        String key=jdbc.queryForObject("""
            SELECT s.storage_key FROM crm.file_storage s JOIN crm.file_object f
            ON f.tenant_id=s.tenant_id AND f.id=s.file_id
            WHERE f.tenant_id=? AND f.id=? AND f.state='AVAILABLE' AND f.scan_status='CLEAN'
              AND f.content_class='CONFIDENTIAL' AND s.state='ACTIVE' AND s.encrypted_format_version=0
            """,String.class,report.tenant(),id);
        assertNotNull(key);
        assertEquals("VERIFIED",recovery.reconcileOne(report.tenant(),id).outcome());
        assertTrue(raw.exists(key));
        assertEquals(java.util.List.of(key),raw.listKeys(report.tenant(),id));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update(
            "UPDATE crm.file_storage SET storage_key=storage_key||'-changed' WHERE tenant_id=? AND file_id=?",
            report.tenant(),id));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update(
            "UPDATE crm.file_object SET state='STAGED' WHERE tenant_id=? AND id=?",report.tenant(),id));
        var e=PlainReportStorage.persisted(report.tenant(),id,key,"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",report.size(),report.sha256());
        try(var original=report.open()){assertArrayEquals(original.readAllBytes(),encrypted.read(e,key,false,InputStream::readAllBytes));}
        assertEquals(1L,jdbc.queryForObject("SELECT count(*) FROM reporting.int_report_file_intent WHERE tenant_id=? AND instance_id=? AND file_id=?",Long.class,report.tenant(),report.instance(),id));
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.file_attachment WHERE tenant_id=? AND file_id=?",Long.class,report.tenant(),id));
        assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM reporting.int_report_consumer WHERE tenant_id=? AND instance_id=? AND state LIKE 'PUBLISHED%'",Long.class,report.tenant(),report.instance()));
        System.out.println("RM_P4_1A_R02_PRIVATE_ENCRYPTED_FILE_REPLAY_PG_ROLLBACK_TWO_INSTANCES_GC_PASS");
        qualifyPublicationGate(context,jdbc,manager,actor,foreign,restored,id,e,key,raw,grantAttach,revokeAttach);
    }

    /** Actual owner capability, actual V1 ciphertext and current PostgreSQL
     * permissions. No publication mutation. The caller's role fixture grants
     * and revokes FILES_ATTACH through the normal IAM command service. */
    private static void qualifyPublicationGate(ApplicationContext context,JdbcTemplate jdbc,
        PlatformTransactionManager manager,VerifiedActor actor,VerifiedActor foreign,TrustedReportFile report,
        UUID id,PlainReportReference expected,String key,FileStoragePort raw,
        Runnable grantAttach,Runnable revokeAttach)throws IOException{
        var gate=context.getBean(ReportFilePublicationGate.class);
        var tx=new org.springframework.transaction.support.TransactionTemplate(manager);
        tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        assertThrows(SecurityException.class,()->gate.verify(actor,report,id)); // no FILES_ATTACH
        grantAttach.run();
        try {
            assertThrows(SecurityException.class,()->gate.verify(foreign,report,id));
            assertThrows(SecurityException.class,()->gate.verify(actor,report,UUID.randomUUID()));
            assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s->{
                try{gate.verify(actor,report,id);}
                catch(IOException ex){throw new UncheckedIOException(ex);}
            }));
            var proof=gate.verify(actor,report,id);
            assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,()->gate.admit(actor,proof));
            var ready=tx.execute(s->gate.lockVerified(gate.admit(actor,proof)));
            assertNotNull(ready);
            assertEquals(id,ready.fileId());
            assertEquals(report.sha256(),ready.sha256());
            assertEquals(report.size(),ready.sizeBytes());
            var stale=tx.execute(s->gate.admit(actor,proof));
            assertThrows(SecurityException.class,()->tx.executeWithoutResult(s->gate.lockVerified(stale)));
            assertThrows(SecurityException.class,()->tx.executeWithoutResult(s->gate.admit(foreign,proof)));

            // Evidence may not survive a change to the file row.
            assertEquals(1,jdbc.update("UPDATE crm.file_object SET row_version=row_version+1 WHERE tenant_id=? AND id=?",
                report.tenant(),id));
            assertThrows(SecurityException.class,()->tx.execute(s->gate.lockVerified(gate.admit(actor,proof))));
            var current=gate.verify(actor,report,id);
            // Revocation after successful pre-verification invalidates final admission.
            revokeAttach.run();
            assertThrows(SecurityException.class,()->tx.execute(s->gate.lockVerified(gate.admit(actor,current))));
            grantAttach.run();

            // Explicit synthetic storage fault injection, not a supported write path:
            // remove and restore the same immutable object to prove actual bytes,
            // not AVAILABLE/CLEAN metadata alone, determine fresh evidence.
            byte[] envelope;
            try(var in=raw.openPlainReport(expected,key,false)){envelope=in.readAllBytes();}
            raw.delete(key);
            try{
                assertThrows(SecurityException.class,()->gate.verify(actor,report,id));
                byte[] corrupt=envelope.clone();corrupt[corrupt.length-1]^=1;
                assertThrows(IOException.class,()->raw.stagePlainReport(expected,corrupt));
                assertThrows(SecurityException.class,()->gate.verify(actor,report,id));
            }finally{
                raw.delete(key);
                assertEquals(key,raw.promotePlainReport(expected,raw.stagePlainReport(expected,envelope)));
            }
            var fresh=gate.verify(actor,report,id);
            assertEquals(id,tx.execute(s->gate.lockVerified(gate.admit(actor,fresh))).fileId());
            assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.file_attachment WHERE tenant_id=? AND file_id=?",
                Long.class,report.tenant(),id));
            assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM reporting.int_report_consumer WHERE tenant_id=? AND instance_id=? AND state LIKE 'PUBLISHED%'",
                Long.class,report.tenant(),report.instance()));
            System.out.println("RM_P4_1A5_R02_PUBLICATION_GATE_POSITIVE_NEGATIVE_NO_PUBLICATION_PASS");
            qualifyPublicationCommit(context,jdbc,manager,actor,foreign,report,id);
        }finally{revokeAttach.run();}
    }

    private static void qualifyPublicationCommit(ApplicationContext context,JdbcTemplate jdbc,
        PlatformTransactionManager manager,VerifiedActor actor,VerifiedActor foreign,
        TrustedReportFile report,UUID file)throws IOException{
        UUID w=UUID.randomUUID();
        var lifecycle=new kz.rm.intelligence.ReportPublicationLifecycle(jdbc,context.getBean(ReportFilePublicationGate.class),manager);
        var initial=lifecycle.claim(actor,report,file,w);
        assertEquals(initial,lifecycle.claim(actor,report,file,w));
        assertThrows(SecurityException.class,()->lifecycle.claim(actor,report,file,UUID.randomUUID()));
        UUID c=initial.consumer();
        // Owner test fixture advances lease only; no runtime lease-shortening API.
        assertEquals(1,jdbc.update("UPDATE reporting.int_report_consumer SET lease_until=clock_timestamp()-interval '1 second' WHERE tenant_id=? AND instance_id=? AND consumer_id=?",report.tenant(),report.instance(),c));
        UUID successor=UUID.randomUUID();
        var next=lifecycle.claim(actor,report,file,successor);
        assertEquals(initial.token()+1,next.token());
        assertEquals(c,next.consumer());
        long token=next.token();
        var staleService=new kz.rm.intelligence.ReportPublicationCommit(jdbc,context.getBean(ReportFilePublicationGate.class),manager);
        assertThrows(SecurityException.class,()->staleService.publish(actor,report,file,c,w,initial.token()));
        var service=new kz.rm.intelligence.ReportPublicationCommit(jdbc,context.getBean(ReportFilePublicationGate.class),manager);
        assertThrows(SecurityException.class,()->service.publish(foreign,report,file,c,successor,token));
        assertThrows(SecurityException.class,()->service.publish(actor,report,file,c,successor,token+1));
        String constraint="ck_rp1_"+c.toString().replace("-","");
        jdbc.execute("ALTER TABLE reporting.int_report_publication ADD CONSTRAINT "+constraint+
            " CHECK (consumer_id <> '"+c+"'::uuid)");
        try{
            assertThrows(org.springframework.dao.DataAccessException.class,()->service.publish(actor,report,file,c,successor,token));
            assertEquals(0L,jdbc.queryForObject("SELECT count(*) FROM crm.file_attachment WHERE tenant_id=? AND file_id=?",Long.class,report.tenant(),file));
            assertEquals("ACTIVE",jdbc.queryForObject("SELECT state FROM reporting.int_report_consumer WHERE tenant_id=? AND instance_id=? AND consumer_id=?",String.class,report.tenant(),report.instance(),c));
        }finally{jdbc.execute("ALTER TABLE reporting.int_report_publication DROP CONSTRAINT "+constraint);}
        kz.rm.intelligence.ReportPublicationCommit.Receipt receipt;
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
            var start=new java.util.concurrent.CountDownLatch(1);
            var first=pool.submit(()->{start.await();return service.publish(actor,report,file,c,successor,token);});
            var second=pool.submit(()->{start.await();return new kz.rm.intelligence.ReportPublicationCommit(jdbc,context.getBean(ReportFilePublicationGate.class),manager).publish(actor,report,file,c,successor,token);});
            start.countDown();
            try{
                receipt=first.get(30,java.util.concurrent.TimeUnit.SECONDS);
                assertEquals(receipt,second.get(30,java.util.concurrent.TimeUnit.SECONDS));
            }catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IOException(ex);}
            catch(java.util.concurrent.ExecutionException|java.util.concurrent.TimeoutException ex){throw new IOException(ex);}
        }
        var restarted=new kz.rm.intelligence.ReportPublicationCommit(jdbc,context.getBean(ReportFilePublicationGate.class),manager);
        assertEquals(receipt,restarted.publish(actor,report,file,c,successor,token));
        assertEquals(receipt,lifecycle.publishUploaded(actor,report,file,UUID.randomUUID()));
        var source=new kz.rm.intelligence.ReportPublishedSource(jdbc,context.getBean(ReportFilePublicationGate.class),manager);
        assertEquals(receipt.instanceId(),source.find(actor,report,receipt.eventId()).orElseThrow().instanceId());
        assertTrue(source.find(actor,report,UUID.randomUUID()).isEmpty());
        assertThrows(SecurityException.class,()->source.find(foreign,report,receipt.eventId()));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("DELETE FROM crm.file_attachment WHERE tenant_id=? AND id=?",report.tenant(),receipt.attachmentId()));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("UPDATE reporting.int_report_consumer SET token=token+1 WHERE tenant_id=? AND instance_id=? AND consumer_id=?",report.tenant(),report.instance(),c));
        assertThrows(SecurityException.class,()->restarted.publish(actor,report,file,c,successor,token+1));
        assertEquals(1L,jdbc.queryForObject("SELECT count(*) FROM crm.file_attachment WHERE tenant_id=? AND file_id=?",Long.class,report.tenant(),file));
        assertEquals(1L,jdbc.queryForObject("SELECT count(*) FROM reporting.int_report_publication WHERE tenant_id=? AND instance_id=? AND event_type='REPORT_PUBLISHED' AND event_id=?",Long.class,report.tenant(),report.instance(),receipt.eventId()));
        assertEquals("PUBLISHED_PENDING_ACK",jdbc.queryForObject("SELECT state FROM reporting.int_report_consumer WHERE tenant_id=? AND instance_id=? AND consumer_id=?",String.class,report.tenant(),report.instance(),c));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("DELETE FROM reporting.int_report_publication WHERE tenant_id=? AND instance_id=?",report.tenant(),report.instance()));
        qualifyPublishedAccess(context,jdbc,manager,actor,foreign,report,receipt.instanceId());
    }
    private static void qualifyPublishedAccess(ApplicationContext context,JdbcTemplate jdbc,
        PlatformTransactionManager manager,VerifiedActor actor,VerifiedActor foreign,
        TrustedReportFile report,UUID instance)throws IOException{
        var auth=context.getBean(TenantAuthorization.class);
        var storage=context.getBean(PlainReportStorage.class);
        var access=new PublishedReportAccess(jdbc,auth,storage,manager);
        assertThrows(SecurityException.class,()->access.detail(foreign,report.tenant(),instance));
        assertThrows(SecurityException.class,()->access.download(foreign,report.tenant(),instance));
        assertThrows(IllegalArgumentException.class,()->access.list(actor,report.tenant(),null,null,101));
        var detail=access.detail(actor,report.tenant(),instance).orElseThrow();
        assertEquals(report.sha256(),detail.sha256());
        assertEquals(report.size(),detail.sizeBytes());
        assertTrue(access.detail(actor,report.tenant(),UUID.randomUUID()).isEmpty());
        var page=access.list(actor,report.tenant(),"RM-R02",null,1);
        assertFalse(page.items().isEmpty());
        assertEquals(1,page.items().size());
        if(page.next()!=null)assertTrue(access.list(actor,report.tenant(),"RM-R02",page.next(),1)
            .items().stream().noneMatch(i->i.instanceId().equals(page.items().getFirst().instanceId())));
        var downloaded=access.download(actor,report.tenant(),instance);
        try(var expected=report.open()){assertArrayEquals(expected.readAllBytes(),downloaded.bytes());}
        assertThrows(SecurityException.class,()->access.download(actor,report.tenant(),UUID.randomUUID()));
    }
    /** Called from the IAM journey with a separately enrolled, read-only employee.
     * The foreign actor has admitted REPORT_READ in its own tenant. */
    public static void verifyTenantAudience(ApplicationContext context,JdbcTemplate jdbc,
        PlatformTransactionManager manager,VerifiedActor colleague,VerifiedActor foreign,
        UUID tenant,UUID foreignTenant,Runnable revokeRead,Runnable grantRead)throws IOException{
        var access=new PublishedReportAccess(jdbc,context.getBean(TenantAuthorization.class),
            context.getBean(PlainReportStorage.class),manager);
        UUID instance=jdbc.queryForObject("""
            SELECT instance_id FROM reporting.int_report_publication
            WHERE tenant_id=? AND format_code='XLSX'
            """,UUID.class,tenant);
        assertNotNull(instance);
        UUID requester=jdbc.queryForObject("""
            SELECT requester_id FROM reporting.int_report_file_intent
            WHERE tenant_id=? AND instance_id=? AND format_code='XLSX'
            """,UUID.class,tenant,instance);
        assertNotEquals(requester,colleague.userId());
        UUID event=jdbc.queryForObject("SELECT event_id FROM reporting.int_report_publication WHERE tenant_id=? AND instance_id=?",
            UUID.class,tenant,instance);
        var radar=new kz.rm.tasks.ReportReadySignalProvider(access);
        var evt=new kz.rm.evt.ReportReadyRecipientSource(access);
        var signal=radar.list(colleague,tenant,"RM-R02",null,100).signals().stream()
            .filter(i->i.target().instanceId().equals(instance)).findFirst().orElseThrow();
        assertEquals(tenant,signal.target().tenantId());
        assertEquals("REPORT_READY",signal.kind());
        assertEquals(instance,evt.find(colleague,tenant,event).orElseThrow().report().instanceId());
        assertEquals(evt.find(colleague,tenant,event),evt.find(colleague,tenant,event));
        assertThrows(SecurityException.class,()->radar.list(foreign,tenant,null,null,100));
        assertThrows(SecurityException.class,()->evt.find(foreign,tenant,event));
        assertTrue(evt.find(foreign,foreignTenant,event).isEmpty());
        assertTrue(radar.list(foreign,foreignTenant,null,null,100).signals().stream()
            .noneMatch(i->i.target().instanceId().equals(instance)));
        var card=access.detail(colleague,tenant,instance).orElseThrow();
        assertTrue(access.list(colleague,tenant,"RM-R02",null,100).items().contains(card));
        var downloaded=access.download(colleague,tenant,instance);
        assertEquals(card.sizeBytes(),downloaded.bytes().length);
        try{
            assertEquals(card.sha256(),java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(downloaded.bytes())));
        }catch(java.security.NoSuchAlgorithmException e){throw new AssertionError(e);}
        assertThrows(SecurityException.class,()->access.list(foreign,tenant,null,null,100));
        assertThrows(SecurityException.class,()->access.detail(foreign,tenant,instance));
        assertThrows(SecurityException.class,()->access.download(foreign,tenant,instance));
        assertTrue(access.detail(foreign,foreignTenant,instance).isEmpty());
        assertTrue(access.list(foreign,foreignTenant,null,null,100).items().stream()
            .noneMatch(i->i.instanceId().equals(instance)));
        assertThrows(SecurityException.class,()->access.download(foreign,foreignTenant,instance));
        revokeRead.run();
        try{
            assertThrows(SecurityException.class,()->radar.list(colleague,tenant,null,null,100));
            assertThrows(SecurityException.class,()->evt.find(colleague,tenant,event));
            assertThrows(SecurityException.class,()->access.list(colleague,tenant,null,null,100));
            assertThrows(SecurityException.class,()->access.detail(colleague,tenant,instance));
            assertThrows(SecurityException.class,()->access.download(colleague,tenant,instance));
        }finally{grantRead.run();}
        assertEquals(card,access.detail(colleague,tenant,instance).orElseThrow());
    }
}
