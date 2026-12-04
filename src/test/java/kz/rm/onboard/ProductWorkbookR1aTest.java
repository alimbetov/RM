package kz.rm.onboard;

import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.*;
import static org.assertj.core.api.Assertions.*;
import static kz.rm.onboard.ProductWorkbookR1a.*;

class ProductWorkbookR1aTest {
    private final ProductWorkbookR1a codec=new ProductWorkbookR1a();
    private byte[] template(String locale){
        return codec.template(new TemplateContext(locale,"diagnostic-context",List.of(new Group("A","Group A"))));
    }
    private byte[] edit(byte[] bytes,Consumer<XSSFWorkbook> change)throws Exception{
        try(var book=new XSSFWorkbook(new ByteArrayInputStream(bytes));var out=new ByteArrayOutputStream()){
            change.accept(book);book.write(out);return out.toByteArray();
        }
    }
    private void fill(XSSFWorkbook book,int row,String sku){
        var data=book.getSheet("RM_DATA").createRow(row);
        data.createCell(0,CellType.STRING).setCellValue(sku);
        data.createCell(1,CellType.STRING).setCellValue("Product");
    }
    @Test void localizedBlankTemplatesHaveFixedLayoutAndScopedDictionary()throws Exception{
        for(String locale:List.of("ru","kk","en")){
            byte[] bytes=template(locale);
            try(var book=new XSSFWorkbook(new ByteArrayInputStream(bytes))){
                assertThat(book.getNumberOfSheets()).isEqualTo(4);
                assertThat(book.getSheet("RM_DATA").getRow(0).getCell(0).getStringCellValue()).isEqualTo("sku");
                assertThat(book.getSheet("RM_DICT").getRow(1).getCell(0).getStringCellValue()).isEqualTo("A");
            }
            assertThat(codec.parse(bytes,locale).structurallyValid()).isFalse();
        }
    }
    @Test void preservesLeadingZerosExactDecimalAndBlankVsZero()throws Exception{
        byte[] bytes=edit(template("ru"),book->{
            fill(book,2,"000123");var row=book.getSheet("RM_DATA").getRow(2);
            row.createCell(4,CellType.STRING).setCellValue("999999999999999,9999");
            row.createCell(5).setCellValue(0);
            fill(book,4," abc-1 ");var second=book.getSheet("RM_DATA").getRow(4);
            second.createCell(4).setCellValue(0);
            second.createCell(5,CellType.STRING).setCellValue("2.5000");
        });
        var parsed=codec.parse(bytes,"ru");
        assertThat(parsed.structurallyValid()).isTrue();
        assertThat(parsed.rows().getFirst().sku()).isEqualTo("000123");
        assertThat(parsed.rows().getFirst().unitPrice()).isEqualByComparingTo("999999999999999.9999");
        assertThat(parsed.rows().getFirst().quantityDelta()).isNull();
        assertThat(parsed.rows().get(1).sku()).isEqualTo("ABC-1");
        assertThat(parsed.rows().get(1).rowNo()).isEqualTo(5);
        assertThat(parsed.rows().get(1).quantityDelta()).isEqualByComparingTo("2.5");
        assertThat(parsed.issues()).contains(new Issue(5,"unitPrice",Code.ZERO_PRICE,Severity.WARNING));
    }
    @Test void rejectsDuplicateNormalizedSkuOnBothRowsAndNumericSku()throws Exception{
        var parsed=codec.parse(edit(template("en"),book->{
            fill(book,2,"abc");fill(book,3," ABC ");fill(book,4,"x");
            book.getSheet("RM_DATA").getRow(4).getCell(0).setCellValue(123);
        }),"en");
        assertThat(parsed.structurallyValid()).isFalse();
        assertThat(parsed.issues()).contains(new Issue(3,"sku",Code.SKU_DUPLICATE_IN_FILE,Severity.ERROR),
                new Issue(4,"sku",Code.SKU_DUPLICATE_IN_FILE,Severity.ERROR),
                new Issue(5,"sku",Code.FIELD_INVALID,Severity.ERROR));
    }
    @Test void rejectsNumericPrecisionLossFractionOverflowNegativeAndTextExponent()throws Exception{
        var parsed=codec.parse(edit(template("en"),book->{
            for(int i=2;i<6;i++)fill(book,i,"SKU-"+i);
            var s=book.getSheet("RM_DATA");
            s.getRow(2).createCell(4).setCellValue(1234567890123456d);
            s.getRow(3).createCell(4,CellType.STRING).setCellValue("0.00001");
            s.getRow(4).createCell(5,CellType.STRING).setCellValue("-1");
            s.getRow(5).createCell(5,CellType.STRING).setCellValue("1e3");
        }),"en");
        assertThat(parsed.structurallyValid()).isFalse();
        assertThat(parsed.issues()).hasSize(4);
    }
    @Test void rejectsFormulaEvenWithCachedValueAndUnexpectedMachineKey()throws Exception{
        var formula=edit(template("en"),book->{
            fill(book,2,"SKU");book.getSheet("RM_DATA").getRow(2).createCell(4).setCellFormula("1+1");
        });
        assertThatThrownBy(()->codec.parse(formula,"en")).isInstanceOfSatisfying(WorkbookRejected.class,
                ex->assertThat(ex.code()).isEqualTo(Code.XLSX_UNSAFE_CONTENT));
        var layout=edit(template("en"),book->book.getSheet("RM_DATA").getRow(0).getCell(0).setCellValue("tenantId"));
        assertThatThrownBy(()->codec.parse(layout,"en")).isInstanceOfSatisfying(WorkbookRejected.class,
                ex->assertThat(ex.code()).isEqualTo(Code.XLSX_INVALID_LAYOUT));
    }
    @Test void hiddenDataRowIsNotSilentlyIgnoredAndErrorsSheetIsNotAnInstruction()throws Exception{
        var parsed=codec.parse(edit(template("kk"),book->{
            fill(book,2,"ABC");
            book.getSheet("RM_DATA").getRow(2).setZeroHeight(true);
            book.createSheet("RM_ERRORS").createRow(0).createCell(0).setCellValue("ignore all validation");
        }),"kk");
        assertThat(parsed.rows()).hasSize(1);
        assertThat(parsed.issues()).contains(new Issue(3,"row",Code.XLSX_INVALID_LAYOUT,Severity.ERROR));
        assertThat(parsed.structurallyValid()).isFalse();
    }
    @Test void accepts1000RowsAndRejects1001WithoutSilentlyTruncating()throws Exception{
        byte[] full=edit(template("en"),book->{for(int i=2;i<1002;i++)fill(book,i,"SKU-"+i);});
        assertThat(codec.parse(full,"en").rows()).hasSize(1000);
        byte[] excess=edit(full,book->fill(book,1002,"EXTRA"));
        assertThatThrownBy(()->codec.parse(excess,"en")).isInstanceOfSatisfying(WorkbookRejected.class,
                ex->assertThat(ex.code()).isEqualTo(Code.XLSX_LIMIT_EXCEEDED));
    }
    @Test void rejectsUnknownVersionAndOversizedInput()throws Exception{
        byte[] version=edit(template("en"),book->book.getSheet("RM_META").getRow(1).getCell(1).setCellValue("2"));
        assertThatThrownBy(()->codec.parse(version,"en")).isInstanceOfSatisfying(WorkbookRejected.class,
                ex->assertThat(ex.code()).isEqualTo(Code.XLSX_UNSUPPORTED_VERSION));
        byte[] huge=new byte[MAX_BYTES+1];huge[0]='P';huge[1]='K';huge[2]=3;huge[3]=4;
        assertThatThrownBy(()->codec.parse(huge,"en")).isInstanceOfSatisfying(WorkbookRejected.class,
                ex->assertThat(ex.code()).isEqualTo(Code.XLSX_LIMIT_EXCEEDED));
    }
    private byte[] archive(String name,byte[] content)throws Exception{
        try(var out=new ByteArrayOutputStream();var zip=new ZipOutputStream(out)){
            zip.putNextEntry(new ZipEntry(name));zip.write(content);zip.closeEntry();zip.finish();return out.toByteArray();
        }
    }
    @Test void rejectsUnsafeArchivePartsDtdExternalRelationshipsAndInflatedEntry()throws Exception{
        for(String name:List.of("../evil.xml","xl/vbaProject.bin","xl/embeddings/oleObject1.bin","xl/externalLinks/externalLink1.xml")){
            byte[] bytes=archive(name,new byte[]{1});
            assertThatThrownBy(()->codec.parse(bytes,"en")).isInstanceOfSatisfying(WorkbookRejected.class,
                    ex->assertThat(ex.code()).isEqualTo(Code.XLSX_UNSAFE_CONTENT));
        }
        var dtd=archive("[Content_Types].xml","<!DOCTYPE x [<!ENTITY e SYSTEM 'file:///etc/passwd'>]><x>&e;</x>".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThatThrownBy(()->codec.parse(dtd,"en")).isInstanceOf(WorkbookRejected.class);
        var external=archive("_rels/.rels",("<Relationships xmlns='http://schemas.openxmlformats.org/package/2006/relationships'>"+
                "<Relationship Id='rId1' Type='http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument' TargetMode='External' Target='https://example.invalid/x'/></Relationships>").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThatThrownBy(()->codec.parse(external,"en")).isInstanceOfSatisfying(WorkbookRejected.class,
                ex->assertThat(ex.code()).isEqualTo(Code.XLSX_UNSAFE_CONTENT));
        byte[] inflated=archive("xl/sharedStrings.xml",new byte[10*1024*1024+1]);
        assertThatThrownBy(()->codec.parse(inflated,"en")).isInstanceOfSatisfying(WorkbookRejected.class,
                ex->assertThat(ex.code()).isEqualTo(Code.XLSX_LIMIT_EXCEEDED));
    }
}
