# RM-HTTP-C.2 — Returns and commerce continuity

IMPLEMENTED / NOT QUALIFIED. Native qualification remains off by default. Buyer return reads are ownership-filtered, seller review reads require SALES_RETURN_REVIEW, warehouse reads require SALES_ORDER_READ + INVENTORY_STOCK_READ and assigned warehouse. No proof digests or evidence references returned by query service. Existing return state commands reused. Checkout receipt/history include tenantId; picking queue scoped to one warehouse.

- GET /api/v1/buyer/returns
- GET /api/v1/buyer/tenants/{tenantId}/returns/{returnId}
- GET /api/v1/tenants/{tenantId}/sales/returns
- GET /api/v1/tenants/{tenantId}/sales/returns/{returnId}
- GET /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns
- GET /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}
- GET /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/picking/queue
- POST /api/v1/buyer/orders/by-qr/{publicRef}/returns
- POST /api/v1/buyer/tenants/{tenantId}/returns/{returnId}/reception-proof
- POST /api/v1/tenants/{tenantId}/sales/returns/{returnId}/review
- POST /api/v1/tenants/{tenantId}/sales/returns/{returnId}/approve
- POST /api/v1/tenants/{tenantId}/sales/returns/{returnId}/reject
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/receive
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/inspect
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/post
- POST /api/v1/tenants/{tenantId}/sales/warehouses/{warehouseId}/returns/{returnId}/quarantine/resolve

Remaining: buyer cancellation command and policy discovery not present in reviewed services, historical picking progress after reserve release, pagination totals and consistent read snapshots, bearer parity, full compile and qualification. No new payment/refund semantics or production activation.
