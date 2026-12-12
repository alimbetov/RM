# RM-FE-P0-0-R1 — Session & Context transport candidate
Parent e5dfb41235667ac3dc1c85034e1a7f40b686add5; scope §21.2 P0-0, UP/BSR mapping remains candidate (CORE-IAM-01/02 and applicable IAM/ORG lifecycle).
## Contract reconciliation
| View | operation | method/path | source |
|---|---|---|---|
| IAM-P01 | rmCsrfBootstrap | GET /api/v1/iam/auth/csrf | IamAuthController |
| IAM-P01 | rmNativeLogin | POST /api/v1/iam/auth/login | IamAuthController |
| IAM-P01 | rmNativeLogout | POST /api/v1/iam/auth/logout | IamAuthController |
| IAM-P05 | rmIamOwnTenants | GET /api/v1/iam/me/tenants | IamAccessController |
| IAM-P05 | rmIamSelectTenant | POST /api/v1/iam/me/tenants/{tenantId}/select | IamAccessController |
| IAM-P06 | rmIamCreateTenant | POST /api/v1/iam/me/tenants | IamTenantController |

All six paths match frozen native-v1.routes and reviewed OpenAPI. Auth/CSRF/logout CSRF_ONLY; own tenant read/select/create SESSION. Controllers conditional on native qualification flag. Source blobs: auth controller b7d91b3774bae6917a417c3512570d3b83ed1ac0, access 8fab6205ea4d100cf7a47aefbd9c1e3130fa296f, tenant fb248485257eb73afd998e5018abfe97141f0b52, allowlist 1dccf8bde980aeaa134d5cafaf4818444a6866af, route inventory 13e6959357c99e5e8076ae28458a39df08f0a36c. OpenAPI auth 4aa3e38160b570be88343318aee4e995082cf98e, access 73f025682d926a6a940d2022b8e835d593a6ffa1. Tenant create requires additional boolean, previously absent from control draft; local projection adds it from source contract. Native HTTPS canonical origin remains mandatory, no CORS or security change. Client derives relative prefix using current /app/ location, no absolute hostname or alternate Origin. No new backend route; inventory/OpenAPI mutation N/A.
## View status
IAM-P01..06, IAM-P11, ORG-P05/08/10/11/12/14: PREVIEW_NONLIVE. 8 added, total 35/223. No real data fetch except health in running UI. Remaining 188 catalog-only (including HOLD/conditional). Historical CSV unchanged; this is a separate dated increment record.
## Open
Native session state coordinator with abort/generation guard and server revalidation; login/tenant switch/logout UI not mounted; registration/verify/reset/invitations and role/warehouse scope APIs still candidate. Exact profile and HTTPS real-browser evidence UI-GAP-01; positive/negative/foreign/revocation and unknown-outcome resolution. Do not retry create with a new UUID after unknown outcome; caller must reconcile server state. RU-only preview; actual locale/accessibility qualification open. No production, G1/G2, FAS or BSR promotion. Seven transport fixture tests and added registry test authored, execution pending. Full build and lock pending.
