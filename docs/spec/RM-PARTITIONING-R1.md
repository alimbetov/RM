# RM-PARTITIONING-R1 — максимальная готовность доменов к партиционированию PostgreSQL

**Статус:** PROPOSED — техническое ТЗ; физических партиций в текущей ветке не создано.
**Ветка:** `feat/rm-kms-r1-implementation`
**Доменный стандарт:** [RM-MODULAR-DOMAIN-DB-R1](RM-MODULAR-DOMAIN-DB-R1.md).
**Ключевая цель:** использовать партиционирование максимально широко **там, где оно повышает производительность, изоляцию обслуживания, масштабируемость и скорость удаления/архивации**, без лавинообразного роста партиций и разрушения уникальности / FK.

## 1. Нормативные правила

- Модульный префикс обязателен: `crm_*`, `sales_*`, `inv_*`, `fin_*`, `file_*`, `mkt_*`, `audit_*`, `kms_*`.
- `tenant_id UUID` — неизменный владелец данных и KMS boundary. `region_zone_id VARCHAR(2)` — региональная зона из проверенного КАТО. Эти поля **никогда не эквивалентны**.
- `occurred_at` или `created_at` — бизнес/системная дата, явно задокументированная в каждом домене. Для неизменяемых финансовых и складских событий использовать бизнес-время `occurred_at` плюс `recorded_at` при необходимости, не подменять его датой БД.
- **Максимальное партиционирование — по семействам нагруженных данных, а не по каждой таблице.** Малые lookup, IAM, GEO, планы подписок, каталоги категорий, мастер-данные и KMS не партиционировать по умолчанию. Справочники хорошо работают с уникальными индексами и кешем.
- На старте никаких партиций на одну организацию, филиал или код КАТО: это вызывает тысячи физических таблиц, тяжелые DDL, pg_catalog и maintenance. Вместо этого ограниченное число `HASH(tenant_id)` buckets.
- Рекомендовать физический тип партиционирования только после сравнения с оптимизированной обычной таблицей под реалистичной нагрузкой.

## 2. Матрица доменов и схем

| Домен / таблицы (целевые имена) | Приоритет | Первичный кандидат | Когда и для чего |
|---|---|---|---|
| IAM: `iam_user_account`, `iam_tenant`, `iam_tenant_membership` | Не партиционировать R1 | PK/unique/index | Учётные записи и членство; высокая связность |
| GEO: `geo_kato_territory`; ORG: `org_organization`, `org_location` | Не партиционировать R1 | PK + индекс `tenant_id,region_zone_id` для локаций | Малые справочники и организации |
| FILES: `file_object`, `file_storage` | По метрикам, после FILES-R1.0 | `HASH(tenant_id)` при крупном реестре | Файловые метаданные; **сами байты в Local/RustFS, не PG** |
| FILES: `file_access_event`, `file_migration_event` | Высокий при большом трафике | `RANGE(occurred_at)` → `HASH(tenant_id)` | События скачиваний и миграций, TTL |
| CRM: `crm_customer`, `crm_contact`, PII `crm_*_secret` | Сначала индексы; затем HASH при росте | `HASH(tenant_id)` | Контактные карточки, быстрый customer lookup |
| CRM: `crm_customer_event`, `crm_communication_event` | Высокий | `RANGE(occurred_at)` → `HASH(tenant_id)` | История клиентов, ротация/архив периодов |
| CATALOG: `cat_category`, `cat_item`, `cat_variant`, `cat_price` | Обычно не партиционировать R1 | `tenant_id` + SKU, category / effective date индексы | Уникальность SKU в организации и поиск цен |
| SALES: `sales_order`, `sales_order_line` | По объёму и характеру запросов | `HASH(tenant_id)`; для региональных фактов см. ниже | История заказов, быстрый tenant/customer lookup |
| SALES: `sales_order_event`, `sales_estimate_revision_event` | Высокий | `RANGE(occurred_at)` → `HASH(tenant_id)` | Большая история и аудит смены статусов |
| INVENTORY: `inv_stock_balance`, `inv_stock_reservation` | Сначала без partitioning | `(tenant_id,location_id,variant_id)` PK/unique | Строгое конкурентное резервирование |
| INVENTORY: `inv_stock_movement` | Высокий | `RANGE(occurred_at)` → `HASH(tenant_id)` | Большие потоки движения и архив |
| FINANCE: `fin_invoice`, `fin_payment`, `fin_payment_allocation` | Сначала без partitioning | Индексы по tenant, контрагенту, периоду | ACID расчёты, глобальная внутри tenant идемпотентность |
| FINANCE: `fin_ledger_event`, `fin_payment_event` | Высокий | `RANGE(occurred_at)` → `HASH(tenant_id)` | Записи бухгалтерского следа / history, retention |
| MARKETING: `mkt_campaign`, `mkt_segment` | Не партиционировать R1 | PK + tenant index | Конфигурация и сегменты |
| MARKETING: `mkt_recipient`, `mkt_delivery_event` | Высокий при массовых рассылках | `HASH(tenant_id)`, для событий — `RANGE(occurred_at)` → `HASH(tenant_id)` | Массовые отправки/доставка, TTL |
| TASKS: `task_item` | Сначала без partitioning | `tenant_id,assignee_id,due_at` | Оперативные задачи |
| AUDIT: `audit_event`, KMS журнал операций | Высокий | `RANGE(occurred_at)` → `HASH(tenant_id)` (если поле применимо) | Архив, retention, контроль доказательств |
| KMS: `kms_tenant_key`, `kms_tenant_key_archive` | **Не партиционировать R1** | существующие PK/constraints | Сохранение механизма KMS/fencing |

