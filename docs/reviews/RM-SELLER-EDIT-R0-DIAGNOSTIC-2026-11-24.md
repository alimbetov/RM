# RM SELLER-EDIT-R0 — диагностика сервисов и доказательств до Excel-импорта

**Дата ревизии:** 2026-11-24. **Ветка:** `base_dev`. **Тип:** preparatory service qualification, **не** реализация `RM-MVP-ONBOARD-01/R1`.
**Нормативная спецификация:** `docs/spec/RM-MVP-ONBOARD-01-XLSX-SELLER-EDITS-TENANT-RBAC-R1.md`.
**Доказанная исходная CI baseline до новых тестов:** `b58e7d2bc8705b58a64b876ae4ffaaab1d36af04`, восемь обязательных доменных групп и exact-SHA admission `SUCCESS` (https://github.com/alimbetov/RM/actions/runs/45319770060).
**Новые проверки:** `CatalogQualificationTest.sellerEditR0*`, добавлены в `base_dev`; статус PASS присваивать только после выполнения PostgreSQL XML на **конечном SHA**.

**ПРЯМОЙ ЗАПРЕТ:** не создавать XLSX renderer/parser, ingestion DTO, HTTP-контроллеры, batch persistence, import receipt, новых пользователей, новые роли, исправления «на всякий случай» или новую бизнес-модель. Текущая работа: read-only source review, тесты существующих сервисных команд, PostgreSQL evidence, дефектный реестр.

## 1. Жёсткие факты по коду

| Домен/сервис | Подтверждено кодом | Ограничение / диагностический вывод |
|---|---|---|
| `TenantAuthorization.requireForCommand` | Сверяет ACTIVE actor, ACTIVE organization workspace и ACTIVE membership; когда `iam_tenant_rbac_config.enforced=TRUE`, использует явные grants по активным ролям сотрудника | При `enforced=FALSE` работает **legacy membership-role fallback**. Для будущего импорта это **не** достаточное admission; требуется обязательное строгое `enforced=TRUE`. |
| `VerifiedTenantRoleCommands` / `TenantRoleService` | Tenant owner управляет ролями, grant/revoke, assign/unassign, enable; права разграничены по tenant | `TENANT_RBAC_MANAGE` не делегируется обычной ролью. Будущий импорт не должен получать «IMPORT_ALL» или SYSTEM actor. |
| `CatalogItemService` | `createDraft`, `updateModelCode`, `upsertTranslation`, `addPriceRevision`, `publish`, `archive` с tenant и domain permission; `rowVersion` CAS и append-only price/events | Модель и перевод изменяются только у `DRAFT` (`lockedDraft`). Редактирование названия уже опубликованного SKU **не поддержано данным сервисом**: не обещать это в будущих шаблонах. SKU — стабильный ключ и не массово переименовывается. |
| `StorefrontOfferService` | `createDraft`, `updatePrice`, `publish`, `pause`, `hide` с отдельными `STOREFRONT_OFFER_MANAGE` и `STOREFRONT_OFFER_PUBLISH`, tenant locking, price revisions, immutable accepted order snapshots | Seller offer price **не равен** catalog price. Никакого обхода явной публикации или price confirmation. |
| `InventoryAuthorizedCommandService.receive/correct` | Требует `INVENTORY_RECEIVE` или `INVENTORY_ADJUST`, использует `InventoryMovementService.adjust`, который проверяет tenant/location/item и ведёт ledger/idempotent request-key | **Изначально выявленный P0-BLOCKER-R0-01:** в исходной реализации не было warehouse assignment на receive/correct. В подготовительном патче строгого режима `rm.mvp.service-mode.enabled=true` добавлена проверка `WarehouseStaffScopeService.requireAssigned` перед всеми standalone INVENTORY-операциями (`receive/correct/writeOff/transfer/startStocktake/recordCount/postStocktake/cancelStocktake`), включая проверку обоих складов для transfer и канонического склада существующей stocktake. **12 целевых PG тестов обязательны; PASS только по Surefire exact SHA.** Старые конфигурации с флагом `false` не считаются квалифицированными для работы продавца. |
| `WarehouseStaffScopeService` | Существующая scoped authorisation с записью assignment/revocation и транзакционными блокировками | Ужесточение не требует нового IAM домена; нужно переиспользовать на штатном inventory command boundary, не в обход через Excel. |
| `CommerceCurrencyAdmission` | Strict-service mode требует валютный admission; KZT-only policy квалифицирована для commerce | XLSX KZT enforcement и синхронизация preview/commit ещё не существуют; квалифицировать только после seller-edit gate. |
| `CatalogItemService.createDraft` | SKU tenant-owned, uniqueness и immutable event | Нет самостоятельного batch request receipt на все команды. Нельзя автоматически утверждать exactly-once для импорта из одной SKU-уникальности. |
| `Task/CRM/Sales` | Отдельно проверены W1–W6, в том числе Business и QR journeys | На подготовительном этапе **не** расширять эти домены. Проверять, что seller price change не переписывает order/quote snapshots. |

### Диагностическое уточнение после патча R0

- **Доказано на SHA `45d80b2f4468aa6401e25f18e43635ce7649c699`:** [целевой PostgreSQL run 45326189410](https://github.com/alimbetov/RM/actions/runs/45326189410) = SUCCESS, первые 10 именованных методов. Это историческая квалификация *до* расширения scope на `writeOff/transfer/stocktake`.
- **Новые обязательные проверки:** `SellerWarehouseScopeR0QualificationTest` теперь содержит 7 методов, `StorefrontManagementQualificationTest` — 2 seller-role race метода, `CatalogQualificationTest` — 3 seller-edit метода, всего **12** конкретных R0 тестов. Соответствие `PASS@SHA` необходимо заново подтвердить на текущем HEAD.
- **Не скрывать конфигурацию:** складской gate обязателен при `rm.mvp.service-mode.enabled=true`. При `false` прежние пути существуют как legacy/test compatibility; их нельзя считать admission будущей загрузки данных.
- **Lock DAG:** `TenantAuthorization` → `WarehouseStaffScopeService.requireAssigned` → INVENTORY request lock/stock ledger; для transfer оба warehouse scope берутся в порядке UUID; для stocktake склад определяется по хранимому `stocktakeId`, а не полям входного файла. При гонке owner revocation и command проверяются обе последовательности.
- **Тестовые фикстуры:** прямые SQL INSERT допустимы только для создания исходного tenant/location/product, все операции inventory/price проходят реальные сервисные команды. Любой negative test сверяется независимым SQL oracle (движения, балансы, версии, price history).

## 2. Реестр тестового покрытия по 24 SEC-сценариям

**Статусы:**
- **CANDIDATE** — в репозитории найден существующий подходящий тест, фактический PASS на конечном R0 SHA требует evidence;
- **NEW** — добавлен новый тест `sellerEditR0*`, подлежит исполнению на PostgreSQL;
- **PARTIAL** — существующий тест покрывает отдельный инвариант, но не весь SEC-сценарий;
- **BLOCKER** — требование не обеспечено текущей service boundary; нужен red-test и точечное исправление отдельно от Excel;
- **DEFERRED** — сценарий требует ещё не реализованных XLSX/preview/batch контрактов; **не** считать покрытием текущего этапа.

| Сценарий | Статус | Точное доказательство или отсутствующий контракт |
|---|---|---|
| `SEC-01` чужой tenant item/offerId | NEW + CANDIDATE | `CatalogQualificationTest.sellerEditR0SameSkuAcrossTenantsUsesEmployeeSpecificGrants`; `StorefrontManagementQualificationTest.grantsAreRequiredAndForeignStorefrontIsNotAddressable` |
| `SEC-02` одинаковый SKU в A/B | NEW | `CatalogQualificationTest.sellerEditR0SameSkuAcrossTenantsUsesEmployeeSpecificGrants`, SQL oracle по обоим tenant |
| `SEC-03` один сотрудник, разные grants A/B | NEW | `CatalogQualificationTest.sellerEditR0SameSkuAcrossTenantsUsesEmployeeSpecificGrants`, price deny в B и allow в A |
| `SEC-04` catalog editor без price grant | NEW + CANDIDATE | `CatalogQualificationTest.sellerEditR0RevokedPriceGrantCannotAppendAnotherRevision`; `draftTranslationsAndVersionCasCannotLeakOtherTenant` |
| `SEC-05` offer manage без publish | CANDIDATE | `StorefrontManagementQualificationTest.managementAndPublicationPermissionsAreIndependent` |
| `SEC-06` readonly preview→apply | DEFERRED | Preview и apply в рамках R0 намеренно не существуют; прямые service-deny тесты: `UserRoleMatrixR31QualificationTest.urR31AllFiveMembershipRolesHaveFallbackReadButNoImplicitWrite` |
| `SEC-07` owner не обходит доменные grants | PARTIAL | `UserRoleMatrixR31QualificationTest.urR31ExplicitGrantsAuthorizeEachRoleAndRevocationFencesNextCommand`; отдельный owner-only-negative test ещё требуется |
| `SEC-08` нет складского назначения | **PATCHED / PG RECHECK** | `SellerWarehouseScopeR0QualificationTest.sellerR0ReceiptAndCorrectionRequireAssignedWarehouseDespiteTenantGrants`, `sellerR0AllInventoryMutationsRespectWarehouseAssignment`, `sellerR0ForeignTenantWarehouseAndSkuCannotBeUsedWithOwnGrants`; прежний обход устранён в strict-mode, exact-SHA PG proof ещё требуется на последнем HEAD |
| `SEC-09` отзыв роли между preview/commit | PARTIAL | `CatalogQualificationTest.sellerEditR0RevokedPriceGrantCannotAppendAnotherRevision`, `StorefrontManagementQualificationTest.pass09RevocationIsEffectiveAcrossBothOfferEntryPoints`; preview нет |
| `SEC-10` revoke против массового apply | PARTIAL | `StorefrontManagementQualificationTest.postgresAdmittedSellerCommandCompletesBeforePermissionRevoke` и другие per-command race tests; массового commit нет |
| `SEC-11` двое продавцов, одна price version | NEW | `CatalogQualificationTest.sellerEditR0PostgresTwoEditorsOneCatalogPriceRevisionWins`; `StorefrontManagementQualificationTest.concurrentSellerPriceUpdateAndCheckoutCannotMixCommercialSnapshot` |
| `SEC-12` цена против QR/quote snapshot | CANDIDATE | `StorefrontManagementQualificationTest.offerVersionCasAndCheckoutSnapshotStayImmutable`, `curR1cPostgresCheckoutVsApprovedPriceHasSingleSnapshot` |
| `SEC-13` foreign offer не меняет чужой QR | PARTIAL | `PublishedOfferQrQualificationTest.qrP02SameSkuAcrossSellersAndForeignTenantMutationsRemainIsolated`; нет batch path |
| `SEC-14` две строки одной цены в workbook | DEFERRED | Отсутствует XLSX parser и rowset normalization |
| `SEC-15` lost-response повтор импорта | DEFERRED | Per-domain stock replay: `InventoryMovementQualificationTest.concurrentSameKeyPostsExactlyOneMovement`; batch receipt отсутствует |
| `SEC-16` запрос того же requestKey иного tenant/actor | DEFERRED | Batch payload identity и сквозной receipt отсутствуют |
| `SEC-17` устаревший rowVersion при записи | CANDIDATE | `CatalogQualificationTest.draftTranslationsAndVersionCasCannotLeakOtherTenant`, `StorefrontManagementQualificationTest.offerVersionCasAndCheckoutSnapshotStayImmutable` |
| `SEC-18` неверный KZT/qty/warehouse | PARTIAL | `CommerceCurrencyAdmissionQualificationTest.curc03UsdPublishedLegacyOfferRejectedWithoutOrder`, `InventoryMovementQualificationTest.cannotReduceBelowReservedOrCrossTenantReference`; workbook validation отсутствует |
| `SEC-19` формулы, внешние ссылки, zip bombs | DEFERRED | XLSX parser отсутствует; не создавать его в R0 |
| `SEC-20` CRM PII в workbook | DEFERRED | CRM XLSX находится после отдельного privacy gate |
| `SEC-21` склад закрыт между preview/apply | PARTIAL | `OrganizationLocationR11ConcurrencyQualificationTest.postgresDeactivationWinsThenReceiptCannotInitializeOrPost`; импорт отсутствует |
| `SEC-22` rollback середины XLSX batch | DEFERRED | Нет общей batch boundary; не обещать all-or-nothing |
| `SEC-23` валютная policy меняется после preview | PARTIAL | `CommerceCurrencyAdmissionQualificationTest.curc06PostgresPolicyChangeVsCheckoutLinearizes`; preview отсутствует |
| `SEC-24` spreadsheet formula injection export→import | DEFERRED | Экспорт XLSX ещё не существует |

## 3. Матрица шести пользовательских EDIT-сценариев

| ID | Статус | Тесты/разрыв |
|---|---|---|
| `EDIT-01` draft→изменение→цена→publish | PARTIAL | `CatalogQualificationTest.twoTenantCatalogSkuPricePublicationAndReadOnlyBoundary` и `draftTranslationsAndVersionCasCannotLeakOtherTenant`; нужен единый сценарий с раздельными actor grants и SQL audit |
| `EDIT-02` seller price revision не пересчитывает старый заказ | CANDIDATE | `StorefrontManagementQualificationTest.offerVersionCasAndCheckoutSnapshotStayImmutable` |
| `EDIT-03` scoped warehouse receive и readonly-deny | **PATCHED / PG RECHECK** | `SellerWarehouseScopeR0QualificationTest.sellerR0WarehouseScopeAndRoleRevocationBothBlockNewInventoryWrites`, `sellerR0PostgresAdmittedReceiptCommitsBeforeWarehouseScopeRevocation`, `sellerR0PostgresScopeRevocationCommitsBeforeReceiptWithZeroLedger`, `sellerR0PostgresRoleRevocationCommitsBeforeReceiptWithZeroLedger`, отдельный exact-SHA proof |
| `EDIT-04` 1000 строк, один ошибочный SKU, full rollback | DEFERRED | Импорта нет; требования к batch зафиксированы без ложного PASS |
| `EDIT-05` два редактора, одна версия товара | NEW | `CatalogQualificationTest.sellerEditR0PostgresTwoEditorsOneCatalogPriceRevisionWins` |
| `EDIT-06` export→edit→preview→apply→export | DEFERRED | XLSX-контракт не реализован |

## 4. Очередь подготовительных работ без функционального расширения

| Порядок | Код | Операция | Результат |
|---|---|---|---|
| 1 | `R0-DIAG-01` | Прогнать новые `sellerEditR0*` вместе с прежним `CatalogQualificationTest` на PostgreSQL, проверить SQL oracle/skip=0 | Подтверждённые SEC-01/02/03/04/09/11/17 и EDIT-05 в границах реальных методов |
| 2 | `R0-DIAG-02` | Собрать exact SHA evidence по `StorefrontManagementQualificationTest` и tenant role matrix | Не утверждать snapshot/race PASS без исполняемого XML |
| 3 | `R0-DIAG-03` | Патч `InventoryAuthorizedCommandService` + `SellerWarehouseScopeR0QualificationTest` (7 именованных методов), проверка двух tenant/двух складов, scope/role races и всех stock mutations | **PATCHED**, требуется повторный PG на итоговом SHA, без skipped |
| 4 | `R0-DIAG-04` | Owner without domain grant и staff revoke/disable/foreign tenant негативные тесты | IAM RBAC proof для будущего seller-edit |
| 5 | `R0-DIAG-05` | Price CAS race с параллельным checkout; проверить immutable order snapshots, историю, inventory | Нет новых API/модулей |
| 6 | `R0-REPORT` | Один evidence manifest: source SHA, run URLs, suite/method, tests/fail/error/skip, SQL oracle, P0 HOLD/QUALIFIED | Протокол готовности **к проектированию**, но **не** к импорту |

### Stop/Go

- `STOP`: отсутствие warehouse scope при receive/correct; FKs чужого tenant; роль отозвана, но запись успешна; двойная price revision; изменение уже принятой цены заказа; ошибки/пропуски обязательных PG методов.
- `GO` только для **следующего подготовительного red-test/patch review**, когда соответствующий P0 закрыт и CI выполнен на конечном SHA.
- **Не ставить `SELLER_EDIT_SECURITY_PASS`, `XLSX_IMPORT_PASS` или `ONBOARD_SERVICE_QUALIFIED`** по этому документу: это реестр обнаруженного покрытия и блокеров.
- W1–W6 baseline остаётся завершённым на ранее подтверждённом SHA; любое изменение branch HEAD требует отдельного exact-SHA подтверждения. Никакого merge в `main` или production admission.

**Итог:** сейчас тестируем обычную работу продавца и сотрудника, а не импорт. Сначала доказываем, что сервисы невозможно использовать для записи в чужую организацию/склад и без полномочий. Только после отдельного разрешения можно вернуться к концепции XLSX.

## 5. R1U-R0.1–R0.2 — Owner composition diagnostic (2026-12-04)

Pinned source baseline 890fa1f898fdd22b504119c32739874869669125. Status TESTS SAVED / EXECUTION PENDING / GATE-0 HOLD. No XLSX/preview/receipt implementation, no new route or production code. Existing 15-name dedicated workflow expanded to 18 mandatory methods, without removing a prior method.

New test obligations:
- CatalogQualificationTest.sellerEditR0EnforcedOwnerHasNoImplicitCatalogWriteOrPriceGrant — explicit enforced-RBAC OWNER without grant cannot create/price/append group; employee with grants can; independent catalog rows/version/event/price/group counts.
- SellerWarehouseScopeR0QualificationTest.sellerR0PgExistingOwnerCommandsCommitDraftGroupPriceAndReceiptTogether — existing owner calls in TransactionTemplate, strict warehouse scope, real PG; independent item/i18n/group/price/event/position/movement/canonical fact counts and actual values; DRAFT remains DRAFT.
- SellerWarehouseScopeR0QualificationTest.sellerR0PgExistingOwnerCommandsRollbackDraftGroupPriceReceiptAndFact — fault after all owner commands, independent PG oracle no residue including movement key and canonical fact; same legitimate inputs retry once. Tests use existing synthetic OIDC resolver fixture, not Native HTTP, no claim of independent JVM or whole-file proof. Actual required execution pending.

Static source review:
- TenantAuthorization requires current actor then workspace fences; enforced grants apply even to OWNER except TENANT_RBAC_MANAGE. WarehouseStaffScopeService admission remains necessary with strict mode. Catalog create/assign/price and inventory authorized commands use REQUIRED by default; CanonicalFactAppender.appendLive is MANDATORY. This gives a candidate shared transaction, not proof of actual join/rollback until tests execute.
- CatalogGroupService.appendNode serializes duplicate head revisions via uniqueness/ON CONFLICT, assign locks item and validates tenant/kind/node, not current head. Historical assignment is an existing supported contract. R1U current-head requirement remains P0 HOLD pending owner fence, not an existing defect to change without review. Two append/assignment races already present do not prove append vs current-head assignment race.
- TenantEmployeeSeparationService sets LEFT and increments membership row_version, revokes scope. TenantMemberEnrollmentService.rehire sets INVITED and increments version, accept sets ACTIVE and increments version, versioned invitation generation checked. Candidate membership ID+version fence plausible for these writers; exhaustive lifecycle, account and scope proof still OPEN.
- Inventory movement obtains tenant request stripe then owner location/product and stock; outer strict scope locks precede movement. Catalogue price/item and group assignment hold item row lock. Archive avoids inverse stock/offer locks via nonlocking usage reads. Storefront has own currency/storefront/item lock sequence. Composition in single-thread tests does not prove concurrent DAG, row ordering, implicit FK locks, Native session admission, 1000-row cap or crash recovery. R0.2 stays OPEN; do not implement batch by looping these commands until actual graph and race proof.
- Catalog native HTTP price DTO uses @Digits(15,4); service checks nonnegative and scale<=4, actual DB precision to verify; inventory DTO same digits, service precision<=19 scale<=4, aggregate balance guard. Need schema and owner numeric parity review, no importer validation bypass.

Current baseline push inventory had 24 workflows (23 queued, 1 pending as observed), dedicated seller-edit path filter had not run on documentation-only SHA. New test paths trigger dedicated PostgreSQL workflow on base_dev push. Require exact new SHA, actual Surefire reports and zero required skips/failures. No historical 36/36 or static review promoted to SELLER_EDIT_SECURITY_PASS. Existing parent gates unchanged. Next: verify 18-name evidence, resolve confirmed failures, complete owner lock graph and lifecycle fence; maintain GATE-0 HOLD until actual admission.

## 6. R1U-R0.2Q — concurrent owner qualification and lock graph (2026-12-04)

Source baseline 021ab1aab490777c319c79018fead1fba3058972. Prior dedicated run [47390697568](https://github.com/alimbetov/RM/actions/runs/47390697568), job 145242939057 was queued when inspected; no 18-name execution evidence observed. Added three named PG tests to same dedicated workflow, now 21 mandatory names, no prior case removed. No new runtime implementation or global admission gate change. Test-only OIDC actors, separate database sessions/transactions via TransactionTemplate, independent SQL oracles, bounded barriers and actual pg_blocking_pids(waiter) showing the expected blocker. Not Native session/independent JVM or full batch proof.

- sellerR0PgComposedOwnerCommitFencesConcurrentReceiptGrantRevoke: composition completes under admitted transaction, concurrent grant revoke waits on actual DB lock, commit then revoke, all eight owner footprints committed once, next receipt denied.
- sellerR0PgReceiptGrantRevokeWinsAndComposedOwnerWritesRollback: revoke holds transaction, writer waits on real DB lock, revoke commits, catalog/group/price work followed by denied receipt rolls back; compare eight tenant-table counts and SKU/key absence; explicit regrant then normal composition succeeds.
- sellerR0PgGlobalMovementBucketSerializesDifferentTenantsWithoutDataLeak: select two legitimate movement keys with same existing bucket in separate tenant fixtures; actual second owner command waits on first backend, both eventually commit only own ledger/balance.

### R0.2Q lock graph: source-confirmed edges, not approved batch order

| Boundary | Source acquisition / constraints |
|---|---|
| NativeSessionService.withActor / withActorAndAccounts | account FOR UPDATE (sorted participating account IDs) -> current session eligibility/touch -> callback in same owning writable transaction; no escaped actor. withActorReadCommitted uses REQUIRES_NEW; do not nest it inside a would-be outer batch TX |
| TenantAuthorization.requireForCommand | actor account -> workspace shared on PG; fresh membership and explicit enforced grants; owner revoke workspace exclusive; lifecycle writers must share protocol |
| WarehouseStaffScopeService.requireAssigned | MANDATORY, location SHARE -> assignment SHARE after domain grant; assignment writer locks accounts -> workspace -> location UPDATE -> scope UPDATE |
| CatalogItemService | create inserts tenant SKU and translation/event; price locks item UPDATE, checks CAS and effective time; archive locks item UPDATE, then only nonlocking inventory/offer blocker reads |
| CatalogGroupService | append checks head then unique revision insert; assign locks item UPDATE and checks immutable node/kind and assignment revision; no common current-head fence |
| InventoryMovementService | after strict scope, global request bucket UPDATE -> location SHARE -> item SHARE -> position initialize ON CONFLICT DO NOTHING -> stock UPDATE -> immutable movement -> MANDATORY canonical fact/dimension capture |
| InventoryTransferService | same global request lock table and hash, then sorted locations/item, stock rows and legs |
| StorefrontOfferService | currency -> storefront -> owner item/offer fences as applicable; not initial import scope |

Critical correction to earlier comments: PG StockEligibility uses SHARE on location and item, not warehouse UPDATE; ensureZeroPosition uses ON CONFLICT DO NOTHING. Movement request namespace is tenant-qualified at ledger level, but physical lock rows are global 64 buckets (hash includes tenant and requestKey, SELECT bucket WHERE bucket only). Cross-tenant contention expected, not tenant data leak. Do not infer disjoint tenant implies disjoint lock acquisition.

P0 batch-composition blockers:
1. Opposite bucket sequence across files (A holds X then waits Y, B holds Y then waits X) can cycle even across tenants; sorting SKU alone insufficient. Same namespace transfer participates. Candidate owner-side bounded lock planning must consider all touched buckets and their order before conflicting owner writes; no importer direct lock-table SQL or blanket tenant serialization. Prove all other paths and actual deadlock handling; no claim of global DAG from this diagnostic.
2. Catalog-created item locks and unique SKU insert wait may interact with previously acquired bucket/stock locks across multi-row files. One-row positive/negative and revoke tests do not prove multi-row lock order. Need owner-supported preflight lock planning/transaction protocol with bounded timeouts, deterministic opposing row/stripe tests, concurrent manual writers, independent JVM and full-file rollback. No hidden partial commits.
3. Current-head category assignment: unique append protects competing same revision only; historical node assignment remains legal ordinary contract. Need explicit current-head owner fence shared by append and import assignment; do not weaken existing historical assignment or silently retarget.
4. Native admission: use real session callback for composition qualification; REQUIRES_NEW must be root boundary if chosen, not child of another supposedly atomic write TX. Confirm all owner transactions, canonical dimensions, rollback and lifecycle/version fences on actual PG. No cached VerifiedActor.

R0.2Q remains OPEN until exact-SHA 21-name Surefire and independent oracle execution, full applicable owner/gate evidence, and open design blockers resolved. No SELLER_EDIT_SECURITY_PASS or GATE-0 admission. Existing exact SHA manifest remains unchanged; dedicated 21-name workflow is strengthened, not a replacement for canonical qualification. No importer code, no new API, no production admission.

## 7. R1U-R0.3 — lock planning, Native session and numeric boundaries (2026-12-04)

Baseline fc30f944a757879a02b5bd671644d2acb12cdb82, prior dedicated run [47391186206](https://github.com/alimbetov/RM/actions/runs/47391186206) job 145244700576 was still queued during review. Status OWNER NUMERIC FIX SAVED / QUALIFICATION TESTS SAVED / EXECUTION PENDING. G0 HOLD unchanged; no import runtime, schema, API or generic coordinator.

R0.3F: schema source db.changelog-master.sql declares NUMERIC(19,4) for catalogue price, stock balance and ledger. Existing catalogue amount guard checked scale only; movement/transfer/stocktake used precision alone with scale <=4, which does not bound integer digits for negative scale (e.g. 1E+15) or 16+ integer digits. Storefront had int subtraction susceptible to extreme exponent overflow. Shared RmValidationRules.fitsNumeric19_4 now uses widened precision-minus-scale and existing maximum scale, no rounding, preserves sign/zero owner policies. Owner guards used at catalogue price, offer price, receipt/correction, transfer, stocktake count and aggregate destination balance. Existing DTO @Digits(15,4) contract maintained. Regression tests exercise max 999999999999999.9999, overflow, exponent, excess fractional precision, negative catalogue price, zero price and aggregate overflow. No actual execution yet.

R0.3A/B: characterize real opposite bucket schedule on two independent tenants, each two new DRAFT SKUs with category/price/receipt. Test requires actual PG SQLSTATE 40P01 on exactly one victim; independent eight-table footprint unchanged for victim; other transaction complete; ordered retry succeeds. Second test executes same ascending bucket order (3,49) for both tenants. This is deliberately a test of existing owner commands in a forced composition, not a production deadlock fix or approval of generic ascending bucket ordering. Multi-row batch must NOT be implemented by naïve loops. Request buckets are shared across tenants, movement/transfer and stocktake START request lock; stocktake POST locks its own header/lines then sorted item/stock and emits ledger rows with reserved internal keys, not ordinary movement bucket sequence. Owner-approved future design: inventory-owned bounded lock planning, consider tenant/account/scope, unique SKU and group anchors, all required global bucket IDs, then owner item/stock locks, with actual implicit FK, stocktake, manual transfer, reservation and canonical-fact edges. Sort distinct bucket IDs once, not SKU/file order; sorting alone is insufficient for global DAG. No direct importer SQL against owner locks, no blanket tenant serialization. Remains OPEN until actual concurrent tests plus owner protocol, full-file/stress and independent JVM proof.

R0.3C: characterization verifies ordinary assignment deliberately accepts immutable historical group node after append. Current-head import fence NOT implemented or passed. Candidate shared owner anchor for existing group (tenant,kind,code; e.g. immutable revision-1 node if lifecycle and completeness proof holds) acquired by both append and qualified current-head assignment before head check, re-read exact node/revision and retain through commit; first append needs existing uniqueness admission; multiple anchors deterministic order. No change to ordinary historical assignment. Needs separate owner review and both PostgreSQL race orders, no global lock or stale MAX query as proof.

R0.3D/E: new service-level real Native registration/proof/password login and session callback tests (not HTTP qualification): composition forced rollback then same legitimate command retry, actual ledger/fact, escaped actor denied; actual offboard -> rehire -> versioned acceptance increments same membership ID/version, no grants revived; explicit ordinary regrant needed before new composition. Fixture uses owner services for business writes, SQL/JPA only initial fixture and oracle. This establishes candidate membership incarnation behavior only for named transitions, NOT full persisted preview fence; account/role/scope and other writer inventory and concurrent proof still required.

R0.3Q: seven additional named tests, dedicated workflow strengthened from 21 to 28, no previous names removed, existing workflow path triggers updated. No runtime PASS until exact-SHA executed Surefire reports with zero required failures/errors/skips. Existing canonical evidence gates unchanged. Next: actual run and failure recovery, owner locking/current-head design review and exhaustive lifecycle fence proof. Do not claim G0/SELLER_EDIT_SECURITY_PASS, release or batch admission.

## 8. R1U-R0.3Q.6–7 — Owner fence implementation (2026-12-04)

Source 69c8f238632a140a7e078774a9e3a2c7dad9d574; prior run 47391884737 still queued before this increment, no actual evidence. Owner code saved, not qualified. User authorized continuation without intermediate GREEN. GATE-0 remains HOLD. No importer code, migration, HTTP route, new permission or production admission.

Catalog: revision-1 immutable node is existing stable anchor. Later append (expectedRevision>0) locks it FOR NO KEY UPDATE on PostgreSQL before reading head; first insert retains unique revision collision protocol and existing performance query budget. Current-only fence uses FOR SHARE on same anchor then separate head read at actual READ COMMITTED; exact stale node rejected by existing CAT_GROUP_STALE_REVISION. H2 uses UPDATE under existing workspace admission. Current-only APIs MANDATORY, caller must pre-fence complete sorted (kind,code) set before item writes; ordinary historical assign unchanged. No claim that a nested repeatable-read snapshot can see latest head. No in-transaction append of group already held as current fence by same composing caller. Existing parent revision semantics unchanged. Two real PostgreSQL tests require actual pg_blocking_pids and both race orders with independent assignment oracles.

Inventory: existing global 64 bucket hash centralized in internal InventoryRequestLocks, movement/transfer/stocktake START use identical algorithm, no key namespace or migration change. New internal AuthenticatedInventoryCommands.fenceReceiptRequests accepts 1..1000 distinct valid staff keys, one warehouse, strict service mode, existing receipt admission and assignment in owning writable transaction. Distinct physical buckets locked ascending before item writes. This is preparatory locking, not reusable authorization, not batch write API; each receive still performs owner checks. Trusted caller must supply complete list, perform no earlier conflicting owner writes, use exact keys and hold locks until commit; not a generic lock planner. Future importer must separately prove enforced RBAC and persisted lifecycle/intent fence, current categories, normalized unique SKU ordering and full plan completeness. Existing deliberately unprepared deadlock characterization remains required. New prepared opposite-order test and negative scope/transaction/key/permission test. 32 mandatory tests (all previous 28 retained), execution pending. Global bucket contention for large imports remains open; no 1000-row SLA or full lock DAG proof. Need mixed same-tenant manual receipt/transfer/stocktake/reservation, native session, populated PG and independent JVM qualification before R1A admission.

## 9. R1U-R0.3Q — Integrated Native owner acceptance (2026-12-04)

Source cdbd5cb45702b2961e2100e2e4cc13e8d91ad5e6. Prior Seller Edit run [47393645500](https://github.com/alimbetov/RM/actions/runs/47393645500) pending when inspected; no 32-name runtime evidence. Three additional mandatory tests in existing SellerNativeOwnerCompositionR0QualificationTest, 35 total, no prior test removed. No runtime code, schema, route, scope expansion or new gate.

- Same tenant / distinct real Native employees: prepared 2-SKU initial-create composition (receipt pre-fence, current-group pre-fence, assignCurrent, catalogue price, owner receipt) versus normal manual receipt, transfer, stocktake START, each in a separate forced collision round. Manual role has only explicit inventory grants and assigned warehouses. Capture actual pg_blocking_pids expected blocker; read independent item/event/price, stock, ledger, transfer, stocktake, canonical fact and dimension rows after commit. Manual stocktake POST subsequently validates unchanged book count; this is NOT concurrent POST evidence. Six imported-shaped new DRAFT products and one pre-existing fixture product, no workbook or importer. Test uses reverse request order within prepared composition; all new SKUs are distinct, no same-SKU concurrent-create proof.
- Both Native offboard race orders: prepared transaction commits before separation, retained immutable history and next mutation denied; separation first blocks Native account admission until committed, then prepared application denied, zero business writes incl canonical dimensions and no grants/active scopes. Existing sequential rehire test retained; no claim of persisted preview incarnation fence.
- Source confirms TenantAuthorization.permitted defaults CATALOG_WRITE, CATALOG_PRICE_MANAGE, INVENTORY_RECEIVE/ADJUST to false in unenforced mode; new preflight APIs cannot rely on membership-only fallback for these permissions. Native sessions retain account and workspace fences within same READ COMMITTED owning transaction. Tests capture backend PID in TransactionTemplate root, withActor/withActorAndAccounts REQUIRED join; no child REQUIRES_NEW and no escaped actor.
- Remaining before owner acceptance: real 35-name PG run, fix actual failures, same-SKU collision and reservation/stocktake POST concurrency (where applicable), full import size/latency and independent JVM crash/retry later under permitted importer gates. No assumption that two-row global bucket pre-fence proves arbitrary 1000-row lock graph. GATE-0 and SELLER_EDIT_SECURITY_PASS@SHA still HOLD. No claim of qualification based on source inventory alone.
