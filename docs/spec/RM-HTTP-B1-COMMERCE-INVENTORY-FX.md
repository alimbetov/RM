# RM-HTTP-B.1 — Commerce, inventory and FX native adapters

IMPLEMENTED / NOT QUALIFIED. Existing qualification flag remains off by default. Existing OIDC routes unchanged.

- GET /api/v1/tenants/{tenantId}/sales/orders
- GET /api/v1/tenants/{tenantId}/sales/orders/{orderId}
- GET /api/v1/tenants/{tenantId}/sales/orders/{orderId}/events
- GET /api/v1/tenants/{tenantId}/sales/price-proposals/{proposalId}
- GET /api/v1/tenants/{tenantId}/inventory/positions
- GET /api/v1/tenants/{tenantId}/inventory/positions/{locationId}/{itemId}
- GET /api/v1/tenants/{tenantId}/inventory/movements
- GET /api/v1/tenants/{tenantId}/inventory/reservations/{reservationId}/events
- GET /api/v1/tenants/{tenantId}/inventory/stocktakes/{stocktakeId}
- GET /api/v1/tenants/{tenantId}/inventory/settings
- GET /api/v1/buyer/orders
- GET /api/v1/buyer/tenants/{tenantId}/price-proposals/{proposalId}
- POST /api/v1/tenants/{tenantId}/sales/orders/{orderId}/confirm
- POST /api/v1/tenants/{tenantId}/sales/orders/{orderId}/cancel
- POST /api/v1/tenants/{tenantId}/sales/orders/{orderId}/fulfill
- POST /api/v1/tenants/{tenantId}/sales/price-proposals/{proposalId}/respond
- POST /api/v1/tenants/{tenantId}/inventory/receipts
- POST /api/v1/tenants/{tenantId}/inventory/corrections
- POST /api/v1/tenants/{tenantId}/inventory/write-offs
- POST /api/v1/tenants/{tenantId}/inventory/transfers
- POST /api/v1/tenants/{tenantId}/inventory/stocktakes
- POST /api/v1/tenants/{tenantId}/inventory/stocktakes/{stocktakeId}/post
- POST /api/v1/tenants/{tenantId}/inventory/stocktakes/{stocktakeId}/cancel
- POST /api/v1/tenants/{tenantId}/inventory/settings/initialize
- POST /api/v1/tenants/{tenantId}/fx/calculations
- POST /api/v1/tenants/{tenantId}/fx/calculations/{calculationId}/decision
- POST /api/v1/buyer/checkout/qr
- POST /api/v1/buyer/tenants/{tenantId}/quotes/{quoteId}/checkout
- POST /api/v1/buyer/price-proposals
- POST /api/v1/buyer/tenants/{tenantId}/price-proposals/{proposalId}/respond
- PUT /api/v1/tenants/{tenantId}/inventory/stocktakes/{stocktakeId}/lines/{itemId}
- PUT /api/v1/tenants/{tenantId}/inventory/settings/cost-policy
- PUT /api/v1/tenants/{tenantId}/fx/offers/{offerId}/policy
- PUT /api/v1/tenants/{tenantId}/fx/offers/{offerId}/guardrails

No direct stock/reservation mutation outside authorized commands. No anonymous checkout or legacy email checkout. No provider ingestion, MOCK import, automatic FX execution or tenant-wide reconciliation exposure. Reconciliation REPEATABLE_READ needs separate transaction admission; native wrapper cannot silently downgrade it. Existing service records used as output DTOs. No tests executed. Remaining: official rate query, FX AUTO owner control contracts, packaging, QR picking/handover/returns, complete service inventory and qualification.
