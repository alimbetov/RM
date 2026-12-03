package kz.rm.iam;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class IamEncryptionGenerationTest {
    private static String key(int value){
        byte[] bytes=new byte[32];Arrays.fill(bytes,(byte)value);
        return Base64.getEncoder().encodeToString(bytes);
    }
    @Test void emailTokenAndOidcStayReadableAcrossGenerations(){
        var old=new EmailIdentityCrypto(key(1),key(9));
        var readFirst=new EmailIdentityCrypto(key(1),key(9),"2="+key(2),1);
        var rotated=new EmailIdentityCrypto(key(1),key(9),"2="+key(2),2);
        String email="rotation@example.invalid",token=old.token(),subject="synthetic-oidc";
        for(String value:List.of(email,token)){
            byte[] legacy=old.encrypt(value),next=rotated.encrypt(value);
            assertThat(legacy[0]).isEqualTo((byte)1);
            assertThat(next[0]).isEqualTo((byte)2);
            assertThat(rotated.decrypt(legacy)).isEqualTo(value);
            assertThat(readFirst.decrypt(next)).isEqualTo(value);
            assertThatThrownBy(()->old.decrypt(next)).isInstanceOf(IllegalStateException.class);
            next[0]=1;
            assertThatThrownBy(()->rotated.decrypt(next)).isInstanceOf(IllegalStateException.class);
        }
        assertThat(rotated.lookup(email)).containsExactly(old.lookup(email));
        assertThat(rotated.tokenHash(token)).containsExactly(old.tokenHash(token));
        assertThat(rotated.decryptOidcSubject(old.encryptOidcSubject(subject))).isEqualTo(subject);
        byte[] oidc=rotated.encryptOidcSubject(subject);
        assertThat(readFirst.decryptOidcSubject(oidc)).isEqualTo(subject);
        assertThatThrownBy(()->rotated.decrypt(oidc)).isInstanceOf(IllegalStateException.class);
    }
    @Test void profileGenerationSwitchKeepsScopeAndLookup(){
        UUID user=UUID.randomUUID();
        var old=new GlobalUserProfileCrypto(key(3),key(8));
        var staged=new GlobalUserProfileCrypto(key(3),key(8),"2="+key(4)+";3="+key(5),1);
        var next=new GlobalUserProfileCrypto(key(3),key(8),"2="+key(4)+";3="+key(5),3);
        String phone="+77001234567";
        byte[] legacy=old.encrypt(user,"phone_e164",phone),current=next.encrypt(user,"phone_e164",phone);
        assertThat(current[0]).isEqualTo((byte)3);
        assertThat(next.decrypt(user,"phone_e164",legacy)).isEqualTo(phone);
        assertThat(staged.decrypt(user,"phone_e164",current)).isEqualTo(phone);
        assertThat(next.phoneLookup(phone)).containsExactly(old.phoneLookup(phone));
        assertThatThrownBy(()->next.decrypt(UUID.randomUUID(),"phone_e164",current)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(()->next.decrypt(user,"display_name",current)).isInstanceOf(SecurityException.class);
    }
    @Test void invalidOrMissingGenerationFailsClosed(){
        assertThatThrownBy(()->new EmailIdentityCrypto(key(1),key(9),"",2)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->new EmailIdentityCrypto(key(1),key(9),"2="+key(1),2)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->new GlobalUserProfileCrypto(key(3),key(8),"2="+key(4)+";2="+key(5),2)).isInstanceOf(IllegalStateException.class);
    }
}
