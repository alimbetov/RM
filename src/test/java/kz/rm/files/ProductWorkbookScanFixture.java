package kz.rm.files;

import kz.rm.onboard.ProductWorkbookR1a;
import java.io.InputStream;

/** Test-only synthetic CLEAN adapter, no live antivirus claim. */
public final class ProductWorkbookScanFixture {
    private ProductWorkbookScanFixture(){}
    public static ProductWorkbookScanAdmission.Scanned clean(byte[] bytes,String locale,String marker){
        var scanner=new FileScanPort(){
            @Override public Verdict scan(String key){throw new AssertionError("No staging");}
            @Override public Verdict scanProductWorkbook(InputStream input,long length){
                try{if(input.readAllBytes().length!=length)throw new AssertionError("Scan length");}
                catch(java.io.IOException e){throw new AssertionError(e);}
                return Verdict.CLEAN;
            }
        };
        return new ProductWorkbookScanAdmission(scanner).scanBound(bytes,locale,marker);
    }
}
