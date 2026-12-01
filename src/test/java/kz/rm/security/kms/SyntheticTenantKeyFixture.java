package kz.rm.security.kms;

import java.util.UUID;
import java.util.function.Function;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Test-only bridge to package-private KMS writer admission. Synthetic keys
 * only. Models callback invocation, not PostgreSQL transaction fencing. */
public final class SyntheticTenantKeyFixture {
    private SyntheticTenantKeyFixture(){}

    public static TenantKeyService mockFor(UUID tenant,TenantKeyEntity.Slot slot){
        if(slot.status()!=KeyStatus.ACTIVE||slot.generation()==null)
            throw new IllegalArgumentException("Active synthetic slot required");
        var keys=mock(TenantKeyService.class);
        when(keys.withEncryptionKey(eq(tenant),any())).thenAnswer(invocation->{
            Function<TenantKeyEntity.Slot,?> callback=invocation.getArgument(1);
            return callback.apply(slot);
        });
        when(keys.forDecrypt(tenant,slot.generation())).thenReturn(slot);
        // Deliberately do not stub active(): bypassing the writer admission
        // must not make isolated file-storage tests succeed.
        return keys;
    }
}
