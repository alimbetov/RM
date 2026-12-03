package kz.rm.files;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class PlainReportStorageQualificationTest {
    @TempDir Path root;
    @Test void originalBytesAreAttemptBoundAndNeverOverwritten()throws Exception{
        byte[] bytes={80,75,3,4,1,2,3};
        var ref=new PlainReportReference(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),bytes.length,
            HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        var storage=new LocalFileStorage(root.toString());
        String stage=storage.stagePlainReport(ref,bytes);
        assertEquals(ref.key(false,true),stage);
        assertThrows(IOException.class,()->storage.stagePlainReport(ref,bytes));
        assertArrayEquals(bytes,Files.readAllBytes(root.resolve(stage)));
        String dest=storage.promotePlainReport(ref,stage);
        assertEquals(ref.key(false,false),dest);
        assertTrue(storage.matches(dest,bytes.length,ref.sha256()));
        try(var in=storage.openPlainReport(ref,dest,false)){assertArrayEquals(bytes,in.readAllBytes());}
        var foreign=new PlainReportReference(UUID.randomUUID(),ref.file(),ref.attempt(),ref.size(),ref.sha256());
        assertThrows(IOException.class,()->storage.openPlainReport(foreign,dest,false));
        byte[] damaged=bytes.clone();damaged[4]^=1;
        assertThrows(IOException.class,()->storage.stagePlainReport(ref,damaged));
        String second=storage.stagePlainReport(ref,bytes);
        assertThrows(IOException.class,()->storage.promotePlainReport(ref,second));
        assertArrayEquals(bytes,Files.readAllBytes(root.resolve(dest)));
    }
}
