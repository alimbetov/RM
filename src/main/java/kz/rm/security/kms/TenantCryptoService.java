package kz.rm.security.kms;

import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.UUID;

/**
 * Caller authorizes access before constructing CryptoContext.
 * Encryption holds the database writer fence through the owning transaction.
 * Rotation/revocation remains disabled until all persistence paths are qualified.
 */
@Service
public class TenantCryptoService implements TenantCryptoPort {
    private final TenantKeyService keys;
    private final KeyWrappingService wrapping;
    private final SecureRandom random = new SecureRandom();

    public TenantCryptoService(TenantKeyService keys, KeyWrappingService wrapping) {
        this.keys = keys;
        this.wrapping = wrapping;
    }

    @Override
    public EncryptedValue encrypt(CryptoContext context, String plaintext) {
        if (context == null || plaintext == null) throw new IllegalArgumentException("Context and plaintext required");
        return keys.withEncryptionKey(context.tenantId(),active->encryptWithSlot(context,plaintext,active));
    }

    private EncryptedValue encryptWithSlot(CryptoContext context,String plaintext,TenantKeyEntity.Slot active){
        long generation=active.generation();
        SecretKey dek=resolve(context.tenantId(),active);
        byte[] nonce = new byte[12];
        random.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, dek, new GCMParameterSpec(128, nonce));
            cipher.updateAAD(aad(context, generation));
            return new EncryptedValue(1, generation, nonce,
                    cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Encryption failed", ex);
        }
    }

    @Override
    public String decrypt(CryptoContext context, EncryptedValue encrypted) {
        if (context == null || encrypted == null) throw new IllegalArgumentException("Context and envelope required");
        long generation=encrypted.keyGeneration();
        TenantKeyEntity.Slot slot;
        try{slot=keys.forDecrypt(context.tenantId(),generation);}
        catch(TenantKeyService.GenerationUnavailable retired){
            slot=keys.archivedForDecrypt(context.tenantId(),generation);
        }
        return decryptWithKey(context,encrypted,resolve(context.tenantId(),slot));
    }

    /** The registry fence is held throughout this bounded pure-decrypt operation.
     * Local map only: no thread-local, global cache, callback or raw DEK escape. */
    @Override
    @org.springframework.transaction.annotation.Transactional
    public java.util.List<String> decryptBatch(UUID tenant,java.util.List<TenantCryptoPort.Read> reads){
        if(tenant==null||reads==null||reads.size()>400)throw new IllegalArgumentException("Invalid decrypt batch");
        var copy=java.util.List.copyOf(reads);
        for(var r:copy)
            if(r.context()==null||r.encrypted()==null||!tenant.equals(r.context().tenantId()))
                throw new IllegalArgumentException("Invalid decrypt batch context");
        if(copy.isEmpty())return java.util.List.of();
        var generations=copy.stream().map(r->r.encrypted().keyGeneration())
                .collect(java.util.stream.Collectors.toSet());
        var slots=keys.fencedDecryptSlots(tenant,generations);
        var resolved=new java.util.HashMap<Long,SecretKey>();
        try{
            for(var entry:slots.entrySet())resolved.put(entry.getKey(),resolve(tenant,entry.getValue()));
            return copy.stream().map(r->decryptWithKey(r.context(),r.encrypted(),
                resolved.get(r.encrypted().keyGeneration()))).toList();
        }finally{resolved.clear();}
    }

    private String decryptWithKey(CryptoContext context,EncryptedValue encrypted,SecretKey dek){
        try {
            long generation=encrypted.keyGeneration();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, dek, new GCMParameterSpec(128, encrypted.nonce()));
            cipher.updateAAD(aad(context, generation));
            return new String(cipher.doFinal(encrypted.ciphertextAndTag()), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Decryption integrity check failed", ex);
        }
    }

    /** The stored index key has its own lifecycle. Legacy HMAC values remain
     * byte-identical; independent index rotation is still gated. */
    public byte[] personnelLookup(UUID tenantId,String field,String normalized) {
        if(tenantId==null||normalized==null||!java.util.Set.of("employee_number","name").contains(field))
            throw new IllegalArgumentException("Invalid personnel lookup context");
        var key=keys.personnelSearchKey(tenantId);
        try {
            var mac=javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(key.getEncoded(),"HmacSHA256"));
            return mac.doFinal(("rm:iam:personnel:index:v1:"+field+":"+normalized).getBytes(StandardCharsets.UTF_8));
        }catch(GeneralSecurityException ex){throw new IllegalStateException("Personnel lookup unavailable",ex);}
    }

    private SecretKey resolve(UUID tenantId,TenantKeyEntity.Slot slot){
        if(!"root-v1".equals(slot.wrappingKeyId()))
            throw new IllegalStateException("Unknown root wrapping key ID");
        return wrapping.unwrap(tenantId,slot.generation(),slot.wrappedKey());
    }

    // Binary length-prefixing prevents ambiguous AAD concatenation.
    private byte[] aad(CryptoContext context, long generation) {
        try {
            var buffer = new ByteArrayOutputStream();
            var out = new DataOutputStream(buffer);
            out.writeInt(1);
            out.writeLong(context.tenantId().getMostSignificantBits());
            out.writeLong(context.tenantId().getLeastSignificantBits());
            writeString(out, context.entityType());
            out.writeLong(context.entityId().getMostSignificantBits());
            out.writeLong(context.entityId().getLeastSignificantBits());
            writeString(out, context.fieldName());
            out.writeLong(generation);
            out.flush();
            return buffer.toByteArray();
        } catch (IOException impossible) {
            throw new IllegalStateException("AAD encoding failed", impossible);
        }
    }

    private static void writeString(DataOutputStream out, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 1024) throw new IllegalArgumentException("AAD component too long");
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    /** Compatibility hook: no process-local DEK cache remains. */
    public void invalidateTenant(UUID tenantId) {
        if(tenantId==null)throw new IllegalArgumentException("Tenant required");
    }
}
