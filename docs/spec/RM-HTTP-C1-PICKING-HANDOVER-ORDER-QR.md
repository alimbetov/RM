# RM-HTTP-C.1 — Picking, handover and order QR

IMPLEMENTED / NOT QUALIFIED. Native qualification remains off by default. Existing actor, tenant, ownership, warehouse, CAS and replay checks retained. Picker assignment pre-locks recipient account through withActorAndAccounts. Proofs passed in POST JSON, never URL; proof responses no-store. Buyer order projection includes tenant, order version and line IDs. Pickup preview includes order version. Picking progress reports current-generation forward/reverse confirmations and open incident.

- GET /api/v1/buyer/tenants/{tenantId}/orders/{orderId}/qr
- GET /api/v1/buyer/orders/by-qr/{publicRef}
- GET /api/v1/tenants/{tenantId}/sales/orders/{orderId}/qr
- GET /api/v1/tenants/{tenantId}/sales/orders/by-qr/{publicRef}
- GET /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking
- GET /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions/current
- POST /api/v1/buyer/tenants/{tenantId}/orders/{orderId}/qr/rotate
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/start
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/lines/{lineId}/confirm
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/ready
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions/{incidentId}/resolve-physical
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions/{incidentId}/repack/{lineId}
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions/{incidentId}/restart
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/exceptions/{incidentId}/decline-buyer-change
- POST /api/v1/buyer/orders/by-qr/{publicRef}/pickup-proof
- POST /api/v1/buyer/orders/by-qr/{publicRef}/request-change
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/handover/preview
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/handover/complete
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery/no-show
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery/buyer-change
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery/lines/{lineId}/reverse
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/pickup-recovery/complete
- PUT /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/orders/{orderId}/picking/assignee

Remaining: return queries and commands (C.2), buyer order discovery from checkout receipt/history, warehouse work queue, recovery progress after reservations released, error mapping, bearer parity and integrated tests. No claim of complete business closure or production readiness.
