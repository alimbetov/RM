package kz.rm.http;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.http.HttpHeaders;
import java.net.URI;

/** One safe RFC 9457 representation. No exception text, URI query or identifiers. */
public final class RmProblems {
    private RmProblems(){}
    public static ProblemDetail detail(HttpStatus status,String code) {
        ProblemDetail body=ProblemDetail.forStatusAndDetail(status,status.getReasonPhrase());
        body.setType(URI.create("urn:rm:problem:"+code.toLowerCase(java.util.Locale.ROOT).replace('_','-')));
        body.setTitle(status.getReasonPhrase());
        body.setProperty("code",code);
        return body;
    }
    public static ResponseEntity<ProblemDetail> response(HttpStatus status,String code) {
        var builder=ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.CACHE_CONTROL,"no-store");
        if(status==HttpStatus.SERVICE_UNAVAILABLE || status==HttpStatus.TOO_MANY_REQUESTS)
            builder.header(HttpHeaders.RETRY_AFTER,"60");
        return builder.body(detail(status,code));
    }
}
