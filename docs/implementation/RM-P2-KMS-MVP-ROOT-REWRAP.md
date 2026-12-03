# KMS MVP — offline Root KEK rewrap

Operational command: kz.rm.security.kms.RootKeyRewrap. Run from a maintenance machine with compiled application classes and runtime dependencies on the classpath. No HTTP API or Spring application startup. Requires PostgreSQL.

1. Stop ALL RM processes, workers and scheduled jobs; prevent restarts and other writers. Verify a restorable database backup and retain the old root secret in the secret manager.
2. Inject RM_KMS_ROOT_KEY_BASE64 (current), RM_KMS_NEW_ROOT_KEY_BASE64 (new distinct random 32-byte key encoded base64), RM_KMS_MAINTENANCE_JDBC_URL, RM_KMS_MAINTENANCE_DB_USER, RM_KMS_MAINTENANCE_DB_PASSWORD and RM_KMS_OFFLINE_CONFIRMED=true via secrets/environment. Never pass keys on command line.
3. Run java -cp <application-classes-and-runtime-dependencies> kz.rm.security.kms.RootKeyRewrap. Existing live slots, independent personnel search keys and archived DEKs are rewrapped in one transaction with exclusive table locks and per-envelope verification. Legacy security.tenant_key rows block operation. No business ciphertext or HMAC is changed.
4. Only after confirmed ROOT_REWRAP_COMMITTED, replace RM_KMS_ROOT_KEY_BASE64 in every instance with new secret, remove maintenance env, restart, verify CRM and personnel read/write. Keep old root for pre-cutover backups. If commit outcome uncertain, remain offline and verify with both roots before restarting. Do not retry blindly.
5. In case of rollback retain original root; in case of post-commit failure restore paired database backup and old root or resolve offline.

MVP choice: offline single-transaction replacement preserves root-v1 ID and existing schema, not online or multi-version KEK migration. External stop is operator prerequisite, not enforced by DB locks after commit. Regression for envelope parity/context added, PostgreSQL command/rollback and backup restoration not executed. No actual keys changed.
