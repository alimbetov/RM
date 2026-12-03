package kz.rm.iam;

import javax.crypto.spec.SecretKeySpec;
import java.util.*;
import java.security.MessageDigest;

/** Existing envelope prefix is the encryption generation. No lookup key changes. */
final class IamEncryptionKeyring {
    private final Map<Integer,SecretKeySpec> keys;
    private final int active;
    IamEncryptionKeyring(String original,String additional,int active){
        Map<Integer,SecretKeySpec> configured=new HashMap<>();
        if(original!=null&&!original.isBlank())configured.put(1,decode(original));
        if(additional!=null&&!additional.isBlank()){
            for(String entry:additional.split(";",-1)){
                int separator=entry.indexOf('=');
                if(separator<1)throw invalid();
                int generation;
                try{generation=Integer.parseInt(entry.substring(0,separator));}
                catch(NumberFormatException e){throw invalid();}
                if(generation<2||generation>255||configured.containsKey(generation))throw invalid();
                SecretKeySpec key=decode(entry.substring(separator+1));
                if(configured.values().stream().anyMatch(k->MessageDigest.isEqual(k.getEncoded(),key.getEncoded())))
                    throw invalid();
                configured.put(generation,key);
            }
        }
        if(active<1||active>255||(active!=1&&!configured.containsKey(active)))throw invalid();
        this.keys=Map.copyOf(configured);this.active=active;
    }
    int active(){return active;}
    SecretKeySpec key(int generation){
        var key=keys.get(generation);
        if(key==null)throw new IllegalStateException("IAM encryption generation unavailable");
        return key;
    }
    byte[] context(byte[] original,int generation){
        if(generation==1)return original;
        // Preserve historical V1 AAD byte-for-byte; bind new version to AAD.
        byte[] aad=Arrays.copyOf(original,original.length+2);
        aad[original.length]=0;aad[original.length+1]=(byte)generation;
        return aad;
    }
    private static SecretKeySpec decode(String base64){
        byte[] value;
        try{value=Base64.getDecoder().decode(base64);}
        catch(IllegalArgumentException e){throw invalid();}
        try{
            if(value.length!=32)throw invalid();
            return new SecretKeySpec(value,"AES");
        }finally{Arrays.fill(value,(byte)0);}
    }
    private static IllegalStateException invalid(){return new IllegalStateException("Invalid IAM encryption keyring configuration");}
}
