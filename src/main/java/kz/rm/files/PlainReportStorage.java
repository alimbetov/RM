package kz.rm.files;

import org.springframework.stereotype.Service;
import java.io.*;
import java.util.Arrays;
import java.util.UUID;

/** Original bytes only; callers retain authorization and scan gates. */
@Service
final class PlainReportStorage {
    private final FileStoragePort storage;
    PlainReportStorage(FileStoragePort storage){this.storage=storage;}
    String stage(PlainReportReference ref,InputStream source)throws IOException{
        byte[] bytes=source.readNBytes(ref.size()+1);
        try{ref.verify(bytes);return storage.stagePlainReport(ref,bytes);}
        finally{Arrays.fill(bytes,(byte)0);}
    }
    String promote(PlainReportReference ref,String key)throws IOException{
        return storage.promotePlainReport(ref,key);
    }
    @FunctionalInterface interface Reader<T>{T read(InputStream input)throws IOException;}
    <T> T read(PlainReportReference ref,String key,boolean staged,Reader<T> reader)throws IOException{
        byte[] bytes;
        try(var in=storage.openPlainReport(ref,key,staged)){bytes=in.readNBytes(ref.size()+1);}
        try{ref.verify(bytes);return reader.read(new ByteArrayInputStream(bytes));}
        finally{Arrays.fill(bytes,(byte)0);}
    }
    boolean matches(PlainReportReference ref,String key,boolean staged)throws IOException{
        ref.requireKey(key,key.startsWith("rustfs/"),staged);
        return storage.matches(key,ref.size(),ref.sha256());
    }
    static PlainReportReference persisted(UUID tenant,UUID file,String key,String mime,long size,String sha)throws IOException{
        if(!"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet".equals(mime))
            throw new IOException("REPORT_PLAIN_MIME");
        return new PlainReportReference(tenant,file,PlainReportReference.attempt(key,tenant,file),Math.toIntExact(size),sha);
    }
}
