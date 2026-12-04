package kz.rm.files;

import kz.rm.onboard.ProductWorkbookR1a;
import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.Objects;

/** Development-only adapter, not a bean or public upload API. Invoke only
 * after authenticating/admitting the request, outside long DB transactions.
 * Re-admit actor and owner data before any preview; CLEAN is not authorization. */
public final class ProductWorkbookScanAdmission {
    private static final java.util.concurrent.Semaphore IN_FLIGHT=new java.util.concurrent.Semaphore(2);
    private final FileScanPort scanner;
    private final ProductWorkbookR1a codec=new ProductWorkbookR1a();
    ProductWorkbookScanAdmission(FileScanPort scanner){this.scanner=Objects.requireNonNull(scanner);}
    /** Evidence of a CLEAN scan of the exact bytes consumed by the parser.
     * Never construct from a request DTO or treat as an authorization grant. */
    public static final class Scanned {
        private final String fileSha256,locale,marker;
        private final ProductWorkbookR1a.Parsed parsed;
        private Scanned(String hash,String locale,String marker,ProductWorkbookR1a.Parsed parsed){
            this.fileSha256=hash;this.locale=locale;this.marker=marker;this.parsed=parsed;
        }
        public String fileSha256(){return fileSha256;}
        public String locale(){return locale;}
        public String marker(){return marker;}
        public ProductWorkbookR1a.Parsed parsed(){return parsed;}
    }
    public ProductWorkbookR1a.Parsed scanAndParse(byte[] input,String locale,String expectedMarker){
        return scanBound(input,locale,expectedMarker).parsed();
    }
    public Scanned scanBound(byte[] input,String locale,String expectedMarker){
        if(input==null||input.length==0)
            throw new ProductWorkbookR1a.WorkbookRejected(ProductWorkbookR1a.Code.XLSX_INVALID_FORMAT);
        if(input.length>ProductWorkbookR1a.MAX_BYTES)
            throw new ProductWorkbookR1a.WorkbookRejected(ProductWorkbookR1a.Code.XLSX_LIMIT_EXCEEDED);
        if(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("XLSX_SCAN_OUTSIDE_TRANSACTION_REQUIRED");
        if(!IN_FLIGHT.tryAcquire())throw new ProductWorkbookR1a.WorkbookRejected(ProductWorkbookR1a.Code.XLSX_BUSY);
        byte[] snapshot=null;
        try{
            snapshot=input.clone();
            FileScanPort.Verdict result;
            try{result=scanner.scanProductWorkbook(new ByteArrayInputStream(snapshot),snapshot.length);}
            catch(RuntimeException unavailable){result=FileScanPort.Verdict.ERROR;}
            if(result!=FileScanPort.Verdict.CLEAN)
                throw new ProductWorkbookR1a.WorkbookRejected(ProductWorkbookR1a.Code.XLSX_SCAN_DENIED);
            var parsed=codec.parseBound(snapshot,locale,expectedMarker);
            try{
                String hash=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(snapshot));
                return new Scanned(hash,locale,expectedMarker,parsed);
            }catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException("SHA-256 unavailable",impossible);}
        }finally{
            if(snapshot!=null)Arrays.fill(snapshot,(byte)0);
            IN_FLIGHT.release();
        }
    }
}
