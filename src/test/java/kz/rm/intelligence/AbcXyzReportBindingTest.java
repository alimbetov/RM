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
            var sheet=book.getSheet("Details");
            var start=sheet.getTables().getFirst().getStartCellReference();
            var row=sheet.getRow(start.getRow()+1);
            int col=start.getCol();
            assertThat(row.getCell(col).getStringCellValue()).isEqualTo(sku.toString());
            assertThat(row.getCell(col+1).getNumericCellValue()).isEqualTo(125.50);
            assertThat(row.getCell(col+2).getStringCellValue()).isEqualTo("A");
            assertThat(row.getCell(col+3).getStringCellValue()).isEqualTo("8/4/1");
            assertThat(row.getCell(col+4).getStringCellValue()).isEqualTo("UNKNOWN");
            assertThat(book.getNumberOfSheets()).isEqualTo(4);
        }
    }
}