**Пояснение:** `RANGE → HASH` — потенциально две ступени, **не три по умолчанию**. Дополнительная `LIST(region_zone_id)` допустима только на регионально-ориентированных таблицах с существенными региональными запросами, при оправданной сложности.

## 3. Региональное партиционирование и поиск клиента

На операции фиксируются `tenant_id`, `region_zone_id`, `kato_code`, `location_id`, `customer_id`, `occurred_at` при наличии реальной территориальной привязки. `region_zone_id` — **снимок региона места проведения операции**, а не обязательно адрес клиента или регистрации организации.

### 3.1. Альтернативы для `sales_order` / `inv_stock_movement`

- **A (базовая):** обычная таблица и индексы `(tenant_id,customer_id,occurred_at DESC)`, `(tenant_id,region_zone_id,occurred_at DESC)`.
- **B:** `HASH(tenant_id)` (например 8/16 bucket **как тестовая конфигурация**, не утвержденное число).
- **C:** `LIST(region_zone_id)` → `HASH(tenant_id)`, если запросы почти всегда ограничены регионом и известен стабильный справочник регионов.
- **D:** `RANGE(occurred_at)` → `HASH(tenant_id)`, если преобладают история, retention и временные интервалы.
- **E:** `RANGE(occurred_at)` → `LIST(region_zone_id)` → `HASH(tenant_id)` только для очень крупных event/fact таблиц после доказательного преимущества и контроля числа физических партиций.

Региональные партиции **не означают поиск по расстоянию**. Для реального радиуса поиска требуются координаты локаций и пространственный индекс PostGIS. Для клиента, действующего в нескольких регионах, поиск полной истории без region должен оставаться быстрым — обязательно сравнить с A/B.

### 3.2. Управление регионами

- Выделить специальное состояние `UNASSIGNED`/DEFAULT или nullable region для реально негеографических операций. Нельзя произвольно назначать регион клиенту.
- Коды областей сверяются по полной официальной версии КАТО; первые две цифры — только предложенная модель зон, с валидацией и сохранением исходного полного `kato_code`.
- Изменение региона локации **не переносит** историческое событие между партициями: event фиксирует исторический region snapshot. Новые операции используют актуальное размещение.
- Логику региональных таблиц не переносить на KMS или identity.

## 4. PostgreSQL DDL/integrity — обязательные ограничения

