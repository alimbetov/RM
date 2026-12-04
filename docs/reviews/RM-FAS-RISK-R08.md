# RM-FAS-RISK-R08 — Files route evidence admission
Issue #25; RM-FAS-FINAL; MVP frozen; production HOLD. Reviewed parent 5192f542f1cb25fa02f95a5fcf06e89d250e4c05. Scope inventory: 4 controllers, 23 operations (18 Native, 5 OIDC); 0/23 promoted. No new production feature or defect asserted from missing proof.
Historical execution SHA 229927bb5d7b4cd392b050d4dcbfed19cd109f19: [W3 job 144891222740 / run 47288594867 attempt 1](https://github.com/alimbetov/RM/actions/runs/47288594867/job/144891222740), [artifact 15819811068](https://github.com/alimbetov/RM/actions/runs/47288594867/artifacts/15819811068) SHA-256 9d13900fb56ada4d0ae2f9c693565b2d5df3b679bb7fabd2ba548ab6e154616b. Job logs confirm 77/77 main PG cases and 8/8 avatar cases with no failures/errors/skips; six Native W3 cases and 15 media service cases. Required XML assertions and independent JVM exit markers passed. [RustFS job 144891223074 / run 47288594871 attempt 1](https://github.com/alimbetov/RM/actions/runs/47288594871/job/144891223074), [artifact 15819305838](https://github.com/alimbetov/RM/actions/runs/47288594871/artifacts/15819305838) SHA-256 f5486b8de9f2b4904273c01e6fc6c006ac0695bf9b8ebbc4db9dcff7d9a36454; 11 successful invocations, 8 phase-specific skips, no failures/errors. ZIP bytes not independently inspected.
At d8f2528ea7dd8401a36c8e659b15575f388c8c84 W3 and real infra jobs succeeded, artifacts 15821065457 (d3ea33ed5b8ed118d46839af5e8af8154016ba813c9fa29a28d5bacd3014a7c2) and 15819259408 (bcf89af4f9c3213d38d3a694fb54f3a63aa08bcbe6c0976055f8baa4d2fd4a61). Historical evidence is not current release admission.
## Native routes (tenant prefix /api/v1/tenants/{tenantId})
All 18 present in reviewed foundation OpenAPI; historical runtime parity test catalogOrganizationAndFileMetadataOpenApiMatchesNativeHandlers passed within 21/21 Storefront targeted run. Route-level semantic proof remains pending. N = nativeUploadFencesSessionAcrossScanAndRequiresExactReplay; A = avatarNativeHttpReturnsExactBytesAndRejectsDetachedOrRevokedReferences / avatarContactAndEmployeeNativeHttpRespectOwnerLifecycle / avatarFinalPopulatedHttpSqlBudgetAndBinaryUpload. W3 race methods retain independent SQL and JVM evidence but some invoke service directly rather than MVC.
| Controller | Method and relative path | Evidence / remaining |
|---|---|---|
| FileMetadata | POST /files/upload-intents | N HTTP begin; replay and changed payload HTTP assertions added, execution pending |
| FileMetadata | GET /files/upload-intents/{fileId} | owner STAGED and tenant/uploader SQL fence; new HTTP reopen, same-tenant foreign uploader and terminal denial candidate |
| FileMetadata | PUT /files/upload-intents/{fileId}/content | N HTTP bad size, exact available replay, changed bytes, revoked session; initial clean completion via fixture; real scanner HTTP admission pending |
| FileMetadata | GET /files/avatars/{ownerType}/{ownerId} | A; full owner scope/contract mapping pending |
| FileMetadata | PUT /files/avatars/{ownerType}/{ownerId} | A; lifecycle/replacement/no-effect mapping pending |
| FileMetadata | POST /files/customer-attachments | w3q13CrmAttachAndDeleteAreMutuallyExclusive HTTP + SQL; full scope pending |
| FileMetadata | GET /files/customers/{customerId}/attachments | route-specific execution mapping pending |
| FileMetadata | DELETE /files/customer-attachments/{attachmentId} | route-specific execution mapping pending |
| EnterpriseMedia | POST /files/media/upload-intents | N HTTP image admitted, PDF denied; replay/tenant proof pending |
| EnterpriseMedia | GET /files/media | N HTTP scope, MIME and permission; paging/tenant proof pending |
| EnterpriseMedia | GET /files/media/{fileId}/content | N HTTP exact bytes, scope and RBAC revoke; w3q13DeleteDuringGalleryScanAndPrivateReadPreventsAdmission service race; tenant proof pending |
| EnterpriseMedia | GET /files/customer-attachments/{attachmentId}/content | A HTTP exact bytes and foreign tenant denial; ordinary CRM attachment scope mapping pending |
| EnterpriseMedia | GET /files/media/{fileId}/references | N HTTP historical gallery source count; owner/tenant and other reference types pending |
| EnterpriseMedia | POST /files/media/{fileId}/delete | N HTTP referenced denial, terminal replay, SQL pointer removal; W3 race and independent JVM proof; route-specific security and stale denial pending |
| CatalogGallery | GET /catalog/items/{itemId}/gallery | N HTTP empty and permission denial; owner/tenant proof pending |
| CatalogGallery | POST /catalog/items/{itemId}/gallery/images | w3q12NativeAddAndReplaceRejectStaleConcurrentWriter service only; HTTP add/replace proof pending |
| CatalogGallery | PUT /catalog/items/{itemId}/gallery/order | N HTTP reorder/replay/stale; service concurrency and ABA proof; full HTTP scope pending |
| CatalogGallery | POST /catalog/items/{itemId}/gallery/images/{imageId}/remove | N HTTP removal and retained source; replay/tenant proof pending |
## OIDC binary routes (prefix /api/v1/binary/tenants/{tenantId})
All five conditional on OIDC + binary qualification flags; separate from Native static OpenAPI. Existing route-specific OIDC execution and scope disposition not yet reconciled: POST /files/upload-intents; PUT /files/upload-intents/{fileId}/content; GET /files/customer-attachments/{attachmentId}/content; POST /catalog/items/{itemId}/public-images; DELETE /catalog/public-images/{publicRef}. No new routes or scope.
## R08.2 candidate
Extend existing mandatory N method, not a new test suite: exact POST replay, changed MIME denial and one metadata row, actual GET staged read, same tenant colleague with FILES_READ denied another uploader's staged file, completed file not returned as STAGED, independent state and zero storage pointer checks. Existing assertions preserved. Qualification gap only; no runtime fix or confirmed product defect. Candidate tests not executed by author; exact-SHA CI required. No AUDITED rows added. Preserve all prior Storefront acceptance; production HOLD.
Next: actual HTTP add/replace and native scanner failure/recovery, route-level security/no-effect matrices, OIDC disposition and evidence admission. No final module closure.
