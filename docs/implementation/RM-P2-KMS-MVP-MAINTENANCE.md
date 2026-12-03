# KMS MVP maintenance integration

Existing lifecycle and scheduler now compose preparation, promotion, bounded relational migration and drained archive. Progress is persisted in key generation/field envelopes, no new tables or scheduler. Existing rotation/migration flags select full cycle but deployment guard remains closed until qualification; prepare-only remains default behavior. PostgreSQL end-to-end restart test added. Runtime NOT_EXECUTED. Root KEK rewrap and IAM global key lifecycle remain open; not declared MVP CLOSED.