1. PostgreSQL UNIQUE/PRIMARY KEY на partitioned parent должен включать **все столбцы ключа партиционирования**, в том числе вложенные partition keys. Например при `HASH(tenant_id)` — `PRIMARY KEY (tenant_id,id)`; при `RANGE(occurred_at)` → `HASH(tenant_id)` — `PRIMARY KEY (occurred_at,tenant_id,id)`.
2. Это осложняет FK и идентичность сущностей: для событий использовать ссылку по `(tenant_id,occurred_at,id)` или отдельный **unpartitioned identity registry**, если нужен стабильный lookup только по `id`. Не объявлять `UUID id UNIQUE` на родительской partitioned таблице без нужных partition keys.
3. При `LIST(region_zone_id)` все необходимые уникальные ограничения включают регион. Если нужна уникальность SKU/номера счёта **в пределах tenant независимо от региона**, держать её в отдельной **непартиционированной таблице-регистре** или не партиционировать соответствующий агрегат по региону.
4. Композитные FK должны включать `tenant_id` и, если необходимо, `region_zone_id`/`occurred_at`. Запрет cross-tenant link обязателен на уровне БД для FK, поддерживающих tenant identity.
5. Для `NULL` partition keys предусмотреть `DEFAULT` partition или явный sentinel, не выводить регион из случайной строки.
6. PostgreSQL partition pruning проверять через `EXPLAIN (ANALYZE, BUFFERS)`, включая prepared statements и реальные JDBC bind parameters. `ORDER BY` и агрегации по всем регионам должны замеряться отдельно.
7. Для каждой parent и child миграции Liquibase должны быть детерминированы и повторно применимы. PostgreSQL-specific partition DDL не считать прошедшим приёмку только по H2 smoke; H2 использует непартиционированный тестовый эквивалент.
8. Индексы и `VACUUM`/ANALYZE, `autovacuum`, retention, backup/restore, attach/detach, lock behavior и tenant isolation проверяются на стенде, включая конкуренцию нескольких pods.
9. Нельзя автоматически создавать новую физическую партицию из транзакции запроса. Динамический `CREATE TABLE` per tenant/region запрещён; child partitions управляются миграциями/административными задачами с проверками.

### Пример базовой partitioned event-таблицы (проектная иллюстрация, НЕ миграция)

```sql
CREATE TABLE crm.crm_customer_event (
  tenant_id UUID NOT NULL,
  id UUID NOT NULL,
  customer_id UUID NOT NULL,
  occurred_at TIMESTAMPTZ NOT NULL,
  region_zone_id VARCHAR(2),
  event_type VARCHAR(40) NOT NULL,
  PRIMARY KEY (tenant_id, occurred_at, id)
) PARTITION BY RANGE (occurred_at);

CREATE TABLE crm.crm_customer_event_2027_01
PARTITION OF crm.crm_customer_event
FOR VALUES FROM ('2027-01-01') TO ('2027-02-01')
PARTITION BY HASH (tenant_id);

CREATE TABLE crm.crm_customer_event_2027_01_h00
PARTITION OF crm.crm_customer_event_2027_01
FOR VALUES WITH (MODULUS 8, REMAINDER 0);
-- Остальные 7 hash children создаются заранее версионированной миграцией.
```

Пример показывает, что `PRIMARY KEY` включает оба partition key (`occurred_at` и `tenant_id`); на родительской таблице нет глобального `UNIQUE(id)`. Реальный период и число buckets выбираются по нагрузочному тесту.

## 5. Защищённый контур CRM_PII и файловый домен

- `crm_pii.crm_contact_secret`, `crm_pii.crm_customer_secret` используют `tenant_id UUID` как KMS/AAD контекст. Шифрованные envelopes и логическая идентичность не меняются при перемещении строки между партициями. `region_zone_id` не используется в криптографических ключах и часто не применим для PII.
- На первом этапе достаточно обычной таблицы с `PRIMARY KEY(tenant_id,contact_id)`; будущая `HASH(tenant_id)` — только с сохранением FK и blob retrieval E2E.
- `file_object` и `file_storage` содержат метаданные/индекс, **содержимое лежит в серверном storage**, позже RustFS. Не пытаться ускорять скачивание бинарных файлов PostgreSQL-партициями. Ускорять file lookup индексом по `(tenant_id,id)`.
- Любой локальный disk-vs-PostgreSQL inconsistency должен иметь reconciler; на многоподовой конфигурации нужен общий persistent volume или более ранний RustFS.

## 6. План квалификации `RM-PART-QUAL-R1`

