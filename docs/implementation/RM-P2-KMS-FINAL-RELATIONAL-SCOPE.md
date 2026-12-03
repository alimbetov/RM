# KMS FINAL — relational-only reference scope

File recovery no longer depends on ReportEncryptedStorage. Historical AVAILABLE V1 is explicitly LEGACY_UNSUPPORTED, without reading or deleting bytes. Existing V1 orphan keys are left untouched; no destructive storage action. Remove file reference counts from KMS diagnostic. Add isolated recovery regression. Existing V0 recovery retained. This is not deletion of old crypto classes or completed archival admission. Runtime NOT_EXECUTED. Production HOLD.
