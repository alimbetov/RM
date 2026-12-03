# RM-BACKEND-CLOSURE-R1 — Native route baseline

Source SHA 0092eca50cc677134c48c193abf1c6ffe9474633. Static route inventory; not proof of business success or production admission. The runtime exporter generates handler/DTO linkage at the candidate SHA. Reviewed means document exists, not qualified. Public/OIDC routes require separate reconciliation.

| Domain | Native routes | Reviewed document | Structural draft |
|---|---:|---:|---:|
| buyer | 20 | 5 | 15 |
| catalog | 16 | 16 | 0 |
| crm | 50 | 0 | 50 |
| files | 14 | 14 | 0 |
| fx | 10 | 0 | 10 |
| iam | 79 | 0 | 79 |
| inventory | 23 | 0 | 23 |
| kato | 4 | 0 | 4 |
| organization | 12 | 12 | 0 |
| sales | 44 | 2 | 42 |
| storefront | 18 | 0 | 18 |
| tasks | 21 | 0 | 21 |

| Domain | Method | Route | Admission | OpenAPI evidence | Business/service/permission/test evidence |
|---|---|---|---|---|---|
| iam | DELETE | `/api/v1/iam/me/email-change-requests` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | DELETE | `/api/v1/iam/me/invitation-code` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | DELETE | `/api/v1/iam/me/sessions` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | DELETE | `/api/v1/iam/me/sessions/{sessionId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | DELETE | `/api/v1/tenants/{tenantId}/employees/{userId}/manager` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| files | DELETE | `/api/v1/tenants/{tenantId}/files/customer-attachments/{attachmentId}` | SESSION | foundation: detachCustomerFile | OPEN — reconcile against owner service and exact-SHA journey |
| iam | DELETE | `/api/v1/tenants/{tenantId}/iam/ownership-transfers/{requestId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | DELETE | `/api/v1/tenants/{tenantId}/iam/roles/{roleId}/members/{userId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | DELETE | `/api/v1/tenants/{tenantId}/iam/roles/{roleId}/own-working-role` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | DELETE | `/api/v1/tenants/{tenantId}/iam/roles/{roleId}/permissions/{permission}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | DELETE | `/api/v1/tenants/{tenantId}/iam/warehouses/{warehouseId}/staff/{userId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | GET | `/api/v1/buyer/crm-links` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | GET | `/api/v1/buyer/orders` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | GET | `/api/v1/buyer/orders/by-qr/{publicRef}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | GET | `/api/v1/buyer/returns` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | GET | `/api/v1/buyer/tenants/{tenantId}/orders/{orderId}/qr` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | GET | `/api/v1/buyer/tenants/{tenantId}/price-proposals/{proposalId}` | SESSION | commerce: buyerProposalDetail | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | GET | `/api/v1/buyer/tenants/{tenantId}/returns/{returnId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/iam/auth/csrf` | CSRF_ONLY | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/iam/me/email-verification` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/iam/me/global-roles` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/iam/me/invitations` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/iam/me/invitations/versioned` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/iam/me/profile` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/iam/me/sessions` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/iam/me/tenants` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| fx | GET | `/api/v1/reference/fx/nbrk/{currency}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| fx | GET | `/api/v1/reference/fx/nbrk/{currency}/revisions` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| kato | GET | `/api/v1/reference/kato/regions` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| kato | GET | `/api/v1/reference/kato/territories` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| kato | GET | `/api/v1/reference/kato/territories/{code}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| kato | GET | `/api/v1/reference/kato/territories/{code}/ancestors` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| catalog | GET | `/api/v1/tenants/{tenantId}/catalog/items` | SESSION | foundation: searchCatalogItems | OPEN — reconcile against owner service and exact-SHA journey |
| catalog | GET | `/api/v1/tenants/{tenantId}/catalog/items/{itemId}` | SESSION | foundation: getCatalogItem | OPEN — reconcile against owner service and exact-SHA journey |
| catalog | GET | `/api/v1/tenants/{tenantId}/catalog/items/{itemId}/gallery` | SESSION | foundation: getCatalogGallery | OPEN — reconcile against owner service and exact-SHA journey |
| catalog | GET | `/api/v1/tenants/{tenantId}/catalog/items/{itemId}/history` | SESSION | foundation: getCatalogHistory | OPEN — reconcile against owner service and exact-SHA journey |
| catalog | GET | `/api/v1/tenants/{tenantId}/catalog/items/{itemId}/prices` | SESSION | foundation: getCatalogPrices | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/categories` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/categories/{id}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/contacts` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/contacts/{id}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/contacts/{id}/email-consents` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/contacts/{id}/history` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/contacts/{id}/status` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/contracts` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/contracts/{id}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/contracts/{id}/history` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/customers` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/customers/{customerId}/buyer-link` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/customers/{customerId}/buyer-link/history` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/customers/{customerId}/buyer-orders` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/customers/{id}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/customers/{id}/history` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/customers/{id}/status` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/interactions` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/interactions/{id}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/interactions/{id}/history` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | GET | `/api/v1/tenants/{tenantId}/crm/interactions/{interactionId}/tasks/pending-reconciliation` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/employees/{userId}/manager` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| files | GET | `/api/v1/tenants/{tenantId}/files/avatars/{ownerType}/{ownerId}` | SESSION | foundation: getAvatar | OPEN — reconcile against owner service and exact-SHA journey |
| files | GET | `/api/v1/tenants/{tenantId}/files/customer-attachments/{attachmentId}/content` | SESSION | foundation: readNativeCustomerAttachment | OPEN — reconcile against owner service and exact-SHA journey |
| files | GET | `/api/v1/tenants/{tenantId}/files/customers/{customerId}/attachments` | SESSION | foundation: listCustomerFiles | OPEN — reconcile against owner service and exact-SHA journey |
| files | GET | `/api/v1/tenants/{tenantId}/files/media` | SESSION | foundation: searchEnterpriseMedia | OPEN — reconcile against owner service and exact-SHA journey |
| files | GET | `/api/v1/tenants/{tenantId}/files/media/{fileId}/content` | SESSION | foundation: readEnterpriseMedia | OPEN — reconcile against owner service and exact-SHA journey |
| files | GET | `/api/v1/tenants/{tenantId}/files/media/{fileId}/references` | SESSION | foundation: inspectMediaReferences | OPEN — reconcile against owner service and exact-SHA journey |
| files | GET | `/api/v1/tenants/{tenantId}/files/upload-intents/{fileId}` | SESSION | foundation: getStagedFile | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/audit-events` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/management-audit` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/me/access` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/me/roles` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/members` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/members/search` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/members/{userId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/members/{userId}/effective-access` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/members/{userId}/offboarding` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/members/{userId}/personnel` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/members/{userId}/warehouse-scopes` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/ownership-transfers/current` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/ownership-transfers/{requestId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/responsibility/tasks` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/roles` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/roles/assignments` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/roles/assignments/page` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/roles/page` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/roles/{roleId}/permissions` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | GET | `/api/v1/tenants/{tenantId}/iam/warehouses/{warehouseId}/staff` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | GET | `/api/v1/tenants/{tenantId}/inventory/movements` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | GET | `/api/v1/tenants/{tenantId}/inventory/positions` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | GET | `/api/v1/tenants/{tenantId}/inventory/positions/{locationId}/{itemId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | GET | `/api/v1/tenants/{tenantId}/inventory/reconciliation/positions` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | GET | `/api/v1/tenants/{tenantId}/inventory/reconciliation/positions/{locationId}/{itemId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | GET | `/api/v1/tenants/{tenantId}/inventory/reconciliation/runs/{runId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | GET | `/api/v1/tenants/{tenantId}/inventory/reconciliation/runs/{runId}/findings` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | GET | `/api/v1/tenants/{tenantId}/inventory/reservations/{reservationId}/events` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | GET | `/api/v1/tenants/{tenantId}/inventory/settings` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | GET | `/api/v1/tenants/{tenantId}/inventory/stocktakes/{stocktakeId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| organization | GET | `/api/v1/tenants/{tenantId}/organization/currency-policy` | SESSION | foundation: getCurrencyPolicy | OPEN — reconcile against owner service and exact-SHA journey |
| organization | GET | `/api/v1/tenants/{tenantId}/organization/currency-policy/allowed` | SESSION | foundation: getAllowedCurrencies | OPEN — reconcile against owner service and exact-SHA journey |
| organization | GET | `/api/v1/tenants/{tenantId}/organization/locations` | SESSION | foundation: searchOrganizationLocations | OPEN — reconcile against owner service and exact-SHA journey |
| organization | GET | `/api/v1/tenants/{tenantId}/organization/locations/{locationId}` | SESSION | foundation: getOrganizationLocation | OPEN — reconcile against owner service and exact-SHA journey |
| sales | GET | `/api/v1/tenants/{tenantId}/sales/orders` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | GET | `/api/v1/tenants/{tenantId}/sales/orders/by-qr/{publicRef}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | GET | `/api/v1/tenants/{tenantId}/sales/orders/{orderId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | GET | `/api/v1/tenants/{tenantId}/sales/orders/{orderId}/events` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | GET | `/api/v1/tenants/{tenantId}/sales/orders/{orderId}/qr` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | GET | `/api/v1/tenants/{tenantId}/sales/packaging-catalog/{code}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | GET | `/api/v1/tenants/{tenantId}/sales/price-proposals/{proposalId}` | SESSION | commerce: sellerProposalDetail | OPEN — reconcile against owner service and exact-SHA journey |
| sales | GET | `/api/v1/tenants/{tenantId}/sales/returns` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | GET | `/api/v1/tenants/{tenantId}/sales/returns/{returnId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | GET | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | GET | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions/current` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | GET | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/picking/queue` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | GET | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/picking/responsibility` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | GET | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | GET | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | GET | `/api/v1/tenants/{tenantId}/storefront/offers/{offerId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | GET | `/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/commercial-context` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | GET | `/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/price-history` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | GET | `/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | GET | `/api/v1/tenants/{tenantId}/storefront/{storefrontId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | GET | `/api/v1/tenants/{tenantId}/tasks` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | GET | `/api/v1/tenants/{tenantId}/tasks/calendar` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | GET | `/api/v1/tenants/{tenantId}/tasks/manager` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | GET | `/api/v1/tenants/{tenantId}/tasks/manager/calendar` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | GET | `/api/v1/tenants/{tenantId}/tasks/manager/queue` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | GET | `/api/v1/tenants/{tenantId}/tasks/manager/{taskId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | GET | `/api/v1/tenants/{tenantId}/tasks/manager/{taskId}/history` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | GET | `/api/v1/tenants/{tenantId}/tasks/overdue` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | GET | `/api/v1/tenants/{tenantId}/tasks/{taskId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | GET | `/api/v1/tenants/{tenantId}/tasks/{taskId}/crm-link` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | GET | `/api/v1/tenants/{tenantId}/tasks/{taskId}/history` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | GET | `/api/v1/tenants/{tenantId}/tasks/{taskId}/timing` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | POST | `/api/v1/buyer/checkout/qr` | SESSION | commerce: checkoutQr | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | POST | `/api/v1/buyer/orders/by-qr/{publicRef}/pickup-proof` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | POST | `/api/v1/buyer/orders/by-qr/{publicRef}/request-change` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | POST | `/api/v1/buyer/orders/by-qr/{publicRef}/returns` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | POST | `/api/v1/buyer/orders/{publicRef}/packaging/{serviceLineId}/decision` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | POST | `/api/v1/buyer/price-proposals` | SESSION | commerce: submitProposal | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | POST | `/api/v1/buyer/tenants/{tenantId}/crm-links/{linkId}/confirm` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | POST | `/api/v1/buyer/tenants/{tenantId}/crm-links/{linkId}/dispute` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | POST | `/api/v1/buyer/tenants/{tenantId}/crm-links/{linkId}/revoke` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | POST | `/api/v1/buyer/tenants/{tenantId}/orders/{orderId}/qr/rotate` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | POST | `/api/v1/buyer/tenants/{tenantId}/price-proposals/{proposalId}/respond` | SESSION | commerce: buyerRespond | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | POST | `/api/v1/buyer/tenants/{tenantId}/quotes/{quoteId}/checkout` | SESSION | commerce: checkoutAcceptedQuote | OPEN — reconcile against owner service and exact-SHA journey |
| buyer | POST | `/api/v1/buyer/tenants/{tenantId}/returns/{returnId}/reception-proof` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/iam/auth/login` | CSRF_ONLY | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/iam/auth/logout` | CSRF_ONLY | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/iam/auth/password-reset-confirmations` | CSRF_ONLY | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/iam/auth/password-reset-requests` | CSRF_ONLY | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/iam/auth/registrations` | CSRF_ONLY | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/iam/auth/registrations/verify` | CSRF_ONLY | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/iam/me/email-change-confirmations` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/iam/me/email-change-requests` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/iam/me/invitation-code` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/iam/me/password/change` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/iam/me/tenants` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/iam/me/tenants/{tenantId}/select` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| catalog | POST | `/api/v1/tenants/{tenantId}/catalog/groups` | SESSION | foundation: appendCatalogGroup | OPEN — reconcile against owner service and exact-SHA journey |
| catalog | POST | `/api/v1/tenants/{tenantId}/catalog/items` | SESSION | foundation: createCatalogItem | OPEN — reconcile against owner service and exact-SHA journey |
| catalog | POST | `/api/v1/tenants/{tenantId}/catalog/items/{itemId}/archive` | SESSION | foundation: archiveCatalogItem | OPEN — reconcile against owner service and exact-SHA journey |
| catalog | POST | `/api/v1/tenants/{tenantId}/catalog/items/{itemId}/gallery/images` | SESSION | foundation: addOrReplaceCatalogGalleryImage | OPEN — reconcile against owner service and exact-SHA journey |
| catalog | POST | `/api/v1/tenants/{tenantId}/catalog/items/{itemId}/gallery/images/{imageId}/remove` | SESSION | foundation: removeCatalogGalleryImage | OPEN — reconcile against owner service and exact-SHA journey |
| catalog | POST | `/api/v1/tenants/{tenantId}/catalog/items/{itemId}/prices` | SESSION | foundation: addCatalogPrice | OPEN — reconcile against owner service and exact-SHA journey |
| catalog | POST | `/api/v1/tenants/{tenantId}/catalog/items/{itemId}/publish` | SESSION | foundation: publishCatalogItem | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/buyer-links/{linkId}/adjudicate` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/buyer-links/{linkId}/release` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/categories` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/categories/{id}/archive` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/contacts` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/contacts/{id}/archive` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/contacts/{id}/email-consents` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/contacts/{id}/restore` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/contracts` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/contracts/{id}/renew` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/customers/companies` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/customers/persons` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/customers/{customerId}/buyer-link` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/customers/{id}/archive` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/customers/{id}/restore` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/interactions` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/interactions/{id}/cancel` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/interactions/{id}/complete` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/interactions/{interactionId}/tasks` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | POST | `/api/v1/tenants/{tenantId}/crm/interactions/{interactionId}/tasks/{taskId}/reconcile-cancelled` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| files | POST | `/api/v1/tenants/{tenantId}/files/customer-attachments` | SESSION | foundation: attachCustomerFile | OPEN — reconcile against owner service and exact-SHA journey |
| files | POST | `/api/v1/tenants/{tenantId}/files/media/upload-intents` | SESSION | foundation: beginCatalogMedia | OPEN — reconcile against owner service and exact-SHA journey |
| files | POST | `/api/v1/tenants/{tenantId}/files/media/{fileId}/delete` | SESSION | foundation: deleteUnreferencedMedia | OPEN — reconcile against owner service and exact-SHA journey |
| files | POST | `/api/v1/tenants/{tenantId}/files/upload-intents` | SESSION | foundation: beginFileUploadIntent | OPEN — reconcile against owner service and exact-SHA journey |
| fx | POST | `/api/v1/tenants/{tenantId}/fx/auto/approvals` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| fx | POST | `/api/v1/tenants/{tenantId}/fx/auto/policy-revisions` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| fx | POST | `/api/v1/tenants/{tenantId}/fx/auto/revocations` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| fx | POST | `/api/v1/tenants/{tenantId}/fx/auto/simulations` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| fx | POST | `/api/v1/tenants/{tenantId}/fx/calculations` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| fx | POST | `/api/v1/tenants/{tenantId}/fx/calculations/{calculationId}/decision` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/invitations` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/invitations/accept` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/invitations/redeem-code` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/invitations/versioned` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/invitations/{invitationId}/accept` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/invitations/{invitationId}/cancel` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/members/search` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/members/{userId}/offboard` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/members/{userId}/rehire` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/members/{userId}/restore` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/members/{userId}/suspend` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/ownership-transfers` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/ownership-transfers/{requestId}/accept` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/readiness/prepare` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/responsibility/tasks/{taskId}/requeue` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/responsibility/tasks/{taskId}/stop` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/restore` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/roles` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | POST | `/api/v1/tenants/{tenantId}/iam/suspend` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | POST | `/api/v1/tenants/{tenantId}/inventory/corrections` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | POST | `/api/v1/tenants/{tenantId}/inventory/receipts` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | POST | `/api/v1/tenants/{tenantId}/inventory/reconciliation/runs` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | POST | `/api/v1/tenants/{tenantId}/inventory/reconciliation/runs/{runId}/advance` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | POST | `/api/v1/tenants/{tenantId}/inventory/reconciliation/runs/{runId}/fail` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | POST | `/api/v1/tenants/{tenantId}/inventory/settings/initialize` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | POST | `/api/v1/tenants/{tenantId}/inventory/stocktakes` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | POST | `/api/v1/tenants/{tenantId}/inventory/stocktakes/{stocktakeId}/cancel` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | POST | `/api/v1/tenants/{tenantId}/inventory/stocktakes/{stocktakeId}/post` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | POST | `/api/v1/tenants/{tenantId}/inventory/transfers` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | POST | `/api/v1/tenants/{tenantId}/inventory/write-offs` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| organization | POST | `/api/v1/tenants/{tenantId}/organization/currency-policy/initialize` | SESSION | foundation: initializeCurrencyPolicy | OPEN — reconcile against owner service and exact-SHA journey |
| organization | POST | `/api/v1/tenants/{tenantId}/organization/locations` | SESSION | foundation: createOrganizationLocation | OPEN — reconcile against owner service and exact-SHA journey |
| organization | POST | `/api/v1/tenants/{tenantId}/organization/locations/{locationId}/close` | SESSION | foundation: closeOrganizationLocation | OPEN — reconcile against owner service and exact-SHA journey |
| organization | POST | `/api/v1/tenants/{tenantId}/organization/locations/{locationId}/deactivate` | SESSION | foundation: deactivateOrganizationLocation | OPEN — reconcile against owner service and exact-SHA journey |
| organization | POST | `/api/v1/tenants/{tenantId}/organization/locations/{locationId}/reactivate` | SESSION | foundation: reactivateOrganizationLocation | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/orders/{orderId}/cancel` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/orders/{orderId}/confirm` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/orders/{orderId}/fulfill` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/orders/{orderId}/packaging` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/packaging-catalog/{code}/deactivate` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/price-proposals/{proposalId}/respond` | SESSION | commerce: sellerRespond | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/returns/{returnId}/approve` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/returns/{returnId}/reject` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/returns/{returnId}/review` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/handover/complete` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/handover/preview` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions/{incidentId}/decline-buyer-change` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions/{incidentId}/repack/{lineId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions/{incidentId}/resolve-physical` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions/{incidentId}/restart` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/lines/{lineId}/confirm` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/ready` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/start` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery/buyer-change` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery/complete` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery/lines/{lineId}/reverse` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery/no-show` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/inspect` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/post` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/quarantine/resolve` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | POST | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/receive` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | POST | `/api/v1/tenants/{tenantId}/storefront` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | POST | `/api/v1/tenants/{tenantId}/storefront/offers` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | POST | `/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/approve-kzt` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | POST | `/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/hide` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | POST | `/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/pause` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | POST | `/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/publish` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | POST | `/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | POST | `/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr/reissue` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | POST | `/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/qr/revoke` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | POST | `/api/v1/tenants/{tenantId}/storefront/{storefrontId}/pause` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | POST | `/api/v1/tenants/{tenantId}/storefront/{storefrontId}/publish` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | POST | `/api/v1/tenants/{tenantId}/tasks` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | POST | `/api/v1/tenants/{tenantId}/tasks/{taskId}/archive` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | POST | `/api/v1/tenants/{tenantId}/tasks/{taskId}/block` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | POST | `/api/v1/tenants/{tenantId}/tasks/{taskId}/cancel` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | POST | `/api/v1/tenants/{tenantId}/tasks/{taskId}/complete` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | POST | `/api/v1/tenants/{tenantId}/tasks/{taskId}/resume` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | POST | `/api/v1/tenants/{tenantId}/tasks/{taskId}/start` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | PUT | `/api/v1/iam/me/profile` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| catalog | PUT | `/api/v1/tenants/{tenantId}/catalog/groups/items/{itemId}/assignment` | SESSION | foundation: assignCatalogGroup | OPEN — reconcile against owner service and exact-SHA journey |
| catalog | PUT | `/api/v1/tenants/{tenantId}/catalog/items/{itemId}/gallery/order` | SESSION | foundation: reorderCatalogGallery | OPEN — reconcile against owner service and exact-SHA journey |
| catalog | PUT | `/api/v1/tenants/{tenantId}/catalog/items/{itemId}/model` | SESSION | foundation: updateCatalogModel | OPEN — reconcile against owner service and exact-SHA journey |
| catalog | PUT | `/api/v1/tenants/{tenantId}/catalog/items/{itemId}/translation` | SESSION | foundation: translateCatalogItem | OPEN — reconcile against owner service and exact-SHA journey |
| crm | PUT | `/api/v1/tenants/{tenantId}/crm/categories/{id}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | PUT | `/api/v1/tenants/{tenantId}/crm/contacts/{id}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | PUT | `/api/v1/tenants/{tenantId}/crm/contracts/{id}/dates` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | PUT | `/api/v1/tenants/{tenantId}/crm/contracts/{id}/status` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | PUT | `/api/v1/tenants/{tenantId}/crm/customers/{id}/company` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | PUT | `/api/v1/tenants/{tenantId}/crm/customers/{id}/person` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | PUT | `/api/v1/tenants/{tenantId}/crm/customers/{id}/primary-category` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | PUT | `/api/v1/tenants/{tenantId}/crm/interactions/{id}/next-action` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| crm | PUT | `/api/v1/tenants/{tenantId}/crm/interactions/{id}/responsible` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | PUT | `/api/v1/tenants/{tenantId}/employees/{userId}/manager` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| files | PUT | `/api/v1/tenants/{tenantId}/files/avatars/{ownerType}/{ownerId}` | SESSION | foundation: changeAvatar | OPEN — reconcile against owner service and exact-SHA journey |
| files | PUT | `/api/v1/tenants/{tenantId}/files/upload-intents/{fileId}/content` | SESSION | foundation: completeNativeUpload | OPEN — reconcile against owner service and exact-SHA journey |
| fx | PUT | `/api/v1/tenants/{tenantId}/fx/offers/{offerId}/guardrails` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| fx | PUT | `/api/v1/tenants/{tenantId}/fx/offers/{offerId}/policy` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | PUT | `/api/v1/tenants/{tenantId}/iam/members/{userId}/personnel` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | PUT | `/api/v1/tenants/{tenantId}/iam/responsibility/tasks/{taskId}/assignee` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | PUT | `/api/v1/tenants/{tenantId}/iam/roles/{roleId}/active` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | PUT | `/api/v1/tenants/{tenantId}/iam/roles/{roleId}/members/{userId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | PUT | `/api/v1/tenants/{tenantId}/iam/roles/{roleId}/own-working-role` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | PUT | `/api/v1/tenants/{tenantId}/iam/roles/{roleId}/permissions/{permission}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| iam | PUT | `/api/v1/tenants/{tenantId}/iam/warehouses/{warehouseId}/staff/{userId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | PUT | `/api/v1/tenants/{tenantId}/inventory/settings/cost-policy` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| inventory | PUT | `/api/v1/tenants/{tenantId}/inventory/stocktakes/{stocktakeId}/lines/{itemId}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| organization | PUT | `/api/v1/tenants/{tenantId}/organization/currency-policy/allowed/{currency}/{purpose}` | SESSION | foundation: setAllowedCurrency | OPEN — reconcile against owner service and exact-SHA journey |
| organization | PUT | `/api/v1/tenants/{tenantId}/organization/currency-policy/pricing-anchors/{currency}` | SESSION | foundation: setPricingAnchor | OPEN — reconcile against owner service and exact-SHA journey |
| organization | PUT | `/api/v1/tenants/{tenantId}/organization/locations/{locationId}` | SESSION | foundation: updateOrganizationLocation | OPEN — reconcile against owner service and exact-SHA journey |
| sales | PUT | `/api/v1/tenants/{tenantId}/sales/packaging-catalog/{code}` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| sales | PUT | `/api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/assignee` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | PUT | `/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/commercial-context` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| storefront | PUT | `/api/v1/tenants/{tenantId}/storefront/offers/{offerId}/price` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | PUT | `/api/v1/tenants/{tenantId}/tasks/{taskId}/assignee` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
| tasks | PUT | `/api/v1/tenants/{tenantId}/tasks/{taskId}/due-at` | SESSION | STRUCTURAL_DRAFT | OPEN — reconcile against owner service and exact-SHA journey |
