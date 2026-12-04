# RM-MVP-ONBOARD-01/R1 — XLSX-шаблоны и безопасные массовые редакции продавца

> **Актуализация согласованности IAM — R1.9 (2026-11-30).** [Единые правила и открытые решения, §17](RM-IAM-API-R1-NATIVE-AUTH-REFERENCE-CONTROLLERS.md#17-r19--междокументное-согласование-iam-2026-11-30). В §1–2 выражение owner/tenant-admin означает только действующего OWNER там, где существующая команда требует TENANT_RBAC_MANAGE; membership ADMIN не наследует owner-only право. Явные own-working-role grants допустимы через отдельную команду, не через XLSX. Native actor и OIDC actor допускаются только по явно квалифицированному режиму, не по переданному userId, полю роли или email. Для Native нет обязательного Keycloak; реальные Native auth/session/revocation, delivery и эксплуатационные gates обязательны; OIDC gates остаются обязательными для OIDC release. SERVICE_FUNCTIONAL_COMPLETE@SHA, SELLER_EDIT_SECURITY_PASS@SHA, enforced RBAC, warehouse scope, PII и запрет direct SQL import сохраняются без ослабления. Этот документ не добавляет IAM сущности, API или полномочия. Исторические статусы и результаты ниже сохраняются как evidence на исходных SHA; новый runtime/production допуск не предоставляется.


**Решение:** ТЗ принято к подготовке как **MVP Adoption / Data Onboarding**, не как дополнительная бизнес-подсистема RM.  
**Дата:** 2026-11-24. **Ветка:** `base_dev`. **Статус:** `SPEC APPROVED / IMPLEMENTATION STOP UNTIL SERVICE_FUNCTIONAL_COMPLETE@SHA`.  
**Предшествующее ТЗ:** `docs/spec/RM-MVP-SERVICE-FUNCTIONAL-CLOSURE-SIX-PACKAGES-R1.md` (W1–W6).  
**Владелец правил:** IAM (идентичность/роли), CATALOG (SKU), STOREFRONT (предложения/цены), INVENTORY (физические движения), CRM (контакты/PII).  
**Интерфейс текущего этапа:** только **Java service layer**, DTO, XLSX parser/renderer, PostgreSQL tests. REST/UI — отдельная работа G2.  
**Не входят:** собственная номенклатурная БД, direct SQL import, ETL-платформа, сторонние хранилища, массовая публикация без контроля, массовое удаление, автоматическое списание по Excel, новые CRM/IAM/SALES сущности, внешняя платёжная/FX логика.

## 0. Нормативное условие старта и завершения

**GATE-0 (обязателен до реализации):** на одной ревизии `base_dev` получен `SERVICE_FUNCTIONAL_COMPLETE@SHA` с W1–W6, восемью успешными группами CI, QA manifest, доказательствами 54 CORE-P0 и двух TASKS. При `HOLD` этот документ **не разблокирует разработку импорта и не меняет RC**.

**Главный принцип:** XLSX — только внешний формат последовательности существующих команд с уже подтверждённой авторизацией и доменными проверками. Никаких `repository.save`, `JdbcTemplate.update` или JPA `merge` из импортёра в `crm.cat_item`, `crm.store_offer`, `crm.inv_stock_balance`, `crm.customer`. **Прямые изменения базы из тестов — только подготовка/SQL oracle, не операция импорта.**

**Первое условие качества: прежде чем открывать Excel-загрузку, пройти в хвост и в гриву весь набор обычных редакций продавца через существующие сервисы.** Права/tenant/склад, цены, SKU и история должны работать одинаково как при индивидуальном изменении, так и при batch-загрузке. Если исходный сервис не проходит этот P0 gate — исправить **его точечный дефект** с тестом до подключения XLSX, а не обходить инвариант новым import API.

### Definition of Done

- `SELLER_EDIT_SECURITY_PASS@SHA`: все P0 одиночные изменения и отрицательные сценарии, tenant A/B, роли, revocation/concurrency и immutable history доказаны на PostgreSQL.
- `XLSX_TEMPLATE_PASS@SHA`: версии XLSX проверены, все строки преобразуются в точные команды, шаблоны доступны для скачивания/генерации в сервисном API без REST.
- `XLSX_IMPORT_PASS@SHA`: dry-run ничего не записывает; commit повторно проверяет права/версии; ledger и history сохраняются; точный retry не дублирует сущности/движения/цены.
- `ONBOARD_SERVICE_QUALIFIED@SHA`: оба предыдущих результата + полные позитивные/негативные PostgreSQL proof + same-SHA gate. Отдельный G2 может затем подключить HTTP/UI.
- **Production admission остаётся `HOLD`**, пока не пройдены live IAM/OIDC и эксплуатационная приёмка.

## 1. Разрешённая модель продавца, tenant и сотрудников

1. **Seller boundary = организация/tenant RM.** Товар, предложение, цены, склад, CRM и история всегда существуют в определённом tenant. `tenantId` выбирается только из серверного авторизованного контекста, который получен через IAM/membership; столбец из Excel никогда не становится источником tenantId. Даже когда сотрудник работает в двух tenant, импорт одного запуска привязан ровно к одному.
2. **Внутри tenant сотрудников делегирует owner/уполномоченный администратор через существующий `VerifiedTenantRoleCommands` / `TenantRoleService`**. Импортёр не создаёт «импорт-администратора» и не принимает `role`, `permissions`, `owner`, `actorId` или `userId` из XLSX. Он получает `VerifiedActor` от доверенной границы приложения.
3. **Проверка прав на каждой доменной операции**, а не только при загрузке файла или генерации preview. Решение о предварительном допуске не является долгосрочным capability. Смена роли, membership, account status, tenant status, warehouse assignment, price/offer version после preview должна приводить к отказу при commit.
4. **Связь со складом:** сотрудник, который фактически делает `INVENTORY.receive/correct`, должен иметь соответствующий `DomainPermission` и разрешённый `WarehouseStaffScopeService.requireAssigned` на *фактическом* warehouse. Не допускается отсутствие назначения, чужой warehouse, paused/closed location или подмена `locationId` посредством XLSX. Если текущий обычный inventory receive не проверяет assignment, это **P0 для seller-edit gate**: добавить/квалифицировать узкий mandatory enforcement в допустимой MVP-конфигурации до импорта.
5. **Дополнительный storefront внутри tenant:** `storefrontId`/`offerId` выбираются и сверяются в tenant. Общие tenant grants **не равны** праву на запись в чужой tenant; если в будущем появится storefront-granularity delegation, изменение требуется оформить отдельным решением. Здесь новый storefront ACL не изобретается.
6. **Cross-tenant отрицательный oracle:** tenant A и tenant B могут иметь одинаковые `SKU`, названия, цену, город/KATO и названия складов; это не объединяет их id. Доступ по `itemId/offerId/locationId` другого tenant запрещён, даже если значения документа идентичны.
7. **Обязательный enforced RBAC:** до любого seller-edit apply или XLSX-import значение `public.iam_tenant_rbac_config.enforced` выбранного tenant должно быть `TRUE`; fallback membership roles недостаточен для допуска импорта. Если RBAC не включён, операции import/preview-to-apply завершаются `TENANT_RBAC_NOT_ENFORCED`, без записи. Owner сначала настраивает сотрудникам функциональные разрешения через существующий `VerifiedTenantRoleCommands.enable`; право `TENANT_RBAC_MANAGE` само по себе не разрешает импорт цен или склада.
8. **PII:** для контактов/клиентов `CRM_WRITE` не подразумевает `CRM_PII_READ`; все чтения, duplicate decisions, preview и error reports не должны показывать email/телефон сотруднику без соответствующего права. CRM импорт отложен до выполнения отдельного privacy gate.

## 2. Ролевой контракт — только существующие IAM permissions

| Роль сотрудника в пользовательской документации | Существующие точные permissions (выдаются явно владельцем tenant) | Разрешено | Запрещено |
|---|---|---|---|
| Owner/tenant-admin | `TENANT_RBAC_MANAGE` для делегирования; доменные grants проверять отдельно | назначать/отзывать роли и warehouse assignments | считать управление ролями безусловным правом изменять stock/price |
| Catalog editor | `CATALOG_WRITE`; отдельно `CATALOG_PRICE_MANAGE`; при публикации `CATALOG_PUBLISH` | новые draft SKU, допустимые редактирования/переводы, отдельные price revisions | изменять чужой tenant; писать цены без `CATALOG_PRICE_MANAGE`; auto-publish |
| Seller storefront editor | `STOREFRONT_OFFER_MANAGE` и отдельно `STOREFRONT_OFFER_PUBLISH` | редактировать предложение и цену, публиковать только с publish grant | использовать право на редактирование для публикации |
| Warehouse employee | `INVENTORY_RECEIVE` для прихода, `INVENTORY_ADJUST` только для разрешённой коррекции + точное active warehouse assignment | отразить документированный физический приход; корректировки при отдельном праве | менять баланс напрямую; списывать/переносить на другой warehouse |
| CRM employee (P1) | `CRM_WRITE`; `CRM_READ`; `CRM_PII_READ` только для разрешённого просмотра | CRM operations по действующим consent и tenant policy | массовое копирование чужого клиента, раскрытие PII в preview |
| Read-only / employee without grant | соответствующие `*_READ` | только разрешённые read-only данные/экспорт | любая команда изменения, включая `dryRun→commit` |

**Нормативные сервисы по текущему коду:**
- `CatalogItemService.createDraft/updateModelCode/upsertTranslation/addPriceRevision/publish/archive` (в каждом методе своя проверка permission и `rowVersion`); изменение `sku` опубликованного товара отдельным сервисным контрактом **не поддерживается** — импорт его отклоняет.
- `StorefrontOfferService.createDraft/updatePrice/publish/pause/hide`, `priceHistory`; публикация отдельно от price update.
- `AuthenticatedInventoryCommands.receive/correct` и `WarehouseStaffScopeService`; stock ledger — источник истины, а не значения колонок «остаток после» в шаблоне.
- `VerifiedTenantRoleCommands` / `TenantAuthorization.requireForCommand`; никогда не оборачивать эти вызовы `SYSTEM`-actor ради скорости импорта.

Реализация должна сперва проверить, что требуемые permission/warehouse checks действительно применяются внутри существующего owner service. **Если нет, это red-test + минимальный исправляющий patch; не расширять enum ролей ради XLSX.**

## 3. Обязательный gate до импорта — SELLER-EDIT-R0

**Релиз Excel запрещён, пока не выполнена полноценная матрица ручных сервисных редакций.** Требуется 3 уровня: допуск (IAM), фактическая доменная операция (CATALOG/STOREFRONT/INVENTORY) и доказательство результата (SQL oracle, audit, version, ledger).

### R0.A — каталог и предложения

- Создание draft товара; повторный SKU в том же tenant → контроль существующего источника, no duplicates; тот же SKU в tenant B разрешён.
- Изменение модели, наименования/перевода, цены каталога; проверка `expectedVersion`, immutable price history, повтор с устаревшей ревизией → fail closed.
- Публикация только отдельной командой `CATALOG_PUBLISH`. Seller editor только с `CATALOG_WRITE` не публикует.
- Создание и редакция seller offer, `StorefrontOfferService.updatePrice`, публикация только с `STOREFRONT_OFFER_PUBLISH`; accepted SALES order/quote сохраняет *старую согласованную* цену и не пересчитывается при последующем изменении.
- Скрытие/пауза предложения и storefront: нельзя выдавать новому покупателю ошибочную текущую цену или реанимировать старый QR.
- Два сотрудника одновременно правят тот же price/offer `rowVersion`: ровно одна revision; второй получает conflict, без двойного audit/event.

### R0.B — tenant и сотрудники

- 2 tenant A/B, по два склада и две витрины; один сотрудник tenant A, второй tenant B, третий состоит в обоих с **разными** permissions.
- Точное совпадение SKU, имени, цены и адреса склада в двух tenant не даёт связи между записями; все mass read/edit результаты помечены серверным tenant, и в БД нет tenant-cross FK.
- Отзыв domain permission, role, account, membership **до commit**: 0 записей; отзыв **после зафиксированного commit**: прежнее корректное изменение сохраняется, следующая команда отвергается.
- Злоумышленное значение `tenantId`, `warehouseId`, `offerId`, `actorId`, `roleCode` в workbook/malformed DTO не меняет серверный security context; opaque foreign IDs fail closed без раскрытия существования объекта.
- Warehouse сотрудник с одним назначенным складом не изменяет другой; revoke assignment × receive/correct одновременно в обоих порядках сериализуются.

### R0.C — INVENTORY

- Приход через сервис создаёт **один** stock movement и версионирует позицию; exact retry не создаёт второй приход.
- Коррекция отличима от начального прихода и требует отдельного права; Excel-значение «остаток 100» **никогда** не интерпретируется как инкремент `+100` без явного режима/основания.
- Нельзя сделать отрицательный sellable, обнулить чужой резерв, подменить источник движения, списать ранее выданное или дважды провести одинаковый исходный документ.
- Получение/корректировка против stocktake, location deactivation, assignment revoke и inventory reconciliation → проверенные PostgreSQL commit orders, no deadlock, one immutable ledger.
- Ограничение одного физического склада на заказ остается; загрузка не создаёт `SALES`-заказы и не резервирует товары.

**Выход R0:** `SELLER_EDIT_SECURITY_PASS@SHA` только при полном наборе P0 PostgreSQL тестов с 0 skips, независимыми `SELECT`-oracles, оценкой lock ordering и подтверждённой неизменностью исторических order/price snapshots.

## 4. Версии XLSX шаблонов и границы данных

**R1 scope, в этом порядке:**

| Код | Шаблон XLSX | Минимальные столбцы | Действие |
|---|---|---|---|
| `RM-CAT-XLSX-01` | Номенклатура | `sku`, `kind=PRODUCT`, `sourceLocale`, `title`, `modelCode?`, `operation=CREATE/UPDATE`, `expectedVersion?` | `CatalogItemService`; только draft/edit |
| `RM-PRICE-XLSX-01` | Каталожные цены | `sku`, `unitPrice`, `currency=KZT`, `effectiveAt`, `expectedVersion`, `operation=ADD_REVISION` | `CatalogItemService.addPriceRevision` |
| `RM-OFFER-XLSX-01` | Предложения продавца | `sku`, `storefrontCode` (разрешённый в tenant), `title`, `unitPrice`, `currency=KZT`, `operation=CREATE_DRAFT/UPDATE_PRICE`, `expectedVersion?` | `StorefrontOfferService`; без silent publish |
| `RM-STOCK-XLSX-01` | Начальные поступления склада | `sku`, `warehouseCode`, `quantityDelta` (>0), `businessDocumentRef`, `operation=RECEIVE` | `AuthenticatedInventoryCommands.receive` |

`RM-CRM-XLSX-01`: компании/контакты **P1 после** отдельного PII/consent/duplicate privacy gate; не обязательный критерий первого XLSX релиза. Для первого пакета не включать импорт IAM пользователей, employee membership или roles через Excel — сотрудников создает/делегирует только штатный IAM.

**Общие правила шаблонов:**
- Название файла произвольное, содержимое `.xlsx` с листом `RM_DATA` и машинно-читаемой версией `templateId/templateVersion=1` в отдельно закреплённой metadata области/листе. Нельзя полагаться на русский заголовок как на schema version.
- Пользовательские подписи `ru/kk/en` допустимы; машинные ключи столбцов, перечисления и форматы чисел/дат неизменны. Отдельный лист с примерами и справочником допустимых значений; никакого макроса/VBA.
- Предпочитать точный `sku` + серверный tenant; для правки существующего товара/предложения — искать канонический `id` **внутри tenant**, использовать обязательный `expectedVersion`. Не подменять ID названием/совпадением локализованного наименования.
- Для цены KZT зафиксировать поддерживаемую БД шкалу `BigDecimal` и точность без `double`; запрещены неявная конвертация FX, отрицательная цена, округление без ошибки и валюты кроме KZT.
- Исторические цены, одобренные quotes, order line snapshots не переписывать; операции `UPDATE` требуют explicit user acknowledgement.
- Для stock `warehouseCode` должен однозначно разрешаться в один active `org_location` текущего tenant, иначе ошибка строки. Business document reference становится частью `requestKey`-identity; табличная «остаток на дату» не является инструкцией прямого UPDATE.
- Установить начальные ресурсоограничения: **до 5 MiB, 1000 data rows на файл, до 50 колонок, 1 рабочий лист + metadata/examples**. Это проектные максимумы, уточняемые тестом; превышение → отказ до side effects.

## 5. Публичный контракт сервисного import adapter (не REST)

Рекомендуемый минимальный интерфейс `SellerSpreadsheetImportService` и `SellerSpreadsheetTemplateService`:

`Template exportTemplate(VerifiedActor actor, UUID selectedTenant, TemplateId id, Locale locale)`  
`ImportPreview validate(VerifiedActor actor, UUID selectedTenant, TemplateId id, byte[] xlsx)`  
`ImportResult apply(VerifiedActor actor, UUID selectedTenant, ImportPreviewToken previewToken, String requestKey)`

Это **концептуальные сигнатуры**, их можно конкретизировать при реализации. `selectedTenant` всегда авторизуется через IAM tenant membership; при передаче из будущего UI он должен совпасть с доверенным selected-tenant context. `previewToken` — непрозрачный, ограниченный по времени идентификатор **проверенных данных и security context**, а не разрешение на запись.

**Двухфазный процесс:**

1. **Parse:** защитить XLSX-загрузку от zip bombs, огромных shared strings/rows, external links, embedded formulas/macros; обрабатывать как данные, **не вычислять формулы** и не раскрывать содержимое наружу. UTF-8/unicode safety. POI — только если его версия уже входит в подтверждённый dependency baseline; если нет, явно квалифицировать новую зависимость и её ресурсные лимиты.
2. **Validate/dry-run:** прочесть **все** строки, нормализовать SKU/currency/date/quantity, проверить tenant и employee grants, warehouse scope, business invariants, duplicate SKU и повторные строки внутри workbook. **Ноль бизнес-записей**, включая no staging в CRM/CATALOG/INVENTORY. Выдать `rowNo,field,code,severity` и сводку `CREATE/UPDATE/REJECT/UNCHANGED`.
3. **Preview snapshot:** связать `tenantId,actorId,templateId,templateVersion,fileSha256,rowSetDigest,operation,expectedVersions,sourceWarehouse`. Предусмотреть краткий TTL и защищённый от replay binding; хранение в рамках синхронного сервиса до реализации persistent asynchronous batch. Не делать из `previewToken` автономный bearer для чужого аккаунта.
4. **Apply:** проверять IAM account/membership/grants и warehouse assignment **заново внутри пишущих транзакций**, затем SKU/offer/price versions и KZT policy; сортировать locks по каноническим `tenant→catalog item→offer→warehouse` с учетом реального DAG отдельных сервисов. **Не** создавать внешнюю транзакцию, которая противоречит текущему lock order. Явно согласовать packet granularity с уже принятыми сервисными методами.
5. **Idempotency:** повтор `requestKey` + тот же `tenantId/actorId/fileSha256/templateId/operation` возвращает подтверждённые результаты без повторных price revisions/receipts/stock movements. Другой payload/actor/tenant с тем же ключом → deny/conflict. Если текущие сервисы не обеспечивают такую атомарность на уровне batch, допустим **только минимальный технический receipt/idempotency registry** (additive Liquibase, tenant qualified, без дублирования товаров/остатков), после отдельного PostgreSQL crash/retry доказательства. Не утверждать «идемпотентно», полагаясь только на совпадение SKU.
6. **Partial success policy:** для первого выпуска **all-or-nothing для одного файла** по бизнес-операциям; если один commit fails/revoke/version conflict, весь файл rollback. Если существующие сервисы используют независимые транзакции или `REQUIRES_NEW`, сперва доказать атомарность; если невозможно — отказаться от batch apply, ограничиться 1-row commit с отдельным явным подтверждением, **не обещать ложно общий rollback**.
7. **Result/audit:** результат ограничен tenant и actor visibility: input row number, операция, публичный/внутренний ID в разрешённом контексте, status, count, diagnostic code, `committedAt`, receipt reference. Не писать raw email/телефоны/секреты в файл ошибок или логи; не показывать названия чужих объектов в отказах.
8. **Export:** только разрешённые записи текущего tenant/employee; экспортировать действующий `rowVersion`, SKU и предложение для последующего редактирования, защищая spreadsheet injection (любая пользовательская строка начинающаяся с `=,+,-,@` — escaped to literal text), сохранять шаблон и локаль. Export не делает read bypass `CATALOG_READ`/STOREFRONT/PII.

## 6. Приёмочная матрица безопасности — R0 и R1

Минимальная P0 matrix для PostgreSQL, без `@Disabled` и `Assumptions` в обязательных случаях:

| ID | Атака/сценарий | Обязательное доказательство |
|---|---|---|
| `SEC-01` | tenant A employee импортирует `sku`/`offerId` tenant B | deny, B rowVersion и history не меняются |
| `SEC-02` | A/B содержат одинаковые SKU, price, warehouse names | только A меняется; B hash/ledger untouched |
| `SEC-03` | Сотрудник состоит в A и B, но имеет разные grants | выбор A/B не повышает разрешения |
| `SEC-04` | Только `CATALOG_WRITE` пытается импортировать price | deny без price revision |
| `SEC-05` | Только `STOREFRONT_OFFER_MANAGE` пытается publish | deny без state transition |
| `SEC-06` | Read-only employee вызывает `apply` | deny; даже успешный preview не даёт права записи |
| `SEC-07` | Owner `TENANT_RBAC_MANAGE` без необходимого domain grant | запрещённое изменение не выполняется |
| `SEC-08` | Складский сотрудник без assignment/с чужим warehouse | deny, onHand/reserved/ledger unchanged |
| `SEC-09` | Сотруднику отзывают роль после dry-run, до apply | no writes |
| `SEC-10` | `apply` гоняется с role/account/membership/warehouse revoke, оба commit orders | согласованная сериализация, no stale authorization |
| `SEC-11` | Два сотрудника одновременно меняют одну цену с одинаковым expectedVersion | одна новая revision, второй conflict |
| `SEC-12` | Продавец правит цену во время подтверждения QR/торга | неизменность accepted quote и order snapshot |
| `SEC-13` | Изменение цены/offer в tenant A не влияет на чужой опубликованный QR | B snapshots unchanged |
| `SEC-14` | У одного SKU две разные строки price в workbook | детерминированный conflict до записи |
| `SEC-15` | Один requestKey повторяется после timeout/lost response | zero duplicate SKU/revisions/movements |
| `SEC-16` | Тот же requestKey с другим fileSha256, actor или tenant | deny, no information leakage |
| `SEC-17` | Новый fileSha256 с устаревшим price/catalog version | stale conflict, no writes |
| `SEC-18` | Отрицательные qty, запрещённые KZT/FX, неверные KATO/warehouse | fail closed, full rollback |
| `SEC-19` | Файл имеет external links, formula injection, zip bomb, macros/invalid type | отказ до бизнес-записей |
| `SEC-20` | Customer/PII в Excel без CRM permissions | denied preview/export и no log PII |
| `SEC-21` | Второй склад закрывается между preview и import receipt | no wrong-location posting |
| `SEC-22` | Batch transaction падает после середины (exception/crash) | no orphan draft/offer/price/stock movement |
| `SEC-23` | Повторный import при изменённом KZT tenant policy | re-admission и fail-closed |
| `SEC-24` | Экспорт содержит строку `=HYPERLINK(...)`, затем повторный импорт | Excel воспринимает строку как текст; no formula execution |

**Тесты реального пользовательского поведения редактора (не только парсера):**
- `EDIT-01` сотрудник создаёт draft SKU → меняет описание → price revision → публикует под отдельным grant; SQL state/history соответствует каждому шагу.
- `EDIT-02` seller изменяет offer price, у существующего заказа остаётся старая agreed price; новый verified checkout должен подтвердить новую цену.
- `EDIT-03` warehouse employee выполняет физический приход, второй сотрудник с read-only не может исправить остаток.
- `EDIT-04` один seller редактирует 1000 допустимых строк, один ошибочный SKU → корректный запрет всего apply, без half-import.
- `EDIT-05` при редактировании одного товара разными сотрудниками replay и CAS гарантируют единственную победившую ревизию.
- `EDIT-06` экспорт → изменение разрешённых колонок → dry-run → apply → повторный экспорт: содержимое и history согласованы, identity/tenant неизменны.

**Требование по доказательствам:** каждая строка `SEC/EDIT` должна иметь исполняемый JUnit method, независимый SQL oracle, exact SHA, Surefire XML, 0 skipped; переиспользование уже работающих тестов допускается только при точном совпадении утверждаемого инварианта. Не увеличивать счётчик тестов ради вида.

## 7. Исполнимая очередь и stop rules

| Порядок | Ticket | Выходной результат | Gate |
|---|---|---|---|
| 0 | `ONBOARD-G0` | W6 завершён по существующему ТЗ, backend зафиксирован | `SERVICE_FUNCTIONAL_COMPLETE@SHA` |
| 1 | `ONBOARD-R0` | Security/tenant/RBAC/warehouse + seller-edit concurrency proof **без XLSX** | `SELLER_EDIT_SECURITY_PASS` |
| 2 | `ONBOARD-R1A` | Генерация 3–4 версионированных шаблонов, строгий parser и DTO validation | `TEMPLATE_PASS` |
| 3 | `ONBOARD-R1B` | Dry-run, preview, CAS, repeat admission, tenant-owned diagnostics | `PREVIEW_PASS` |
| 4 | `ONBOARD-R1C` | Коммит через действующие сервисы, receipt/retry/rollback/ledger proof | `IMPORT_PASS` |
| 5 | `ONBOARD-R1D` | Security matrix + 1000-row stress + populated PostgreSQL + exact-SHA | `ONBOARD_SERVICE_QUALIFIED` |
| позже | `ONBOARD-R2` | CRM customers/contacts после privacy/consent gate, API/UI в отдельном G2 | `POST INITIAL XLSX MVP` |

**Стоп-условия без обсуждения:** затронуты чужой tenant, неверный warehouse, privilege escalation, двойная price revision/stock movement, повреждение accepted price/order, утечка PII, игнорирование role revocation, full-rollback promise без доказательства, пропущенный обязательный PostgreSQL test. Любой случай → `HOLD` и исправление минимального owner-contract; не «временно открыть импорт».

## 8. Архитектурные решения, которые не пересматриваем

- **Не** создавать новый универсальный источник истины или общую `ImportEntity` бизнес-домена.
- **Не** вводить `IMPORT_ALL` permission. Использовать точный пересекающийся набор существующих `DomainPermission` для каждой строки/операции; прямое право сотрудника может быть меньше, чем у другого в том же tenant.
- **Не** запускать full import с системной/администраторской identity вместо employee `VerifiedActor`.
- **Не** добавлять REST/UI и отдельную очередь в этом ТЗ; разработка будущего транспорта не должна ослабить ролевой контракт.
- **Не** менять структуру заказа, negotiated quote, pickup/return, ledger, PII/consent или валютную политику.
- **Не** принимать XLSX layout за разрешение сделать операцию, которой нет в текущем сервисе. Такую колонку/действие отклонять.
- **Не** считать документ утверждением фактического `ONBOARD_SERVICE_QUALIFIED`; статусы меняются только после исполняемых CI и артефактов.

**Итоговое решение архитектора:** функциональный RM MVP закрывается прежним W6; после этого отдельный ограниченный seller-onboarding extension начинается **с жёсткой проверки существующих редакций продавца и tenant employee RBAC**, и только затем подключает XLSX-шаблоны, dry-run и commit через существующие DTO и сервисные команды.


## 9. ONBOARD-R1U — единый пользовательский XLSX для первоначального наполнения

**Дата:** 2026-12-04. **Запрос владельца:** удобная скачиваемая форма товаров с ценами и количеством, загрузка с предварительной валидацией и контролем. **Source review:** `48258131cad0cf146387078e9138630a3ba56a2b`. **Статус:** UX/SERVICE DESIGN ALIGNMENT; IMPLEMENTATION HOLD UNTIL GATE-0 + R0. Это уточнение интерфейса ранее запланированного onboarding extension, не новый домен, не новый BSR denominator и не снятие Freeze. §0–8, SEC/EDIT, G2 и production gates остаются обязательными. Четыре прежних формата остаются техническими контрактами; объединённый workbook компилируется в согласованный план существующих команд, а не в четыре независимых незаметных commit.

### 9.1. Пользовательский процесс

Один мастер: выбрать предприятие (из доверенного IAM context), один активный назначенный склад для поступления, режим и назначение цены → скачать XLSX со справочниками и инструкцией → заполнить → загрузить → получить построчный preview → исправить ошибки и повторно проверить → явно подтвердить → получить сохранённый итог с идентификатором receipt. Данные не изменяются при проверке или скачивании. Не требовать от пользователя UUID, requestKey, rowVersion вручную. История результата доступна только после повторной авторизации; потеря ответа не означает неуспешный commit.

Режимы:
- INITIAL_CREATE (первый срез): новые PRODUCT SKU + необязательная каталожная цена KZT + необязательное начальное **поступление** на один выбранный склад. Для существующего SKU — ошибка, не неявный upsert. Строгое admission для receipt, проверка допустимого состояния товара; если owner contract требует публикации, не обходить его: отдельное штатное подтверждение публикации и отдельная явная операция поступления либо HOLD объединённого apply. Никакой ложной атомарности между этапами.
- CATALOG_EDIT: экспорт существующих разрешённых draft items с pinned identity/version; только разрешённые текущим owner service изменения. SKU неизменяем; архивный или недопустимый lifecycle отклоняется.
- PRICE_UPDATE: явная цель CATALOG_PRICE либо OFFER_PRICE, не смешивать цены, не подменять историю; effectiveAt для каталога выбирается явно и фиксируется на preview, не пересчитывается при replay.
- STOCK_RECEIVE: только положительный прирост через receipt, документ поставки/начального поступления обязателен для identity; повторный бизнес-документ в том же warehouse не становится новым приходом лишь из-за нового файла/requestKey. Правило уникальности документа/строки и допустимость исправлений требуют квалификации; при отсутствии устойчивого ключа — HOLD, не best effort.
- Для первого среза не включать stocktake/correction, отрицательные количества, смену склада из строки, автоматическое создание групп, услуги, массовое удаление, FX_AUTO, генерацию QR, массовую публикацию, CRM или IAM import. Поздние режимы не обязательны для допуска INITIAL_CREATE и по-прежнему ограничены §4–8.

### 9.2. Единый workbook (candidate RM-PRODUCT-XLSX-01 v1)

Один рабочий лист RM_DATA, служебная metadata (templateId/version, locale, mode, server-issued template context; не доверять скрытым ячейкам), справочники/инструкция как непишущие листы. Заголовки ru/kk/en, стабильные machine keys; SKU и коды как TEXT (leading zeros сохранены). Шаблон содержит примеры на отдельном листе, подсветку обязательных полей, выпадающие списки из доступных пользователю текущих групп PRODUCT, пояснение KZT и количества. Excel validation — подсказка, не security boundary. Максимум 5 MiB, 1000 data rows, 50 колонок по §4; дополнительные ограничения распакованных данных и нагрузки проверяются в R1A/R1D. Не вычислять формулы; отклонять macros/external links/формулы в data cells и не доверять cached formula values. Safe literal text при экспорте и в файле ошибок.

| Machine key | Подпись | Семантика INITIAL_CREATE |
|---|---|---|
| sku | Артикул* | Точный tenant-scoped SKU, нормализация только по owner contract, duplicate detection после нормализации |
| title | Наименование* | sourceName, locale выбирается в мастере из поддерживаемых значений |
| modelCode | Модель | Необязательно, только допустимый owner format |
| groupCode | Категория | Необязательно, существующий текущий PRODUCT group; pinned node/revision; никакого implicit create |
| unitPrice | Цена, ₸ | Необязательно, KZT catalog price revision; blank = нет команды, numeric 0 только если owner service допускает; не подменять валютную политику |
| quantityDelta | Начальное поступление | Необязательно, blank/0 = нет команды, >0 = RECEIPT; отрицательное, нечисловое или недопустимая точность = ошибка |

Склад, businessDocumentRef (если есть приход), locale, price target, effectiveAt и mode задаются один раз в мастере и фиксируются в preview. Поле универсальной единицы измерения не вводится: текущий CatalogItemService.createDraft не принимает UOM, а Storefront commercial context unitCode/taxBasis — отдельная owner-approved операция, не справочник складских единиц. Количество трактуется в существующей учётной единице SKU без конвертации. При необходимости UOM требуется отдельный согласованный owner contract; не обещать его через XLSX.

В PRICE_UPDATE цена предложения и каталожная цена показываются отдельно, целевой offer/версия связываются сервером; при неоднозначном offer — ошибка, а не выбор первого. При экспорте для редактирования служебная identity/version связывается с tenant/actor и проверяется сервером, скрытый лист не является доверенным CAS токеном. Пропущенная ячейка не стирает данные. Неизвестные колонки/режимы/версии отклоняются.

### 9.3. Согласование с существующими owner services (reviewed source)

| Операция | Существующий контракт | Правило |
|---|---|---|
| Создание SKU | CatalogItemService.createDraft(actor,tenant,sku,PRODUCT,locale,title,modelCode) | CATALOG_WRITE; не принимать actor/tenant из Excel |
| Категория | CatalogGroupService.search/getNode/assign(actor,tenant,item,group,expectedRevision) | текущий PRODUCT group, соответствующий grant, CAS assignment; не создавать справочник молча |
| Каталожная цена | CatalogItemService.addPriceRevision(actor,tenant,item,amount,currency,validFrom,expectedVersion) | CATALOG_PRICE_MANAGE; точный BigDecimal, scale <=4 и действующие owner/DB limits, KZT для среза; immutable price history |
| Поступление | AuthenticatedInventoryCommands.receive(actor,tenant,location,item,key,qty) | INVENTORY_RECEIVE + active warehouse scope, strict service mode обязателен; InventoryAuthorizedCommandService проверяет assignment в strict mode; qty >0, precision <=19, scale <=4; immutable movement; не direct balance update |
| Цена предложения (поздний режим) | StorefrontOfferService.createDraft/updatePrice | STOREFRONT_OFFER_MANAGE, KZT admission, версия offer, существующий storefront/owner scope |
| Публикация | CatalogItemService.publish / StorefrontOfferService.publish | отдельная явная команда с CATALOG_PUBLISH / STOREFRONT_OFFER_PUBLISH, не side effect import; effective price prerequisite сохраняется |

Применить все существующие ограничения, включая enforced tenant RBAC, Native/OIDC admission соответствующего режима, current membership/session/grant, warehouse assignments. Не создавать import-role и не использовать SYSTEM actor. Состояния DRAFT/PUBLISHED/ARCHIVED сохраняют прежнюю семантику; результат сообщает, что создано, что требует публикации и что фактически поступило на склад. Продажа/QR разрешены только по прежним контрактам. Каталожная цена сама по себе не создаёт предложение на витрине. Приход не является финансовой оценкой, покупной ценой или COGS.

### 9.4. Preview, commit, ошибки и надёжность

Preview показывает число строк, CREATE/UPDATE/UNCHANGED/REJECT, отдельно количество товарных карточек, price revisions и receipts; для каждого SKU — план операций, старое/новое разрешённое значение, rowNo/field/code/severity/message. Ошибки блокируют весь apply, предупреждения требуют явного подтверждения. Скачать файл ошибок с исходными разрешёнными строками + диагностикой, без чужих данных; исправленный файл проходит полный новый preview. Не допускать тихого частичного применения. Пустые строки вне данных игнорируются; неполностью заполненные строки валидируются. Проверка server-side повторяет owner invariants и не делает бизнес-записей.

Preview связывает immutable normalized plan и исходный file hash с actor/tenant, warehouse, mode, source document, effectiveAt, versions, templateId/version и TTL; повторное admission при apply обязательно. Реализация хранения preview и receipt остаётся техническим решением R1B/C в пределах §5 (минимальное durable хранение для cross-node/restart только после доказательства необходимости и review; не новая ETL-платформа). Result replay не обходит свежую авторизацию. Отдельные детерминированные keys для stock movements выводятся из стабильной business-document/row identity, а не номера строки или хеша файла в одиночку. Изменённые данные с прежним identity конфликтуют; не допускается повторное создание price revision/receipt при потерянном ответе.

Рассмотреть фактический lock DAG до композиции: Catalog archive отмечает location→item→stock, Inventory scope/receipt и Storefront currency→storefront→item имеют свои fences. Нельзя заключать произвольный вызов всех сервисов в одну TX на основе только @Transactional. До допуска whole-file apply подтвердить реальный join, lock order, lock timeout, rollback последних строк и отсутствие independently committed effects. Если доказать all-or-nothing невозможно, соблюдать §5: HOLD batch apply или явно согласованный one-row mode; не ослаблять критерий. 1000 строк — верхний лимит файла, не обещание throughput/transaction duration. Никаких новых очередей, Redis/RabbitMQ или direct SQL writes в owner tables.

### 9.5. Приёмка и этапы (дополняет §6–7, не заменяет)

- R0/G0: действующие FAS и seller edit gate, проверить разрешённость draft receipt и точные owner contracts. FAS не получает новый scope до G0. Только исправления подтверждённых текущих дефектов.
- R1A: unified template + parser, ru/kk/en, leading-zero SKU, Excel numeric precision/locale, blank vs zero, version, malicious XLSX/size limits, dynamic scoped dictionary.
- R1B: preview no-effect (independent PostgreSQL fingerprints), все ошибки последней строки, duplicate normalized SKU, foreign group/warehouse, pinned values, stale preview/revoke/expiry.
- R1C: owner command composition, initial create/price/receipt, explicit publication boundary; transaction/lock review, one receipt and exact retry; same source document under new key, changed payload, concurrent SKU/price/receipt, crash before/after commit and independent JVM retry.
- R1D: 1000 rows/last-row invalid, populated PostgreSQL, both revoke orders, archived item/closed warehouse, price change vs accepted order/QR, independent catalog/price/stock ledger/event oracles; mandatory SEC/EDIT applicable, exact SHA and zero required skips. Reuse evidence only for same invariant.
- G2: after ONBOARD_SERVICE_QUALIFIED and existing transport gates, thin native REST + OpenAPI (template, validate/preview, apply, result/error export), stable RFC 9457 errors, no-store, bounded uploads, CSRF/session, current authorization; one wizard, no generic spreadsheet editor. No HTTP path is approved by this design alone.

**Exit:** user can import a valid product workbook through the qualified workflow without manual per-item data entry, understands rejected rows and actual receipt/publication state; invalid workbook has zero business effects; duplicate/unauthorized/stale commands do not change data. All existing FAS, G0/R0, exact-SHA, security and production policies unchanged. No code, migrations, dependency, route, CI gate or AUDITED status changed in this design increment.

### 9.6. Детализированное ТЗ для реализации

[RM-MVP-ONBOARD-R1U/R1 — Unified Product XLSX](RM-MVP-ONBOARD-R1U-UNIFIED-PRODUCT-XLSX-R1.md) — versioned workbook, mode semantics, DTO/diagnostics, preview/receipt and document identity, transaction DAG, security, G2 candidate API, acceptance U01–U24 and open design decisions. Это подчинённая детализация §9, не новый управляющий реестр и не снятие G0/R0/FAS/production HOLD. Source review подтвердил StockEligibility: неархивный PRODUCT (включая DRAFT) допускает receipt; reservation требует PUBLISHED. Композитная атомарность ещё не доказана. Остальные исходные четыре режима и SEC/EDIT не отменены.

### 9.7. Final implementation baseline

Детализация R1U §19 фиксирует единый baseline для реализации: durable PostgreSQL validation/plan fence, серверный requestKey для одного READY intent, атомарные receipt/document claim, cancel/apply serialization, уточнённые DTO и очередность R0–G2. [R1U §19](RM-MVP-ONBOARD-R1U-UNIFIED-PRODUCT-XLSX-R1.md#19-onboard-r1u-final--implementation-baseline-and-closure-of-design-ambiguity). Это решение не меняет §0/§5 и не разблокирует импорт: GATE-0, SELLER_EDIT_SECURITY_PASS и действующие FAS/production gates сохраняются. До owner review и PostgreSQL proof не утверждать физическую схему, lock DAG или batch PASS. Восстановление после commit остаётся вне первого среза; только штатные owner операции.
