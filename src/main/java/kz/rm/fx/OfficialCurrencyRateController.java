package kz.rm.fx;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kz.rm.iam.NativeSessionCookie;
import kz.rm.iam.NativeSessionService;
import kz.rm.validation.RmValidationRules;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Qualification-only REST boundary; services own authorization and business rules. */
@RestController
@RequestMapping("/api/v1/reference/fx")
@ConditionalOnProperty(name="rm.security.native.qualification-enabled",havingValue="true")
public class OfficialCurrencyRateController {
    private final NativeSessionService sessions;
    private final NbrkRateSnapshotReader rates;
    public OfficialCurrencyRateController(NativeSessionService sessions,NbrkRateSnapshotReader rates) {
        this.sessions=sessions;
        this.rates=rates;
    }


    @GetMapping("/nbrk/{currency}")
    public org.springframework.http.ResponseEntity<NbrkRateSnapshotReader.Revision> latest(HttpServletRequest request,@PathVariable @Pattern(regexp=RmValidationRules.CURRENCY_CODE) String currency,@RequestParam LocalDate date) {
        return sessions.withActor(NativeSessionCookie.require(request),a->org.springframework.http.ResponseEntity.of(rates.latest(currency,date)));
    }

    @GetMapping("/nbrk/{currency}/revisions")
    public List<NbrkRateSnapshotReader.Revision> revisions(HttpServletRequest request,@PathVariable @Pattern(regexp=RmValidationRules.CURRENCY_CODE) String currency,@RequestParam LocalDate date) {
        return sessions.withActor(NativeSessionCookie.require(request),a->rates.revisions(currency,date));
    }

}
