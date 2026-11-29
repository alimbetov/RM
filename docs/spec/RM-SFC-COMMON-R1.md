# RM-SFC-COMMON-R1 — Shared Kernel / Phase 0

**Reviewed SHA:** `14105339fe27d9b9ae91ffb01f795f63db2a967b`. **Status:** SOURCE CONTRACT BASELINE / NOT PROVEN / Service Freeze HOLD. Это общий контракт повторного использования, не новый Java-модуль и не разрешение на архитектурный рефакторинг. [Platform Standard R2](../architecture/RM-PLATFORM-STANDARD-R2.md) и [MVP Freeze + CR](../strategy/RM-MVP-CLOSURE-FREEZE-R1.md) сохраняют нормативный приоритет.

## C1–C9: существующий контракт и решение

| ID | Требование | Реализация, подтверждённая по исходникам / решение |
|---|---|---|
| C1 | TenantContext | Отдельный класс с таким именем в Java tree не найден. Явный UUID tenantId + VerifiedActor + TenantAuthorization.requireForCommand (MANDATORY), транзакционный Decision, tenant-scoped SQL; MyAccessService.myTenants — доступные workspace. Не добавлять ThreadLocal-контекст, не доверять tenant из body без проверки. Для async — VerifiedServiceActor и requireIntradayRead для разрешённого scheduler scope. |
| C2 | CurrentUser / CurrentRole | VerifiedActor.userId, OidcActorResolver.resolve, VerifiedServiceActor/OidcServiceActorResolver; OrganizationMembershipEntity.Role и GlobalRoleAssignmentEntity — разные контуры. Роль не заменяет permission, OWNER имеет неделегируемый TENANT_RBAC_MANAGE. |
| C3 | RoleAssignmentService | VerifiedTenantRoleCommands → TenantRoleService.createRole/grant/revoke/assign/unassign/setRoleActive/enable; PlatformAdminGovernanceService отдельно. DomainPermission — существующий enum. Таблицы iam_tenant_role, iam_tenant_role_permission, iam_tenant_user_role, iam_tenant_rbac_config, iam_global_role_assignment. Не создавать альтернативный сервис назначения. Legacy fallback при unenforced — отдельно проверить admission, не скрывать и не удалять без migration contract. |
| C4 | ErrorCode | Класса ErrorCode в tree по имени не найдено. В проверенном IAM используются SecurityException, IllegalArgumentException, IllegalStateException, включая стабильные WAREHOUSE_SCOPE_REQUIRED/INT_SERVICE_* строки. Единый каталог публичных кодов и transport mapping — RFC, не считать текущие строки новым enum и не менять без impact analysis. |
| C5 | DomainException | Одноимённой иерархии в tree не найдено. Существующие exception contracts сохранить. Новая иерархия только при подтверждённом разрыве и согласованном RFC с обратной совместимостью. |
| C6 | Advice | Именованного общего Advice в tree не найдено; наличие всех аннотаций в произвольно названных классах не проверено. RmOidcHttpSecurity включает stateless OIDC только по флагу; disabled fail-closed. Будущий HTTP contract code/message/correlationId без PII, 401/403/404 согласно объектной политике. Реализация transport остаётся HOLD до G1/Global DoR; не создавать контроллер или advice сейчас. |
| C7 | Utils | PageableUtils/MapperUtils/SafeLogger/DateUtils по именам не найдены. LocationMapper существует, Maven содержит MapStruct. Пагинация bounded/stable + tenant predicate; time Instant и domain policy; логирование без PII. Не считать доменный mapper дублем общего контракта; RFC только при реальной повторяемости. |
| C8 | AuditService | AuditAction — metadata-only record; AuditRetentionService/Scheduler — retention, не универсальный writer. IAM append-only iam_tenant_rbac_event, scope пишет crm.audit_event. Сохранить owner-specific audit внутри транзакции, без токенов/email/DEK; не вводить общий writer, который ломает ownership или atomicity. |
| C9 | RFC | Указать BSR, текущий класс/метод и причину невозможности переиспользования, callers, тенантность/PII, tx/idempotency, compatibility, тесты allow/deny/concurrent, owner decision. Принятый RFC добавляется сюда, не в локальные копии. |

## Обязательные общие инварианты

- Проверенная identity не означает разрешение; fresh account/workspace/member + explicit permission + object ownership. OWNER не автоматически получает business grants; platform admin не получает tenant data. Workload identity не может выполнить human command.
- Tenant scope проверяется по авторитетным строкам БД и composite predicates; global IAM/profile, public QR, system work и first-tenant имеют собственные границы, не искусственный tenant_id. Tenant context в events/async строго явный. Проверка A/B/AB, IDOR, revoked/stale actor и отсутствие side effects. 
- Транзакционные решения не кэшировать между транзакциями. Согласовать account → workspace → owner resource; несколько accounts в согласованном UUID порядке там, где нужен multi-account lock. Глобальный lock graph ещё не квалифицирован. 
- KMS/crypto через существующие TenantCryptoPort/FileContentCryptoPort; не логировать секреты, PII, plaintext или ключи. Append-only audit и независимые SQL oracles.
- Повторное использование подтверждённых общих механизмов обязательно. Наличие локального helper, доменного mapper или стандартного Java exception само по себе не доказывает критический дубль. Доказанный обход tenant/RBAC, конфликт контракта или несовместимый дубль — GAP с конкретным source/impact.
- Статусы для нового аудита: PASS (actual evidence), FAIL (observed failure), NOT PROVEN (нет полной проверки), GAP (конкретный разрыв); исторические статусы не переписывать. Global DoR и Service Freeze не отменяют existing G1–G4/Exact-SHA.

## Phase 0 — остаток

| ID | Что нужно закрыть | Статус |
|---|---|---|
| COMMON-G01 | Инвентаризировать реальные exception contracts и HTTP mapping всех модулей на M7; согласовать минимальный transport RFC, если несовместимость доказана. | NOT PROVEN |
| COMMON-G02 | Проверить consumption existing IAM permission gates, tenant predicates, workload scope и audit в M4/M7 каждого модуля. | NOT PROVEN |
| COMMON-G03 | Runtime evidence: existing PostgreSQL tests, KMS, revocation, exact SHA. | NOT PROVEN |

**Phase 0:** договорённость об использовании существующих компонентов зафиксирована; полной квалификации общего слоя нет. IAM source review допускается как следующий аудит, ORG и новые контроллеры остаются HOLD. Не создавать десять новых Java-классов только ради названий из задания.