| Этап | Что проверяется | Критерий |
|---|---|---|
| P0 domain inventory | Все таблицы размечены `UNPARTITIONED / HASH / RANGE / REGION` | Нет таблиц без архитектурного решения; KMS/IAM без разрушительных миграций |
| P1 baseline | Native PostgreSQL индексы, `EXPLAIN`, планы JDBC, p50/p95/p99 | Измерен контрольный эталон без partitions |
| P2 HASH | `HASH(tenant_id)` на staging-копии крупных таблиц | Нет потерь, FK/unique корректны, p95/p99 сравнимы |
| P3 RANGE | Месячные/квартальные `RANGE` для immutable events | Retention, сканирование интервала, archive/recovery проверены |
| P4 REGION | `LIST(region_zone_id)`, при необходимости HASH внутри | Региональный pruning и полная история multi-region клиента |
| P5 multimodal | Совместный `RANGE→HASH` / региональные альтернативы | Выбран победитель по workload, а не максимальному количеству child tables |
| P6 failure | Конкурентные insert/update, crashed pod, duplicate idempotency keys, restore | ACID, tenant isolation, accuracy, idempotence unchanged |
| P7 acceptance | Review статей, индексов, storage cost, сложность ops | Partitioned решение получает явное разрешение перед production |

**Нагрузочные наборы:** 1 млн / 5 млн / 20 млн операций плюс перекос tenants (один tenant с 50% строк), multi-region клиенты, регион без событий, несколько сотен tenants, 1/2/5 pods. Сравнить объём индексов, диск, скорость миграций, p95/p99, aggregate by period, tenant-customer history, regional search, cross-region history, inserts, deletes, VACUUM.

**Порог принятия:** решение о партициях принимается при устойчивой и воспроизводимой пользе на приоритетных запросах и приемлемых затратах эксплуатации; произвольных обещаний «в N раз быстрее» нет. Формальный production gate блокирован до PostgreSQL-результатов.

## 7. Этапность без переусложнения

- **Сейчас:** проектировать большие таблицы с правильно названными `tenant_id`, `region_zone_id`, `occurred_at` и ключами; в R1 использовать обычные индексы и функциональные тесты.
- **После базового CRUD CRM/CATALOG/SALES:** проверить крупные event-таблицы в staging, включая REGION vs HASH для customer history.
- **Позже:** создавать физические партиции **только** для победивших кандидатов и управлять ими Liquibase/DBA. Не партиционировать все домены ради самого факта партиционирования.

**Важно:** слова «максимальное партиционирование» интерпретируются как **максимальная практическая масштабируемость с предсказуемой сложностью**, а не физическая разбивка любой таблицы.


## 8. Базовый порядок внедрения

[RM-IMPLEMENTATION-BASELINE-R1](RM-IMPLEMENTATION-BASELINE-R1.md) — единый порядок реализации до принятия решения о физическом партиционировании. В R1 проектируем partition-safe идентификаторы и временные/географические поля, используем индексы; нативные партиции запускаем только после PostgreSQL квалификации. Для FILES на R1 целевые таблицы `crm.file_*`, отдельная PostgreSQL схема `files` не создаётся.


## 9. Implemented qualification candidate: PostgreSQL audit RANGE → HASH

**Updated 2026-11-21.** Previous sections describe selection and constraints; the earlier statement that no physical partitions exist is now **outdated for the feature branch**. PostgreSQL-specific Liquibase changeset `rm:0018-audit-range-hash-postgresql` converts `crm.audit_event` into annual `RANGE(occurred_at)` parents for 2025, 2026, 2027 and DEFAULT, each with four `HASH(tenant_id)` leaf partitions. H2 remains unpartitioned. `rm:0019-partition-aware-query-indexes` supplies composite indexes to nonpartitioned domains without changing order, invoice, SKU or KMS uniqueness.

The existing audit key becomes `PRIMARY KEY(tenant_id,occurred_at,id)`; existing references by `(tenant_id,id)` alone **must not be introduced**. This is a branch-level physical prototype with automated PostgreSQL integration tests, **not** a production partitioning approval. Before deploying to an existing tenant database, prove there are no inbound audit foreign keys, verify production-scale migration time, counts, backups, PITR and partition-pruning benefit. A new date range overlapping DEFAULT requires an explicit data maintenance plan.

