package kz.rm.files;

import java.io.IOException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/** Trusted report identity, independent of KMS. Not an HTTP DTO. */
record PlainReportReference(UUID tenant,UUID file,UUID attempt,int size,String sha256) {
    PlainReportReference {
        Objects.requireNonNull(tenant);Objects.requireNonNull(file);Objects.requireNonNull(attempt);
        if(size<1||size>2*1024*1024||sha256==null||!sha256.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("REPORT_PLAIN_METADATA");
    }
    String key(boolean rust,boolean stage){
        return (rust?"rustfs/":"")+tenant+"/"+file+"/"+(stage?"stage-":"final-")+attempt;
    }
    void requireKey(String key,boolean rust,boolean stage)throws IOException{
        if(!key(rust,stage).equals(key))throw new IOException("REPORT_PLAIN_SCOPE");
    }
    static UUID attempt(String key,UUID tenant,UUID file)throws IOException{
        String prefix=(key!=null&&key.startsWith("rustfs/")?"rustfs/":"")+tenant+"/"+file+"/final-";
        if(key==null||!key.startsWith(prefix))throw new IOException("REPORT_PLAIN_SCOPE");
        try{
            UUID id=UUID.fromString(key.substring(prefix.length()));
            if(!key.equals(prefix+id))throw new IOException("REPORT_PLAIN_SCOPE");
            return id;
        }catch(IllegalArgumentException ex){throw new IOException("REPORT_PLAIN_SCOPE",ex);}
    }
    void verify(byte[] bytes)throws IOException{
        if(bytes==null||bytes.length!=size)throw new IOException("REPORT_PLAIN_SIZE");
        try {
            if(!MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(bytes),HexFormat.of().parseHex(sha256)))
                throw new IOException("REPORT_PLAIN_HASH");
        }catch(java.security.NoSuchAlgorithmException e){throw new IOException("SHA-256 unavailable",e);}
    }
}
