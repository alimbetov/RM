package kz.rm.security.kms;

/**
 * Framework-free application port. Future transport adapters must authenticate
 * callers and construct CryptoContext from authoritative tenant/object data.
 * Implementations must never expose raw tenant DEKs over a service boundary.
 */
public interface TenantCryptoPort {
    EncryptedValue encrypt(CryptoContext context, String plaintext);
    String decrypt(CryptoContext context, EncryptedValue encrypted);

    /** Ordered, bounded, same-tenant read batch. No raw key is returned. */
    record Read(CryptoContext context, EncryptedValue encrypted) {}
    default java.util.List<String> decryptBatch(java.util.UUID tenant,java.util.List<Read> reads){
        if(tenant==null||reads==null||reads.size()>400)throw new IllegalArgumentException("Invalid decrypt batch");
        var copy=java.util.List.copyOf(reads);
        for(var r:copy)
            if(r.context()==null||r.encrypted()==null||!tenant.equals(r.context().tenantId()))
                throw new IllegalArgumentException("Invalid decrypt batch context");
        return copy.stream().map(r->decrypt(r.context(),r.encrypted())).toList();
    }
}