See [RM-LIQUIBASE-PARTITIONING-R1](../implementation/RM-LIQUIBASE-PARTITIONING-R1.md) for the actual SQL migration, test matrix and release HOLD.


## 10. Ночной retention 3–5 лет

Нормативное дополнение: [RM-AUDIT-NIGHTLY-RETENTION-R1](../implementation/RM-AUDIT-NIGHTLY-RETENTION-R1.md). `rm:0020-audit-retention-governance` добавляет утверждаемую per-tenant политику `retention_years BETWEEN 3 AND 5`, legal holds и журнал очисток. PostgreSQL worker выполняет **ночной пакетный DELETE** из распределённых RANGE→HASH audit leaf tables, `FOR UPDATE SKIP LOCKED`, глобальный advisory transaction lock, по умолчанию до 10×500 строк на запуск, 02:30 Asia/Almaty. Включение — `RM_RETENTION_ENABLED=true` **после** policy/legal/backup/DB grant qualification; неутверждённый tenant и события с active hold сохраняются.

**Важное разделение:** пакетная очистка строк и `DROP PARTITION` не эквивалентны. При смешении 3/4/5-летних политик и юридических запретов нельзя удалять целый годовой bucket. Retention-R1.2 должен проверять опустошение партиций и допуск detach/drop с DBA-процедурой. Финансовые операции и согласия не охвачены audit worker: их сроки требуют отдельной классификации.

## 11. PERF-R3/R4 — accepted target architecture (2026-12-03)
User-approved initial candidate: PostgreSQL HASH modulus 16. Use native partition routing, never persist application hashes or partition IDs. Core large CRM Customers/Contacts/PII/interaction history, Sales Orders/Items, Tasks/Events, FILES, QR and finance ledger: tenant_id. Regional analytical facts: tenant_id + stable region_zone_id derived from validated KATO hierarchy; warehouse movement history: tenant_id + immutable operation location_id. Inventory balances/reservations, IAM/KMS, small reference tables remain unpartitioned. Catalog only after measured growth. Existing audit RANGE + HASH unchanged. All candidates conditional on complete PK/UNIQUE/FK/idempotency/trigger/dependency audit, skew, tenant-only vs full-key pruning, 4/8/16/32 comparison and populated migration/restore qualification. Composite partition keys must not weaken tenant-wide uniqueness; keep nonpartitioned layout or separate atomic uniqueness registry if needed. Default page 25 / max 100 are target defaults, not silently changed existing REST contracts. Keyset for large histories. Caffeine L1, then Redis L2 only with qualified invalidation; RabbitMQ separately for async workloads; RustFS for binaries. Never cache raw DEKs, credentials or stale authorization decisions.

PERF-R2 evidence: 67f7191d, W3 PostgreSQL run 47143242390, 8/8 avatar/budget tests passed. One/ten rows: customers 27/27, contacts 28/28, members 22/22, personnel 22/22; KMS one query for each populated contact/personnel page. 25/26 workflows successful; CRM populated upgrade failed Maven Central HTTP 429. PERF-R4 candidate: KATO one immutable Caffeine DTO snapshot, 24h expire-after-write, atomic load, local statistics, transaction-local bypass; existing KATO command validation stays authoritative against DB. Reference dataset deployed by migration/restart; no runtime reference writer or distributed invalidation introduced. Cache tests cover hits, expiry, failed-load retry and rollback isolation. PERF-R3 candidate: actual constraint/index inventory and isolated 100k-row composite HASH-16 prepared generic plan pruning / uniqueness test, no production DDL. Runtime pending; full domain index EXPLAIN, 4/8/16/32 benchmark, 100-row HTTP budgets, mixed-generation KMS concurrency, Redis and migration closure remain open.

