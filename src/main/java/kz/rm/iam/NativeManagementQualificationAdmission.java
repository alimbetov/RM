package kz.rm.iam;

import kz.rm.url.ApiRoutes;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;

/** Opt-in management qualification only; no worker, activation or delivery admission. */
final class NativeManagementQualificationAdmission {
    private NativeManagementQualificationAdmission() {}
    static void admit(AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry a,
                      boolean reporting,boolean evt) {
        if(reporting){
            a.requestMatchers(org.springframework.http.HttpMethod.GET,
                ApiRoutes.TENANTS+ApiRoutes.REPORT_TEMPLATES,
                ApiRoutes.TENANTS+ApiRoutes.REPORT_JOBS,
                ApiRoutes.TENANTS+ApiRoutes.REPORT_JOB_DETAIL).authenticated();
            a.requestMatchers(org.springframework.http.HttpMethod.POST,
                ApiRoutes.TENANTS+ApiRoutes.REPORT_JOBS,
                ApiRoutes.TENANTS+ApiRoutes.REPORT_JOB_RETRY).authenticated();
        }
        if(evt){
            a.requestMatchers(org.springframework.http.HttpMethod.GET,
                ApiRoutes.EVT_POLICIES,
                ApiRoutes.EVT_POLICIES+ApiRoutes.EVT_CATALOG,
                ApiRoutes.EVT_POLICIES+ApiRoutes.EVT_RULE,
                ApiRoutes.EVT_POLICIES+ApiRoutes.EVT_HISTORY).authenticated();
            a.requestMatchers(org.springframework.http.HttpMethod.POST,
                ApiRoutes.EVT_POLICIES,
                ApiRoutes.EVT_POLICIES+ApiRoutes.EVT_PREVIEW).authenticated();
            a.requestMatchers(org.springframework.http.HttpMethod.PUT,
                ApiRoutes.EVT_POLICIES+ApiRoutes.EVT_RULE,
                ApiRoutes.EVT_POLICIES+ApiRoutes.EVT_TRANSITION).authenticated();
        }
    }
}
