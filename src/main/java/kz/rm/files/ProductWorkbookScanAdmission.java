package kz.rm.files;

import kz.rm.onboard.ProductWorkbookR1a;
import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.Objects;

/** Development-only adapter, not a bean or public upload API. Invoke only
 * after authenticating/admitting the request, outside long DB transactions.
 * Re-admit actor and owner data before any preview; CLEAN is not authorization. */
public final class ProductWorkbookScanAdmission {
    private final FileScanPort scanner;
    private final ProductWorkbookR1a codec=new ProductWorkbookR1a();
    ProductWorkbookScanAdmission(FileScanPort scanner){this.scanner=Objects.requireNonNull(scanner);}
    public ProductWorkbookR1a.Parsed scanAndParse(byte[] input,String locale,String expectedMarker){
        if(input==null||input.length==0)
            throw new ProductWorkbookR1a.WorkbookRejected(ProductWorkbookR1a.Code.XLSX_INVALID_FORMAT);
        if(input.length>ProductWorkbookR1a.MAX_BYTES)
            throw new ProductWorkbookR1a.WorkbookRejected(ProductWorkbookR1a.Code.XLSX_LIMIT_EXCEEDED);
        byte[] snapshot=input.clone();
        try{
            FileScanPort.Verdict result;
            try{result=scanner.scanProductWorkbook(new ByteArrayInputStream(snapshot),snapshot.length);}
            catch(RuntimeException unavailable){result=FileScanPort.Verdict.ERROR;}
            if(result!=FileScanPort.Verdict.CLEAN)
                throw new ProductWorkbookR1a.WorkbookRejected(ProductWorkbookR1a.Code.XLSX_SCAN_DENIED);
            return codec.parseBound(snapshot,locale,expectedMarker);
        }finally{Arrays.fill(snapshot,(byte)0);}
    }
}
