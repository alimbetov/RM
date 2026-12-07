package kz.rm.http;

import kz.rm.intelligence.IntelligenceController;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

class NativeAnalyticalJsonQualificationTest {
    private final JsonMapper parser=JsonMapper.builder().build();
    private void dates(String json){
        NativeStrictJsonAdvice.validateRecord(parser.readTree("{\"anchors\":"+json+"}"),
            IntelligenceController.PatternInput.class);
        NativeStrictJsonAdvice.validateRecord(parser.readTree("{\"anchors\":"+json+"}"),
            IntelligenceController.WindowInput.class);
        NativeStrictJsonAdvice.validateRecord(parser.readTree("{\"anchors\":"+json+"}"),
            IntelligenceController.DashboardInput.class);
    }
    @Test void analyticalDateListHasExplicitStrictWireContract(){
        assertThatCode(()->dates("[\"2026-01-01\",\"2026-01-02\"]")).doesNotThrowAnyException();
        for(String invalid:java.util.List.of("[null]","[20260101]","[\"2026-02-30\"]",
                "[\"2026-01-01T00:00:00Z\"]","{}","\"2026-01-01\"",
                "["+"\"2026-01-01\",".repeat(12)+"\"2026-01-02\"]"))
            assertThatThrownBy(()->dates(invalid)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void dashboardScopesAreExplicitBoundedStrictRecords(){
        String scope="{\"metric\":\"BOOKED_ORDERS\",\"calendarVersion\":1,\"period\":\"D\",\"anchor\":\"2026-01-01\",\"warehouses\":[]}";
        assertThatCode(()->NativeStrictJsonAdvice.validateRecord(parser.readTree("{\"scopes\":["+scope+"]}"),
            IntelligenceController.DashboardInput.class)).doesNotThrowAnyException();
        for(String invalid:java.util.List.of("[null]","[1]","["+scope.replace("\"calendarVersion\":1","\"calendarVersion\":\"1\"")+"]",
                "["+scope.replace("\"warehouses\":[]","\"unknown\":true")+"]","["+scope+","+scope+","+scope+","+scope+"]"))
            assertThatThrownBy(()->NativeStrictJsonAdvice.validateRecord(parser.readTree("{\"scopes\":"+invalid+"}"),
                IntelligenceController.DashboardInput.class)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void noGeneralListTypeAdmission(){
        assertThatThrownBy(()->NativeStrictJsonAdvice.validateRecord(parser.readTree("{\"dates\":[\"2026-01-01\"]}"),
            Unqualified.class)).isInstanceOf(IllegalArgumentException.class);
    }
    record Unqualified(java.util.List<java.time.LocalDate> dates){}
}
