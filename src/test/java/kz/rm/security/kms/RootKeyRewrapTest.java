package kz.rm.security.kms;

import java.util.*;
import org.junit.jupiter.api.Test;
import javax.crypto.spec.SecretKeySpec;
import static org.assertj.core.api.Assertions.*;

class RootKeyRewrapTest {
    @Test void rewrapPreservesDekAndPersonnelSearchKeyAndRejectsWrongContext(){
        byte[] a=new byte[32],b=new byte[32];Arrays.fill(b,(byte)7);
        String old=Base64.getEncoder().encodeToString(a),next=Base64.getEncoder().encodeToString(b);
        RootKeyRewrap.validateKeys(old,next);
        var source=new KeyWrappingService(old);var target=new KeyWrappingService(next);
        UUID tenant=UUID.randomUUID();
        var dek=source.generateTenantKey();
        byte[] original=source.wrap(tenant,2,dek);
        byte[] replacement=source.rewrap(tenant,2,original,false,target);
        assertThat(target.unwrap(tenant,2,replacement).getEncoded()).containsExactly(dek.getEncoded());
        assertThatThrownBy(()->source.unwrap(tenant,2,replacement)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->source.rewrap(UUID.randomUUID(),2,original,false,target)).isInstanceOf(IllegalStateException.class);
        var search=new SecretKeySpec(dek.getEncoded(),"HmacSHA256");
        byte[] wrappedSearch=source.wrapPersonnelSearchKey(tenant,1,search);
        byte[] rewrapped=source.rewrap(tenant,1,wrappedSearch,true,target);
        assertThat(target.unwrapPersonnelSearchKey(tenant,1,rewrapped).getEncoded()).containsExactly(search.getEncoded());
        assertThatThrownBy(()->source.rewrap(tenant,1,wrappedSearch,false,target)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->RootKeyRewrap.validateKeys(old,old)).isInstanceOf(IllegalArgumentException.class);
    }
}
