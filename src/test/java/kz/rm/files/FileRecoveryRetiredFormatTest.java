package kz.rm.files;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import java.sql.ResultSet;
import java.util.UUID;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

class FileRecoveryRetiredFormatTest {
    @Test void historicalPointerIsNotReadOrDeleted() throws Exception {
        var jdbc=mock(JdbcTemplate.class);
        var storage=mock(FileStoragePort.class);
        var manager=mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        UUID tenant=UUID.randomUUID(),file=UUID.randomUUID();
        String key=tenant+"/"+file+"/final-v1-"+UUID.randomUUID();
        var rs=mock(ResultSet.class);
        when(rs.next()).thenReturn(true);
        when(rs.getString(1)).thenReturn("AVAILABLE");
        when(rs.getString(2)).thenReturn("CLEAN");
        when(rs.getString(5)).thenReturn(key);
        when(rs.getLong(6)).thenReturn(100L);
        when(rs.getString(7)).thenReturn("a".repeat(64));
        when(rs.getString(8)).thenReturn("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        when(rs.getObject(9,Integer.class)).thenReturn(1);
        when(rs.getString(10)).thenReturn("CONFIDENTIAL");
        when(jdbc.query(anyString(),any(ResultSetExtractor.class),eq(tenant),eq(file)))
            .thenAnswer(call->((ResultSetExtractor<?>)call.getArgument(1)).extractData(rs));
        var recovery=new FileRecoveryService(jdbc,storage,manager,mock(MediaFileLifecycle.class));
        assertEquals("LEGACY_UNSUPPORTED",recovery.reconcileOne(tenant,file).outcome());
        verifyNoInteractions(storage);
    }
}
