package kz.rm.files;

import kz.rm.onboard.ProductWorkbookR1a;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

class ProductWorkbookScanAdmissionTest {
    private byte[] sample(){
        return new ProductWorkbookR1a().template(new ProductWorkbookR1a.TemplateContext("en","server-marker",List.of()));
    }
    private FileScanPort scanner(FileScanPort.Verdict verdict,AtomicInteger calls){
        return new FileScanPort(){
            @Override public Verdict scan(String stagingKey){throw new AssertionError("No staged object");}
            @Override public Verdict scanProductWorkbook(InputStream input,long size){
                calls.incrementAndGet();
                try{assertThat(input.readAllBytes()).hasSize((int)size);}
                catch(IOException e){throw new AssertionError(e);}
                return verdict;
            }
        };
    }
    @Test void cleanIsRequiredBeforeBoundParser(){
        var calls=new AtomicInteger();
        var bytes=sample();
        for(var verdict:List.of(FileScanPort.Verdict.INFECTED,FileScanPort.Verdict.ERROR)){
            var admission=new ProductWorkbookScanAdmission(scanner(verdict,calls));
            assertThatThrownBy(()->admission.scanAndParse(bytes,"en","server-marker"))
                .isInstanceOfSatisfying(ProductWorkbookR1a.WorkbookRejected.class,
                    e->assertThat(e.code()).isEqualTo(ProductWorkbookR1a.Code.XLSX_SCAN_DENIED));
        }
        var clean=new ProductWorkbookScanAdmission(scanner(FileScanPort.Verdict.CLEAN,calls));
        assertThat(clean.scanAndParse(bytes,"en","server-marker").rows()).isEmpty();
        assertThatThrownBy(()->clean.scanAndParse(bytes,"en","other-marker"))
            .isInstanceOfSatisfying(ProductWorkbookR1a.WorkbookRejected.class,
                e->assertThat(e.code()).isEqualTo(ProductWorkbookR1a.Code.TEMPLATE_CONTEXT_CHANGED));
        assertThat(calls.get()).isEqualTo(4);
    }
    @Test void defaultScannerAndOversizedFileFailClosed(){
        var admission=new ProductWorkbookScanAdmission(new UnavailableFileScanner());
        assertThatThrownBy(()->admission.scanAndParse(sample(),"en","server-marker"))
            .isInstanceOfSatisfying(ProductWorkbookR1a.WorkbookRejected.class,
                e->assertThat(e.code()).isEqualTo(ProductWorkbookR1a.Code.XLSX_SCAN_DENIED));
        var calls=new AtomicInteger();
        var clean=new ProductWorkbookScanAdmission(scanner(FileScanPort.Verdict.CLEAN,calls));
        assertThatThrownBy(()->clean.scanAndParse(new byte[ProductWorkbookR1a.MAX_BYTES+1],"en","server-marker"))
            .isInstanceOfSatisfying(ProductWorkbookR1a.WorkbookRejected.class,
                e->assertThat(e.code()).isEqualTo(ProductWorkbookR1a.Code.XLSX_LIMIT_EXCEEDED));
        assertThat(calls.get()).isZero();
    }
}