## 12. PERF-R3.4/R4.2 — local-only optimization decision
Redis and RabbitMQ explicitly deferred by user; no dependency, broker, deployment, distributed cache or event-bus work in this package. Local Caffeine reference snapshot factory centralizes positive TTL <=24h (RM_CACHE_REFERENCE_TTL, default 24h), one-entry bound, stats and transaction bypass. Only read-only immutable non-sensitive reference DTOs admitted. Runtime mutation policies remain unapproved. Benchmark ordinary indexed vs composite HASH 4/8/16/32 on identical 100k synthetic rows, 50% hot tenant, full grouping key and tenant-only reads, result equality, warmed p50/p95 and EXPLAIN BUFFERS. Explicit server PREPARE + force_generic_plan for pruning proof. Dedicated W3 workflow selects benchmark and cache tests, rejects missing/skipped cases, and expands avatar/KMS populated HTTP budgets to 1/10/25/50/100. Reviewed workflow blob updated only; no gate policy change. Measurements pending; no physical business migration or production admission. Benchmark is diagnostic (single connection, temporary tables, no sustained mixed writes); larger skewed workloads, real domain constraints and migration rehearsal remain open.

## 13. PERF-R5.1 — shared GEO cache and physical selection review
KatoTerritoryDirectory now consumes the same immutable KatoReferenceService snapshot as GEO HTTP. Existing public DTO and order retained, fresh KatoLocationPolicy command validation unchanged. Concurrent cold load test covers both readers. ISO currency validation already uses JVM Currency, not a DB dictionary; no extra cache. Tenant currency policy, balances, permissions, KMS, CRM categories remain authoritative DB reads. Catalog group revisions have immutable PostgreSQL triggers but current readers are transactional command validation (parent/kind/cycle/latest revision); no cross-request cache justified or introduced. Prefer bounded recursive ancestor query rather than caching command admission, subject to actual SQL evidence. Physical candidate review: task_event has inbound FK on (tenant_id,task_id,new_version) plus immutable trigger and command-request unique index; migration must preserve them. customer_interaction_event is first candidate for tenant-only HASH-16 rehearsal because its declared PK/unique include tenant_id, pending complete inbound dependency/trigger audit and measured tenant-only comparison. Composite regional benchmark alone cannot qualify tenant-only migration. Redis/RabbitMQ deferred. No production DDL. Runtime pending.

## 14. PERF-R3.6 — CRM interaction event rehearsal candidate
First tenant-only candidate crm.customer_interaction_event. Existing DDL: PK(tenant_id,id), UNIQUE(tenant_id,interaction_id,new_version), two outbound FKs, action CHECK, history index, immutable row trigger. No inbound FK found in source; runtime preflight rejects inbound FK/view dependencies. Dedicated CRM populated upgrade workflow rehearses actual table copy and swap in an exclusive transaction, with 100k additional synthetic events across two tenants (75/25 split; not a real business lifecycle distribution). LIKE INCLUDING ALL copies indexes/constraints; FKs and trigger explicitly reconstructed. Exact bidirectional EXCEPT ALL, catalog shape equality, 16 leaves, generic pruning, SQLSTATE negative checks, real service transition and rollback restore required. Ordinary vs HASH16 history read diagnostic p50/p95 and EXPLAIN BUFFERS. No persistent Liquibase change or deployment approval; table owner/grants/RLS/publication dependencies, mixed concurrent writers, committed migration and restore rehearsal still required before production. Benchmark on 5596a122 remained in progress when this candidate was prepared. Redis/RabbitMQ deferred.

## 15. PERF-R3.7A/B/C — security and concurrency candidate
R3.4 evidence: 5596a122 W3 run 47148984573 passed. Actual 1/10/25/50/100 budgets constant: 27/28/22/22 SQL for customers/contacts/members/personnel respectively. Composite benchmark hot tenant p95 (tenant-only/full key ms): ordinary 0.441/0.479, H4 0.374/0.340, H8 0.573/0.342, H16 0.472/0.275, H32 0.766/0.509. H16 is not universal winner; H4 stable in this run. No production partition count selected by these results. R3.6 job queued at review. R3.7 isolated disposable schema fixture adds explicit preflight rejection of RLS/policies, column ACLs, inbound FK/views/publications; actual role SELECT allowed/INSERT denied; owner and fixture ACL restored on new parent. Separate connections and pg_blocking_pids prove writer-before-lock and writer waiting during swap; server PREPARE across commit; pg_terminate_backend before and after commit tests DB session loss, not JVM/process/power failure. No actual CRM table committed migration. Fixture-specific ACL, not a generic ACL replay implementation; child ownership/grants, grant options, arbitrary role ACLs, all dependency categories, prepared writer against actual CRM service, independent JVM and backup/PITR still open. New exact-SHA qualification pending. Redis/RabbitMQ deferred.

