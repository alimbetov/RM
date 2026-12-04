package kz.rm.http;

import java.lang.annotation.*;

/**
 * Source-review metadata only. Never grants a permission or production admission.
 * AUDITED is a derived exact-SHA qualification result, not a source annotation
 * that developers can self-award. Unannotated handlers are NOT_AUDITED.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE,ElementType.METHOD})
public @interface BusinessApiAudit {
    enum Status { SOURCE_REVIEWED, NEEDS_REWORK }
    Status status();
    String[] findings() default {};
    String[] journeys() default {};
}
