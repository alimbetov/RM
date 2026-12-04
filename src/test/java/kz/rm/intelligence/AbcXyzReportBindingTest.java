package kz.rm.intelligence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.io.ByteArrayInputStream;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class AbcXyzReportBindingTest {
    @Test void diagnosticWorkbookUsesExactObservedResultWithoutQualifiedXyz() throws Exception {
        UUID tenant=UUID.randomUUID(),warehouse=UUID.randomUUID(),sku=UUID.randomUUID();
        Instant from=Instant.parse("2026-01-05T00:00:00Z"),to=from.plusSeconds(84L*86400);
        var item=new AuthorizedAbcXyzService.Item(sku,new BigDecimal("125.50"),"A",8,4,1,null,"UNKNOWN");
        var result=new AuthorizedAbcXyzService.Result(1,warehouse,"KZT",from,to,DataQuality.PARTIAL,
            "OBSERVED_POPULATION_ONLY_HISTORICAL_DEMAND_UNQUALIFIED","UTC_FIXED_7_DAY_FULFILLMENT",
            List.of(item),List.of(new AuthorizedAbcXyzService.Cell("A","UNKNOWN",1)));
        byte[] bytes=ReportTemplateRenderer.renderAbcXyz(new ReportTemplateOwnerBindings.Snapshot(tenant,to,42),result);
        try(var book=new XSSFWorkbook(new ByteArrayInputStream(bytes))){
            var sheet=book.getSheet("ObservedEvidence");
            var row=sheet.getRow(1);
            int col=0;
            assertThat(row.getCell(col).getStringCellValue()).isEqualTo(sku.toString());
            assertThat(row.getCell(col+1).getNumericCellValue()).isEqualTo(125.50);
            assertThat(row.getCell(col+2).getStringCellValue()).isEqualTo("A");
            assertThat(row.getCell(col+3).getNumericCellValue()).isEqualTo(8);
            assertThat(row.getCell(col+4).getNumericCellValue()).isEqualTo(4);
            assertThat(row.getCell(col+5).getNumericCellValue()).isEqualTo(1);
            assertThat(row.getCell(col+6).getCellType()).isEqualTo(org.apache.poi.ss.usermodel.CellType.BLANK);
            assertThat(row.getCell(col+7).getStringCellValue()).isEqualTo("UNKNOWN");
            assertThat(book.getNumberOfSheets()).isEqualTo(5);
            try(var original=ReportTemplateRenderer.open("RM-R08")){
                for(String name:List.of("Details","Matrix")){
                    var before=original.getSheet(name).getTables().getFirst();
                    var after=book.getSheet(name).getTables().getFirst();
                    assertThat(after.getArea().formatAsString()).isEqualTo(before.getArea().formatAsString());
                }
            }
        }
    }
    @Test void entireBoundedObservedPopulationIsRetained() throws Exception {
        UUID tenant=UUID.randomUUID(),warehouse=UUID.randomUUID();
        Instant from=Instant.parse("2026-01-05T00:00:00Z"),to=from.plusSeconds(84L*86400);
        var items=java.util.stream.IntStream.range(0,500).mapToObj(i->new AuthorizedAbcXyzService.Item(
            new UUID(0,i+1),BigDecimal.valueOf(i+1),"A",1,11,0,null,"UNKNOWN")).toList();
        var result=new AuthorizedAbcXyzService.Result(1,warehouse,"KZT",from,to,DataQuality.PARTIAL,
            "OBSERVED_POPULATION_ONLY_HISTORICAL_DEMAND_UNQUALIFIED","UTC_FIXED_7_DAY_FULFILLMENT",
            items,List.of(new AuthorizedAbcXyzService.Cell("A","UNKNOWN",500)));
        byte[] bytes=ReportTemplateRenderer.renderAbcXyz(new ReportTemplateOwnerBindings.Snapshot(tenant,to,42),result);
        try(var book=new XSSFWorkbook(new ByteArrayInputStream(bytes))){
            var sheet=book.getSheet("ObservedEvidence");
            assertThat(sheet.getLastRowNum()).isEqualTo(500);
            assertThat(sheet.getRow(500).getCell(0).getStringCellValue()).isEqualTo(new UUID(0,500).toString());
            assertThat(sheet.getRow(500).getCell(7).getStringCellValue()).isEqualTo("UNKNOWN");
        }
    }
}