## 16. PERF-R3.7Q — integrated committed rehearsal (candidate)
R3.6 original run 47150104398 cancelled by newer SHA; no PASS claimed. R3.7Q final step in disposable PostgreSQL CI database rm_test only, explicit flag plus GitHub Actions guard. Real CRM event table committed swap, aggregate-before-event exclusive locks, bidirectional row comparison, FK and immutable trigger reconstruction, DROP old RESTRICT (no writable stale relation). Owner-issued ACL replay from aclexplode includes PUBLIC and grant options; unknown grant chains rejected, leaf direct grants removed, owner verified. Two synthetic roles exercise SELECT WITH GRANT OPTION and INSERT; concurrent real service CAS on same interaction plus unrelated tenant, replay and tenant history fence. No production migration. ACL grant chains, ownership transfer to non-current owner, independent JVM/power-loss/PITR and writer overlap during actual swap remain open. Partition decision HOLD until all qualification and repeatable domain workload benefit; default ordinary indexed table. Redis/RabbitMQ deferred. CI pending.

## 17. PERF-R5.3A/B/C — bounded SQL optimization
Catalog appendNode replaces up to 31 ancestor queries with one bounded recursive CTE (tenant and kind scoped). Parent check and revision CAS unchanged; depth/cycle checks remain fail closed. Sales status history uses existence-only lookup rather than loading order lines. Test-only JDBC relation counts and populated 100-row Sales and Inventory balance budgets at 1/10/25/50/100, plus Catalog depth and cross-tenant/kind regression tests. Expected business SQL budgets: Sales history 2 instead of 3; Sales search and stock balance 2; Catalog append nonroot 4 including INSERT. Runtime pending; no schema migration, Redis or RabbitMQ. CRM partition qualification remains open; no claim of whole-domain audit closure.

## 18. PERF-R5.3D/E — read budgets and stocktake optimization candidate
Catalog 100 real drafts, tenant-scoped 1/10/25/50/100 pages: two cat_item SQL, no translation/price queries. Inventory movement pages reuse 100 receipt fixture, two movement SQL; missing reservation history verifies two SQL only (populated reservation history remains open). Public card tests empty and two approved derivatives, one offer projection; 20-image and regional budgets remain open. Stocktake start acquires warehouse admission once, preserves ascending Java UUID per-SKU product and balance locks, batches up to 100 line inserts with result validation; post path unchanged. IAM association sample: OrganizationMembershipEntity, WorkspaceEntity, GlobalRoleAssignmentEntity store scalar UUIDs, no JPA association fetching in these three. No global fetch policy change; remaining entity/repository and Intelligence/Reporting audit open. Runtime pending. Redis/RabbitMQ and physical schema unchanged.

## 19. PERF-R5.4A — stocktake post and index evidence candidate
Post now admits warehouse once, preserves interleaved SKU owner/balance locks and aligns SKU ordering with start (Java signed UUID comparator; PostgreSQL native UUID order differs). Do not replace with independent bulk owner/balance locks without a complete cross-writer lock-order proof. Keep actual persisted posting-version read and canonical fact append. Test 100 real positions, no-change post, no fake movement, replay and one warehouse SQL; log PostgreSQL EXPLAIN ANALYZE BUFFERS for stock balance and movement reads and actual catalog index definitions. Small fixture diagnostic only; no index selection or new DDL. OrganizationLocationQueryService maps scalar entity fields through MapStruct; sampled IAM management uses bounded JDBC pages and batch avatars; AuthorizedAnalyticalReadService already groups bounded metric windows under shared snapshot and report batch staging uses bounded JSON batches. Further analysis required for repeated L0/L3 scans and manual repository loops. No global fetch/cache policy change. R5.4A runtime pending; no production admission. Redis/RabbitMQ deferred.

