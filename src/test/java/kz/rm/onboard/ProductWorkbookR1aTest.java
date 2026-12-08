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
        for(String name:List.of("../evil.xml","xl/vbaProject.bin","xl/embeddings/oleObject1.bin","xl/externalLinks/externalLink1.xml","xl/fonts/font1.fntdata")){
            byte[] bytes=archive(name,new byte[]{1});
            assertThatThrownBy(()->codec.parse(bytes,"en")).isInstanceOfSatisfying(WorkbookRejected.class,
                    ex->assertThat(ex.code()).isEqualTo(Code.XLSX_UNSAFE_CONTENT));
        }
        // Calc's unused default is safe only as the exact root-level metadata pair.
        String declaration="<Default Extension=\"fntdata\" ContentType=\"application/x-fontdata\"/>";
        byte[] blank=template("en");
        try(var in=new ZipInputStream(new ByteArrayInputStream(blank));
            var out=new ByteArrayOutputStream();var zip=new ZipOutputStream(out)){
            boolean changed=false;
            for(var entry=in.getNextEntry();entry!=null;entry=in.getNextEntry()){
                byte[] part=in.readAllBytes();
                if("[Content_Types].xml".equals(entry.getName())){
                    String xml=new String(part,java.nio.charset.StandardCharsets.UTF_8);
                    assertThat(xml).contains("</Types>").doesNotContain("application/x-fontdata");
                    part=xml.replace("</Types>",declaration+"</Types>").getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    changed=true;
                }
                zip.putNextEntry(new ZipEntry(entry.getName()));zip.write(part);zip.closeEntry();
            }
            zip.finish();assertThat(changed).isTrue();
            assertThat(ProductWorkbookZip.preflight(out.toByteArray())).isNotEmpty();
            assertThat(codec.parse(out.toByteArray(),"en").rows()).isEmpty();
        }
        String types="<Types xmlns='http://schemas.openxmlformats.org/package/2006/content-types'>";
        for(String bad:List.of(
            "<Default Extension='xml' ContentType='application/x-fontdata'/>",
            "<Default Extension='fntdata' ContentType='application/x-fontdata' unexpected='1'/>",
            "<Override PartName='/xl/workbook.xml' ContentType='application/x-fontdata'/>",
            "<Default Extension='fntdata' ContentType='application/octet-stream'/>")){
            byte[] bytes=archive("[Content_Types].xml",(types+bad+"</Types>").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertThatThrownBy(()->ProductWorkbookZip.preflight(bytes)).isInstanceOfSatisfying(WorkbookRejected.class,
                e->assertThat(e.code()).isEqualTo(Code.XLSX_UNSAFE_CONTENT));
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

    @Test void boundContextRejectsAlteredMarkerAndGroupCodeIsExact()throws Exception{
        var bytes=edit(template("ru"),book->{
            fill(book,2,"ABC");
            book.getSheet("RM_DATA").getRow(2).createCell(3,CellType.STRING).setCellValue("a");
        });
        assertThatThrownBy(()->codec.parseBound(bytes,"ru","other-context"))
            .isInstanceOfSatisfying(WorkbookRejected.class,e->assertThat(e.code()).isEqualTo(Code.TEMPLATE_CONTEXT_CHANGED));
        assertThat(codec.parseBound(bytes,"ru","diagnostic-context").issues())
            .contains(new Issue(3,"groupCode",Code.FIELD_INVALID,Severity.ERROR));
    }
    @Test void diagnosticExportRebuildsTrustedDictionaryAndKeepsRowPositions()throws Exception{
        var input=edit(template("ru"),book->{
            fill(book,2,"000123");fill(book,4,"000123");
            var row=book.getSheet("RM_DATA").getRow(4);
            row.getCell(1).setCellValue("=literal text");
            row.createCell(4,CellType.STRING).setCellValue("0.00001");
            row.createCell(5).setCellValue(1234567890123456d);
            book.getSheet("RM_DICT").getRow(1).getCell(1).setCellValue("Untrusted uploaded label");
        });
        var context=new TemplateContext("ru","diagnostic-context",List.of(new Group("A","Current authorized label")));
        var errors=codec.errorWorkbook(input,context);
        try(var book=new XSSFWorkbook(new ByteArrayInputStream(errors))){
            assertThat(book.getSheet("RM_DICT").getRow(1).getCell(1).getStringCellValue()).isEqualTo("Current authorized label");
            assertThat(book.getSheet("RM_DATA").getRow(4).getCell(1).getCellType()).isEqualTo(CellType.STRING);
            assertThat(book.getSheet("RM_DATA").getRow(4).getCell(5)).isNull();
            assertThat(book.getSheet("RM_ERRORS").getLastRowNum()).isEqualTo(4);
        }
        var parsed=codec.parseBound(errors,"ru","diagnostic-context");
        assertThat(parsed.rows()).extracting(ProductRow::rowNo).containsExactly(3,5);
        assertThat(parsed.structurallyValid()).isFalse();
        byte[] corrected=edit(errors,book->{
            var row=book.getSheet("RM_DATA").getRow(4);
            row.getCell(0).setCellValue("000124");row.getCell(4).setCellValue("12.50");
        });
        assertThat(codec.parseBound(corrected,"ru","diagnostic-context").structurallyValid()).isTrue();
    }
    @Test void rejectsArbitraryDefinedNameAndDuplicateCoordinatesBeforePoi()throws Exception{
        byte[] bad=edit(template("en"),book->{
            var name=book.createName();name.setNameName("UNAPPROVED_NAME");name.setRefersToFormula("RM_DATA!$A$1");
        });
        assertThatThrownBy(()->codec.parse(bad,"en")).isInstanceOfSatisfying(WorkbookRejected.class,
                e->assertThat(e.code()).isEqualTo(Code.XLSX_UNSAFE_CONTENT));
        String extPrefix="<workbook xmlns='http://schemas.openxmlformats.org/spreadsheetml/2006/main'>"
            +"<extLst><ext xmlns:loext='http://schemas.libreoffice.org/' uri='{7626C862-2A13-11E5-B345-FEFF819CDC9F}'>";
        for(String unsafe:List.of(
            "<loext:extCalcPr stringRefSyntax='UnreviewedSyntax'/>",
            "<loext:extCalcPr stringRefSyntax='CalcA1ExcelA1' unexpected='1'/>",
            "<loext:extCalcPr stringRefSyntax='CalcA1ExcelA1'><f>1+1</f></loext:extCalcPr>",
            "<loext:extCalcPr stringRefSyntax='CalcA1ExcelA1'/><loext:extra/>")){
            byte[] extension=(extPrefix+unsafe+"</ext></extLst></workbook>").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            assertThatThrownBy(()->codec.parse(archive("xl/workbook.xml",extension),"en"))
                .isInstanceOfSatisfying(WorkbookRejected.class,e->assertThat(e.code()).isEqualTo(Code.XLSX_UNSAFE_CONTENT));
        }
        var xml=("<worksheet xmlns='http://schemas.openxmlformats.org/spreadsheetml/2006/main'>"+
            "<sheetData><row r='3'><c r='A3'/><c r='A3'/></row></sheetData></worksheet>")
            .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertThatThrownBy(()->codec.parse(archive("xl/worksheets/sheet1.xml",xml),"en"))
            .isInstanceOfSatisfying(WorkbookRejected.class,e->assertThat(e.code()).isEqualTo(Code.XLSX_INVALID_LAYOUT));
    }


    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="RM_ONBOARD_R1D_OFFICE",matches="true")
    void onboardR1dActualLibreOfficeRoundtripPreservesExactLiteralValues()throws Exception{
        var dir=java.nio.file.Files.createTempDirectory("rm-onboard-office-");
        try{
            var out=java.nio.file.Files.createDirectory(dir.resolve("out"));
            for(String locale:List.of("ru","kk","en")){
                byte[] source=edit(template(locale),book->{
                    fill(book,2,"000123");
                    var row=book.getSheet("RM_DATA").getRow(2);
                    row.createCell(3,CellType.STRING).setCellValue("A");
                    row.createCell(4,CellType.STRING).setCellValue("999999999999999.9999");
                    row.createCell(5,CellType.STRING).setCellValue("2.5000");
                });
                var file=dir.resolve(locale+".xlsx");java.nio.file.Files.write(file,source);
                var process=new ProcessBuilder("libreoffice","-env:UserInstallation="+dir.resolve("profile").toUri(),
                    "--headless","--convert-to","xlsx:Calc MS Excel 2007 XML","--outdir",out.toString(),file.toString())
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
                try{
                    if(!process.waitFor(60,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("LibreOffice timeout");
                    assertThat(process.exitValue()).isZero();
                }finally{if(process.isAlive()){process.destroyForcibly();process.waitFor(10,java.util.concurrent.TimeUnit.SECONDS);}}
                byte[] roundtrip=java.nio.file.Files.readAllBytes(out.resolve(file.getFileName()));
                ProductWorkbookR1a.Parsed parsed;
                try{
                    parsed=codec.parseBound(roundtrip,locale,"diagnostic-context");
                }catch(WorkbookRejected rejected){
                    // Only this generated synthetic fixture may be logged, never an uploaded workbook.
                    try(var zip=new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(roundtrip))){
                        for(var entry=zip.getNextEntry();entry!=null;entry=zip.getNextEntry()){
                            if("[Content_Types].xml".equals(entry.getName())){
                                String typesXml=new String(zip.readNBytes(16384),java.nio.charset.StandardCharsets.UTF_8);
                                System.out.println("ONBOARD_SYNTHETIC_CONTENT_TYPES "+typesXml);
                                continue;
                            }
                            if(!"xl/workbook.xml".equals(entry.getName()))continue;
                            String xml=new String(zip.readNBytes(262144),java.nio.charset.StandardCharsets.UTF_8);
                            int from=xml.indexOf("<extLst"),to=xml.indexOf("</extLst>",from);
                            if(from>=0&&to>=from&&to-from<=4096)
                                System.out.println("ONBOARD_SYNTHETIC_CALC_EXTENSION "+xml.substring(from,to+"</extLst>".length()));
                        }
                    }
                    throw rejected;
                }
                assertThat(parsed.structurallyValid()).isTrue();
                var r=parsed.rows().getFirst();assertThat(r.sku()).isEqualTo("000123");
                assertThat(r.groupCode()).isEqualTo("A");
                assertThat(r.unitPrice()).isEqualByComparingTo("999999999999999.9999");
                assertThat(r.quantityDelta()).isEqualByComparingTo("2.5");
            }
        }finally{
            try(var paths=java.nio.file.Files.walk(dir)){
                for(var path:paths.sorted(Comparator.reverseOrder()).toList())java.nio.file.Files.deleteIfExists(path);
            }
        }
    }
    @Test void arbitraryConditionalFormattingFormulaAndValidationRangeRemainDenied()throws Exception{
        String ns="http://schemas.openxmlformats.org/spreadsheetml/2006/main";
        for(String content:List.of(
            "<conditionalFormatting sqref='A3'><cfRule type='expression' priority='1'><formula>1+1</formula></cfRule></conditionalFormatting>",
            "<dataValidations><dataValidation type='list' sqref='A3'><formula1>RM_GROUP_CODES</formula1></dataValidation></dataValidations>",
            "<dataValidations><dataValidation type='list' sqref='D3:D1002'><formula1>RM_GROUP_CODES</formula1><formula2>1+1</formula2></dataValidation></dataValidations>")){
            var xml=("<worksheet xmlns='"+ns+"'>"+content+"</worksheet>").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            assertThatThrownBy(()->codec.parse(archive("xl/worksheets/sheet1.xml",xml),"en"))
                .isInstanceOfSatisfying(WorkbookRejected.class,e->assertThat(e.code()).isEqualTo(Code.XLSX_UNSAFE_CONTENT));
        }
    }

}