## 20. PERF-R5.4B/D/E — snapshot metadata reuse and index experiment
Ordinary analytical windows now load calendar policy, scope identity checks, transaction time, source revision and active pointer once in their existing read-only RR transaction. Per-metric admission, proof checks and L0/L3 formulas unchanged; no cross-transaction cache. Report path already groups periods and unchanged. Multi-metric aggregate scan fusion remains open. Index diagnostic compares isolated 100k-row movement-like fixture, existing-style 3-column index vs deterministic 4-column and receipt-only partial index (one at a time; unfiltered and receipt queries), exact ordered result parity, 5 warmups/30 samples, EXPLAIN ANALYZE BUFFERS. Not a production schema migration or measured result yet. Inventory bulk lock loading deferred: separate owner/balance batches may alter interleaved lock protocol; preserve current locks until cross-writer proof. Previous SHA MVP workflow failed Maven Central 403 resolving maven-clean-plugin, not a demonstrated business failure. CI gates unchanged. Redis/RabbitMQ deferred.

## 21. PERF-R6.1/4/5/6/7 — local metadata cache foundation
LocalDomainCacheFactory provides bounded Caffeine metadata entries (default 1024, max 4096 per cache, TTL <=60s), atomic same-key load, no negative caching, transaction/synchronization bypass, afterCommit-only generation invalidation and bounded retry of in-flight stale loads. Coarse generation fences avoid unbounded per-key tombstones. Old-generation entries unreachable but retained until TTL/size eviction. Statistics expose counts only; no external metrics endpoint or global heap byte budget. Unit tests exercise expiry, eviction, null/failure, simulated commit/rollback and concurrent cold load/in-flight invalidation. KATO immutable snapshot remains existing implementation. No mutable domain consumer admitted: local invalidation cannot fence another JVM; actual authorized versioned metadata use must preserve DB authorization and transaction snapshot. Calendar policy version reads currently inside authorization transaction; do not bypass snapshot to force cache hits. Real PostgreSQL transaction and multi-JVM qualification open. No Redis/RabbitMQ. CI pending.

## 22. PERF-R6.3Q/R6-Q — real transaction evidence and first safe lookup
KATO runtime exact-code/ancestor lookups now use an immutable code map derived from the same reference snapshot identity, not an independently expiring DB cache. Transaction or synchronization scopes build only local maps and bypass reference cache. One retained lookup plus existing reference snapshot; no mutable tenant domain admitted. Calendar policy exact revisions are DB append-only on PostgreSQL, but existing authorized reads run inside transaction snapshots; no bypass for cache hits. Dedicated PostgreSQL test uses isolated real committed rows, Spring transaction manager, rollback/commit, TTL ticker, tenant/version composite keys, negative misses, independent cache instances (not independent JVMs), in-flight load racing with commit and eight concurrent cold reads. Demonstrates explicitly stale peer until TTL, not distributed invalidation. W3 exact-SHA step requires marker and PostgreSQL 17. Runtime pending. No Redis/RabbitMQ, no production DDL or permission cache.

## 23. PERF-R6-FINAL.1 — evidence and independent JVM qualification
34816d56 W3 run 47155372453 PASS, actual PERF-R6 marker confirmed. Synthetic movement index p95 unfiltered/receipt ms: shape0 .617/.723, shape1 .479/1.180, partial 3.531/.397 (partial not replacement for general index). CRM R3.6 passed 100003 rows, ordinary p95 1.801 ms vs HASH16 .440 ms, one run only. CRM R3.7 failed on pooled close after deliberate backend termination (57P01); explicitly consume expected disconnect before close, retain all assertions. Radar F2 command degradation 71.862% >10% remains open, no relaxed gate. New child JVM test shares real PostgreSQL, explicit revision keys, rollback, peer TTL stale demonstration, cold/warm/disabled lookup diagnostic 5 warmups/30 samples; generation cleanup on statistics removes old generations without afterCommit blocking. No full RM child Spring context, no admitted mutable metadata consumer. Calendar immutable trigger and no-truncate trigger reviewed in DDL, runtime negative proof still open. Aggregate heap bytes, central registry and Micrometer/Prometheus integration still open; do not expose management endpoints without security qualification. Exact SHA pending. No production DDL, Redis or RabbitMQ.
