# RM-MVP-ONBOARD-R1U/R1 — Unified Product XLSX: функциональное и техническое задание

Дата: 2026-12-04. Ветка: base_dev. Source baseline: 2163e0094bd07cada80187026ac11f6f4d434f5c. Статус: SPEC SAVED / DESIGN REVIEW REQUIRED / IMPLEMENTATION HOLD. Запрос владельца: один удобный выгружаемый Excel-шаблон для товаров, цен и количества, с контролируемой загрузкой. Это детализация §9 [действующего ONBOARD-01](RM-MVP-ONBOARD-01-XLSX-SELLER-EDITS-TENANT-RBAC-R1.md), не второй управляющий реестр, не изменение denominator 59 BSR, не самостоятельная подсистема. Нормативы: [MVP Freeze](../strategy/RM-MVP-CLOSURE-FREEZE-R1.md), [FAS FINAL](RM-FAS-ALL-R1.md), [seller edit diagnostic](../reviews/RM-SELLER-EDIT-R0-DIAGNOSTIC-2026-11-24.md). При конфликте нормативов — HOLD и явное решение владельца, не ослабление требований. GATE-0 SERVICE_FUNCTIONAL_COMPLETE@SHA, SELLER_EDIT_SECURITY_PASS, §6 SEC/EDIT, G2 и production gates сохранены. Настоящее ТЗ разрешает проектирование, но не начало XLSX runtime до G0/R0, не объявляет qualification PASS. Граница первоначального среза не является заменой всех ранее согласованных ONBOARD режимов.

## 1. Цель и критерий продукта

Новый сотрудник с необходимыми правами способен загрузить до 1000 товарных строк без ручного повторения карточек, цен и приходов. Он видит конкретный результат по каждой строке до подтверждения, понимает отличие каталожной цены от розничного предложения и прихода от остатка, исправляет ошибки в исходном Excel. После подтверждения получает достоверный итог, доступный после потери ответа, без повторных эффектов. Экран должен быть понятным без знания UUID, SQL, rowVersion, requestKey и доменных enum. Существующая ручная работа остаётся доступной. Нет цели заменить складской/бухгалтерский учёт, создавать ERP import engine или мигрировать внешнюю БД.

### 1.1 Scope и очередность

| ID | Mode | Что делает | Что не делает |
|---|---|---|---|
| UC-01 | INITIAL_CREATE | Новый PRODUCT SKU, опциональная группа, каталожная KZT цена, опциональный приход на один склад | Не обновляет существующий SKU, не публикует, не создаёт offer автоматически |
| UC-02 | CATALOG_EDIT | Экспорт и разрешённые изменения существующих карточек с CAS | Не меняет SKU, kind, tenant, не обходит DRAFT-only ограничения |
| UC-03 | PRICE_UPDATE | Явный CATALOG_PRICE или OFFER_PRICE; новая разрешённая ревизия/обычное изменение owner | Не пересчитывает принятые quotes/orders, не делает FX_AUTO |
| UC-04 | STOCK_RECEIVE | Приход >0 по стабильному документу на выбранный склад | Не устанавливает абсолютный остаток, не корректирует резервы |
| UC-05 | RESULT/RETRY | Просмотр результата и безопасное повторение | Не повторяет бизнес-эффект |

UC-01 — первый поставляемый срез после G0/R0. UC-02..04 — последующие срезы исходного ONBOARD §4–8, квалифицируются отдельно; UC-05 обязателен для каждого пишущего режима. Отдельное штатное управление публикацией и предложениями после INITIAL_CREATE, включая выбор действующего storefront и существующие grants. Не обещать массовую публикацию через настоящий импорт. Существующие четыре шаблона §4 остаются совместимыми техническими контрактами, но один workbook не превращается в четыре независимо подтверждённых записи.

## 2. Source contract review

Статические наблюдения на baseline (не исполняемая квалификация):
- CatalogItemService.createDraft принимает SKU, PRODUCT, sourceLocale, sourceName, modelCode. SKU/model: trim, NFC, uppercase Locale.ROOT, regex [A-Z0-9][A-Z0-9._/-]{0,79}. Title trim, 1..240 Java chars. Locale ru/kk/en/zh-Hans; локализованные шаблоны первой поставки ru/kk/en. Никакого универсального UOM в этом контракте.
- CatalogGroupService.search/getNode требуют CATALOG_READ; assign требует CATALOG_WRITE, проверяет kind и immutable node id, использует отдельную assignment revision; код не равен identity. Owner допускает исторический node: импорт не вправе выдавать read-only проверку current head за защищённый CAS.
- CatalogItemService.addPriceRevision требует CATALOG_PRICE_MANAGE, item rowVersion, currency, validFrom; archived запрещён, amount>=0, scale<=4, повтор validFrom отклоняется. Публикация требует исходный перевод и effective price. Каталожная цена не равна offer price. Реальная DB precision/scale и границы Instant подлежат проверке R0.
- AuthenticatedInventoryCommands.receive вызывает транзакционный InventoryAuthorizedCommandService.receive, INVENTORY_RECEIVE; warehouse assignment проверяется при strict service mode. StockEligibility.requireReceivable допускает неархивный PRODUCT, в том числе DRAFT; requireReservable требует PUBLISHED. Следовательно draft+receipt концептуально допустим без публикации, но составной commit ещё не доказан. InventoryMovementService: положительное количество, precision<=19, scale<=4, requestKey 8..100 ASCII [A-Za-z0-9_-], immutable movement и canonical fact в TX; request stripe до owner row/stock (внешняя scope admission предшествует движению). Source ref обычного receipt не является универсальным номером документа поставки; нельзя считать существующий requestKey полным документным registry.
- StorefrontOfferService.createDraft/updatePrice отделены от publish. Offer currency/state/version gates сохраняются. confirmCommercialContext(unitCode,taxBasis) требует отдельной authorisation, не является единицей складского учёта.
- Native VerifiedActor действует только в owning session-admitted transaction. NativeSessionService.withActor / withActorReadCommitted не разрешают сохранение actor в preview, thread-local или передачу в отдельную TX/JVM; OIDC допускается только в квалифицированном режиме. TenantAuthorization.requireForCommand MANDATORY; current grants, account/workspace fences; enforced RBAC проверять отдельно, fallback membership запрещён для импорта.
- RmHttpErrorHandler использует RmProblems / ProblemDetail. Generic IllegalArgumentException -> INVALID_REQUEST, SecurityException -> ACCESS_DENIED, IOException -> BINARY_IO_UNAVAILABLE; не обещать новых HTTP code mappings без G2 tests.
- Источники: [CatalogItemService](../../src/main/java/kz/rm/catalog/CatalogItemService.java), [CatalogGroupService](../../src/main/java/kz/rm/catalog/CatalogGroupService.java), [StockEligibility](../../src/main/java/kz/rm/inventory/StockEligibility.java), [InventoryMovementService](../../src/main/java/kz/rm/inventory/InventoryMovementService.java), [InventoryAuthorizedCommandService](../../src/main/java/kz/rm/inventory/InventoryAuthorizedCommandService.java), [StorefrontOfferService](../../src/main/java/kz/rm/storefront/StorefrontOfferService.java), [VerifiedActor](../../src/main/java/kz/rm/iam/VerifiedActor.java), [NativeSessionService](../../src/main/java/kz/rm/iam/NativeSessionService.java). В R0 повторно проверить применимость к HEAD и реальные SQL constraints; не копировать исторический source review как PASS.

## 3. Пользовательский сценарий

1. Войти, выбрать активное предприятие. RM показывает только допустимые режимы. Для данных/склада без grant не отображать чужие названия/числа.
2. Выбрать INITIAL_CREATE, язык названия, при необходимости назначенный активный склад, документ поступления, effectiveAt для цены. Склад/документ обязательны при любой quantityDelta>0; иначе отсутствуют. KZT фиксирован для первого выпуска. Время цены явно показывается, например «действует с момента проверки» (server Instant фиксируется на successful preview), не меняется при apply/replay; пользователь может осознанно выбрать допустимую будущую дату. Никаких автоматических backdated stock postings.
3. Скачать актуальный шаблон, открыть Excel/LibreOffice, заполнить строки. Список категорий текущего tenant, примеры отдельно, артикул форматирован как текст. Пользователь может вставить данные обычным copy/paste.
4. Загрузить workbook. Проверка полного файла, без бизнес-записей. Превью показывает действия и предупреждения, количество новых SKU, ценовых ревизий, приходов; склад/документ/effectiveAt явно видны. Список ошибок содержит номер физической строки Excel и поле.
5. Если есть ошибки, кнопка подтверждения недоступна. Скачать тот же набор разрешённых пользовательских данных с диагностикой, исправить и загрузить новый чистый файл либо исправленный error workbook в предусмотренном формате (§4.3). Не требовать заново вводить общие настройки. Любой новый файл/изменение настройки создаёт новый preview, старое подтверждение не применяется к изменённому содержимому.
6. Если ошибок нет, явное подтверждение плана и warnings, apply. При timeout UI не пишет «неуспешно» или «успешно» без receipt; повторяет тот же requestKey либо запрашивает его результат. Не предлагает загрузить заново новым документом при неизвестном результате.
7. Получить итог с количествами и пооперационными статусами. DRAFT товары не доступны для checkout; карточка может иметь физический остаток без sellable публикации. Ссылка на обычную работу с каталогом/витриной, никакой скрытой публикации.

## 4. Контракт workbook RM-PRODUCT-XLSX-01 v1

### 4.1 Структура

| Лист | Назначение |
|---|---|
| RM_DATA | Единственный источник команд; row 1 machine keys, row 2 локализованные подписи, rows 3..1002 data. Машинная строка защищена/может быть скрыта только для удобства, не для безопасности |
| RM_META | templateId, templateVersion, locale, mode, template context marker, dictionary revision/digest hints; не authority |
| RM_DICT | Текущие доступные PRODUCT group codes + labels; dropdown с кодом, название рядом; без tenant secrets |
| RM_GUIDE | Инструкция и примеры, не импортируются |
| RM_ERRORS | Только в error export; диагностика по rowNo/key; никогда не источник команд |

Sheet names и machine keys фиксированы; локализованные подписи могут отличаться; порядок колонок по v1, неизвестные/дублированные keys или изменение обязательного layout отклоняются. Не выполнять hidden/filtered rows «мимо пользователя»: все data rows проверяются, скрытая заполненная строка — диагностическая ошибка, filter не отбрасывает строки. Merged data cells запрещены. Пустые строки пропускать, не использовать позицию как identity. Максимум 1000 непустых строк и не дальше row 1002; лишние data cells — ошибка. Не интерпретировать RM_DICT/RM_GUIDE как указания. Не полагаться на sheet protection, скрытые ID или проверку клиентом.

### 4.2 Data dictionary INITIAL_CREATE

| Key | Тип и обязательность | Валидация и смысл |
|---|---|---|
| sku | TEXT required | Канонический owner normalization; 1..80 ASCII после нормализации; reject numeric/formula/date cell, не угадывать ведущие нули. Дубли после нормализации — все затронутые строки. |
| title | TEXT required | Trim 1..240 согласно owner; blank error; управляющие символы/неподдерживаемые текстовые значения отклонять до owner. |
| modelCode | TEXT optional | Та же нормализация/длина что SKU, blank -> absent. |
| groupCode | TEXT optional | Точное соответствие текущему PRODUCT group code в tenant; label не identity. Resolve exact node id/revision в preview. Blank -> no assignment. |
| unitPrice | DECIMAL optional | CATALOG_PRICE KZT; blank -> no command; 0 допустим только по owner/DB, показывать предупреждение ZERO_PRICE; negative reject; scale<=4, точность подтверждается R0; без FX и округления. |
| quantityDelta | DECIMAL optional | blank/0 -> no movement; >0 -> RECEIPT; precision<=19, scale<=4 и итоговый owner/DB bound; negative reject; не является onHand. |

Числовая ячейка читается из исходного OOXML decimal lexical representation (не double); применять owner limit после точной нормализации (trailing zero canonicalization явно тестируется, не округление). Excel ограничен примерно 15 значащими цифрами: ввод больших точных чисел как TEXT, иначе reject при обнаруживаемой недостоверной точности; уже потерянные Excel цифры восстановить нельзя, инструкция предупреждает. Для TEXT decimal допускается цифры и одна десятичная точка либо запятая, без разделителей тысяч, валютных символов, экспоненты и неоднозначных дат; numeric scientific serialization допускается только как точное bounded decimal. Reject NaN, infinity, date/time style, bool, error/formula. Запрещены конвертация валют, UOM, налоговая/финансовая оценка, supplier/cost и purchase price в v1. Пробельное значение опционального поля — absent, не DELETE. Цена и количество не суммируются как деньги в preview, если это не квалифицированная метрика.

Глобальные настройки вне RM_DATA: trusted tenant and actor, mode, sourceLocale, warehouseId, documentRef, priceTarget, validFrom, templateId/version. Данные пользователя в meta только hints; сервер сверяет с контекстом, никогда не принимает tenant/user/role/warehouse IDs из data. Шаблон для одного tenant не становится разрешением на импорт в другой.

### 4.3 Файл ошибок и последующие режимы

Error workbook сохраняет исходные допустимые RM_DATA values/row positions и добавляет RM_ERRORS (rowNo, field, code, severity, localizedMessage), без чужих значений. Его можно исправить и повторно загрузить: RM_ERRORS игнорируется как диагностический лист, проверки выполняются заново; ошибочные формулы/макросы/внешние связи не копируются, опасный исходный workbook не отражается в файл. Строки с опасными ячейками возвращаются только как безопасный буквальный текст либо пустое поле с диагностикой. Не создавать Excel formulas/hyperlinks из пользовательского текста. Для CATALOG_EDIT и PRICE_UPDATE отдельные versioned layout/mode с экспортированным server-bound identity/version, явными редактируемыми колонками; blank means unchanged, очистка не поддерживается без отдельного owner contract. OFFER_PRICE не отождествлять с каталогом; offer ID определяется однозначно из авторизованного выбора, не «первое предложение». STOCK_RECEIVE использует sku, quantityDelta и глобальный документ; не принимает zero rows как успешный приход. Детализация этих режимов проходит отдельный review до их реализации.

## 5. Validation pipeline и DTO (концептуальный service contract)

PARSE -> NORMALIZE -> ADMIT -> RESOLVE -> PLAN -> PREVIEW -> APPLY -> RESULT. Проверка размера/типа и parser до длинной DB transaction, до доступа к бизнес-данным — admission. Сырые входные данные не логировать. Parsing без записи; owner reads только авторизованные. Native session проверяется повторно при preview и apply; VerifiedActor существует только в его текущей транзакции. Никакого хранения actor/cookie/JWT в workbook или preview.

- TemplateRequest(mode, locale, scopedContext); TemplateResult(fileName, mimeType, version, bytes).
- ValidateRequest(templateId, version, settings, bounded XLSX bytes); PreviewResult(previewId? only if confirmable, expiresAt?, planDigest?, settingsSummary, rowCount, operationCounts, warningCount, errorCount, issues, rows).
- RowPreview(rowNo, sku, disposition CREATE/UPDATE/UNCHANGED/REJECT, actions[], warnings[]). ActionPreview(kind, authorized old/new values, proposed effectiveAt, target identity only if visible). Issues ordered by rowNo, field ordinal, stable code; all detectable errors bounded, count exact if not truncated; no confirm if truncation or structural failure. Warnings and errors separate from row counts; one row may have several issues.
- ApplyRequest(previewId, planDigest, requestKey, acknowledgedWarningsDigest); immutable context, no writable values. ApplyResult(receiptId, committedAt, counts, rowResults). Result read by receiptId or original requestKey, fresh admission; no raw hashes, internal storage locators or sensitive tokens in ordinary JSON except opaque plan confirmation values.
- Per row operations ordered by dependency (create -> group/price as allowed -> receipt), but physical execution may use phased ordering after transaction DAG proof. New item version comes only from actual returned Item. Group assignment revision separate. Price update unchanged comparison must not suppress an explicitly requested different effectiveAt revision; identical operation replay via receipt, not by best-effort value comparison.

Diagnostic code contract (proposed import-specific enum; reuse existing typed owner errors where semantically exact):

| Code | Level | Field/condition |
|---|---|---|
| XLSX_INVALID_FORMAT / XLSX_LIMIT_EXCEEDED / XLSX_UNSUPPORTED_VERSION | ERROR | file |
| XLSX_UNSAFE_CONTENT / XLSX_INVALID_LAYOUT | ERROR | file/cell |
| FIELD_REQUIRED / FIELD_INVALID / DECIMAL_OUT_OF_RANGE | ERROR | concrete key |
| SKU_DUPLICATE_IN_FILE / SKU_ALREADY_EXISTS / SKU_UNAVAILABLE | ERROR | sku |
| GROUP_UNAVAILABLE / GROUP_CHANGED | ERROR | groupCode |
| PRICE_TARGET_AMBIGUOUS / PRICE_EFFECTIVE_TIME_CONFLICT | ERROR | unitPrice/settings |
| WAREHOUSE_REQUIRED / WAREHOUSE_UNAVAILABLE | ERROR | settings |
| DOCUMENT_REQUIRED / DOCUMENT_CONFLICT | ERROR | settings |
| ZERO_PRICE / NO_PRICE / NO_RECEIPT / DRAFT_NOT_SELLABLE | WARNING | where applicable; no disclosure of foreign state |
| PREVIEW_EXPIRED / PREVIEW_CHANGED / VERSION_CONFLICT | ERROR | apply; fresh preview required for uncommitted command |
| REQUEST_KEY_CONFLICT / IMPORT_BUSY / IMPORT_OUTCOME_UNKNOWN | ERROR | apply/result; retry contract §6 |

For foreign and missing references use existing fail-closed semantics, do not expose existence via diagnostics or counts. Localized messages derived from code; stable code not translation. File errors before parsing rows are file-level, not fabricated row errors. An invalid preview is not executable.

## 6. Lifecycle, confirmation and exactly-once effects

States are logical contract, not mandated new tables: INVALID (not confirmable), READY (immutable plan + expiry), EXPIRED (no new apply), COMMITTED (durable immutable receipt). In-flight transaction can be represented as BUSY without durable success claim. Rollback leaves no owner effects and no COMMITTED receipt; retry allowed with valid plan/fresh grants; if outcome uncertain use original key. No permanent APPLYING orphan state is allowed in synchronous first slice. Cancellation before apply simply discards preview; no cancel after commit, use normal owner correction workflow outside import. Do not retain raw workbook by default.

Plan binds actor, tenant, template/version, mode, fileSha256, canonical rowSet digest, resolved target IDs + versions, warehouse, document, price target/currency, effectiveAt, settings, required warning acknowledgement and expiry. Encoding of hash input must be unambiguous/versioned (length-prefixed or canonical typed encoding, no delimiter ambiguity); hash not authorization, opaque previewId unguessable; equality checked server-side. Proposed preview TTL 30 minutes from validation; limits configurable only within qualified caps, measure clock boundaries. Store minimal normalized payload/plan, no credentials. Cross-node/restart preview recovery optional: if uncommitted preview lost, require revalidation; committed result must survive restart independently of preview expiration. Design may use minimal technical persistence with additive migration after G0 and review; volatile cache is not durable receipt.

Two identities:
1. Operation key scoped by tenant + actor + requestKey; bind normalized settings and payload fingerprint, preview identity, template/version and acknowledgement. Same key/same input after COMMITTED returns original receipt under fresh read/operation grants, even if preview expired or SKU now exists. Same key/different payload conflict. Cross-actor/tenant key use must not return another actor result; if same literal key allowed in a different scope, it is a distinct identity and cannot bypass document uniqueness. Resolve existing committed receipt before stale create checks but after current admission. No re-execution.
2. Receipt source document identity for any stock-bearing file: (tenant, warehouse, normalized businessDocumentRef) with immutable manifest of normalized SKU + quantities and stable generated per-SKU movement key. DocumentRef proposed trim+NFC, case-sensitive, 1..120 chars, no controls; user instruction preserve same document reference. Scope is one whole document for one warehouse, not row order or file hash. Same document submitted with a new requestKey or different employee: reject DOCUMENT_CONFLICT (do not reveal prior receipt), even if identical; original actor with original key can replay. Changed quantities require separate ordinary correction/new genuine document, not overwrite. No partial re-import/split of one source document in v1. Multiple files for >1000 positions require explicitly distinct legitimate document parts under a future reviewed policy; never silently duplicate. Document identity reserved and committed atomically with business effects; two simultaneous submissions exactly one successful. Document uniqueness pertains to XLSX import, not an assertion that legacy manual receipt exposes a source document field; R0/R1C assess collision with manual receipts and disclose limits. Never infer historical document uniqueness from requestKey alone.

Receipt and owner operations must commit atomically in same PostgreSQL transaction. Receipt contains scoped identity, fingerprint, actual command result references and immutable counts, not full workbook. Use unique DB enforcement or equivalent proven transaction fence; no independent REQUIRES_NEW success insert. Failure after owner mutations before commit rolls back all. Failure after commit before response: exactly one receipt and same replay. Result retention and cleanup: no automatic removal of replay/document tombstones until approved retention policy preserves dedup semantics; preview payload cleanup must not delete receipts. Technical storage schema/lock design to be reviewed at R1B/C, not specified as approved migration here.

## 7. Transaction composition and concurrency (P0)

Dry-run no owner writes (catalog/items/translations/groups/prices, offers, stock, ledger, orders, owner audit/events/canonical facts). Technical preview metadata and existing IAM session activity explicitly not business writes. Use independent SQL fingerprints for before/after. Preview does not reserve rights, versions or stock. Apply re-admits all required owner grants and settings, active assigned warehouse, strict service mode, enforced RBAC, price currency, canonical target identity and CAS within transaction. Recheck before actual commit through existing fences; do not forge actor or weaken revocation. Both revoke orderings must be linearizable (commit first legitimately preserved; revoke first zero effects).

Important lock analysis: Native account/session -> tenant admission; warehouse scope location/scope locks; InventoryMovementService tenant-key stripe is shared across movement/transfer, then owner location/product and stock. Catalog item lock protects price/archive; archive uses nonlocking owner usage checks to avoid inverse locks. Storefront currency/storefront/item/offer locks separate. Group assignment locks item, does not itself enforce current group head. Multiple calls per file can accumulate locks in conflicting order (stripes not sorted by SKU; item-before-location inversion if catalog called before receipt). Do NOT assume sorted spreadsheet rows, @Transactional or retry alone proves no deadlock. R1C must document actual transaction propagation incl. CanonicalFactAppender, Audit/Event paths, FK locks, request stripes and multi-row order; use owner-approved composition/fences if required, not direct domain SQL from importer. For group change between preview/apply require current node under qualified fence or fail GROUP_CHANGED; owner allows historical node, do not silently switch to newest. If no safe current-head fence, HOLD group assignment slice pending owner decision (explicit pin immutable historical revision with user-visible semantics is alternative, not implicit authorization).

Whole-file all-or-nothing is mandatory for batch mode. Test real joins including session transaction, same actor and independent JVM. Lock/statement/transaction timeouts and resource use bounded; choose actual safe limits with R1D measurements. Timeout/deadlock rollback entire batch; retry same key, no parallel half-commit. If full 1000-row safe atomism cannot be proven, do not claim pass: HOLD, propose smaller explicit qualified file cap or separately approved one-row mode per master §5. No hidden chunks, no asynchronous job queue, no external effects inside write TX; no Redis/RabbitMQ, no new generic batch engine.

## 8. Security and infrastructure

Access requires fresh authenticated principal, active account/membership/workspace, enforced RBAC, precise owner grants; read permissions for exposed current values/dictionaries, write permissions for all planned commands, warehouse scope for receipt. OWNER/admin alone not wildcard. Read-only users may access ordinary authorized reads but cannot obtain executable preview/apply. Foreign workspace/group/item/warehouse not exposed. Rehire/role change/session logout/expiry after preview invalidate use if current admission fails; preview token is not capability. Native unsafe HTTP requires existing CSRF/Origin/session cookie; OIDC release separate. Use existing Files/security infrastructure where applicable; no new public upload or reusable file URLs. Uploaded spreadsheet is untrusted even from employee; parser preflight and anti-malware policy compatible with existing Files admission, fail closed if mandated scanner unavailable; do not attach workbook as media or persist PII by default. R1A review need for real ClamAV evidence before G2, no scanner bypass.

Limits: master max 5 MiB input, 1000 data rows, 50 columns. Candidate additional caps for testing/review: 50 MiB aggregate uncompressed OOXML, 10 MiB per entry, 256 ZIP entries, 100000 cells/strings inspected, 1000 row diagnostics with explicit truncation, max 240 chars user title per owner; fail before uncontrolled allocation, preflight actual streamed counts not ZIP header declarations only. Bound XML processing/DTD/entities, external relationships, shared strings/styles and workbook dimensions; reject encrypted/password-protected, macro-enabled, embedded objects, external links, formulas, unsupported archive layouts/duplicate entries/path traversal. No formula evaluation (including cached value). Apache POI existing baseline; R1A verify safe parser APIs/config and no global limit weakening for other report paths. Bound concurrent parse/apply using existing infrastructure; proposed caps require stress/compatibility evidence before activation. No raw workbook, tenant secret, cookie, user token, unescaped formula or stack trace in logs. Safe response/attachment filename, no-store, existing audit and metrics with counts/duration/error code only, no SKU as metric label. No new permanent import permission.

## 9. Proposed G2 HTTP surface (not registered; subject to existing gates)

The consolidated and only candidate route inventory is §13.3 (13 routes; 11 P0 + 2 P1). Prefix /api/v1/tenants/{tenantId}/product-imports. Native session admitted, current controller convention/allowlist reviewed before implementation. No route, OpenAPI path or public/OIDC exposure added by this spec. Separate diagnostic validationId from executable previewId; invalid validation has no executable plan. No obsolete /previews/{previewId}/errors alias.

Candidate mapping using existing RmProblems: malformed/invalid input 400, unauthenticated 401 per security boundary, denied 403, scoped missing 404 only where existing no-leak convention allows, stale/identity conflict 409, oversized 413, unsupported media 415, limit 429 as applicable, unavailable/lock timeout 503; typed import codes must be deliberately integrated and tested, not generic exception-message parsing. Expired uncommitted plan candidate 409 PREVIEW_EXPIRED. All results no-store. No GET business mutation, no new API surface until G2 admission. UI must not make independent per-row writes.

## 10. Acceptance matrix (supplement to SEC-01..24 / EDIT-01..06)

Each ID maps to actual method(s), independent DB oracle, applicable exact SHA/run/job/attempt/artifact digest; no duplicate BSR registry. All mandatory cases zero skips, PostgreSQL for write/lock/migration. Unit tests for pure parser and normalization alone insufficient.

| ID | Scenario | Independent expected proof |
|---|---|---|
| U01 | 3 new SKU, one group, mixed price/qty | 3 draft items + translations; exact group assignment/price counts; one movement per positive qty; no offers/orders/publish; actual balances and canonical facts |
| U02 | blank vs zero vs negative, zero price | absent/zero quantity no position or movement creation; allowed zero price explicit warning; invalid negative blocks file |
| U03 | leading zeros, NFC/upper, duplicate after normalization | exact stored SKU; reject numeric SKU; duplicate all implicated rows; zero writes |
| U04 | limits of title/model/SKU/BigDecimal, 15-digit Excel issue | owner parity, no silent rounding; rejected unsupported cases |
| U05 | 1000 valid rows / 1001 rows / last row invalid | whole valid file or qualified cap; 1001 preflight denial; last error zero owner writes |
| U06 | group code valid, duplicate label, foreign/wrong-kind, head revision race | exact group node; no implicit create/retarget; both schedules or HOLD |
| U07 | draft stock admission vs reservation | receipt exists, draft remains not reservable; normal publish/checkout still guarded |
| U08 | tenant A/B same SKU/warehouse/doc and dual membership | only selected tenant changed; foreign attempts zero effects; no leak |
| U09 | read-only, owner without grants, RBAC fallback, strict mode disabled | no executable plan or apply, independent no-effect |
| U10 | revoked role/session/account/membership after preview; warehouse closed/revoked | no commit if revoke wins, admitted prior commit legal if wins; both lock schedules |
| U11 | exact retry, timeout after commit, separate JVM | same receipt/timestamp/IDs, one price revision and movement per intended command |
| U12 | same key changed file/settings/actor | conflict/no cross-actor lookup; no write on conflicting reuse |
| U13 | same document reordered workbook/new key/new actor/concurrent submits | one accepted document, changed manifest rejected, other tenant/warehouse independently allowed only under own grants |
| U14 | concurrent initial SKU creation, ordinary edit vs price import | one legal winner, no partial item/price/group state |
| U15 | fault after nth owner operation and before commit | all owner effects + receipt absent; independent SQL fingerprint; retry succeeds once |
| U16 | hard JVM halt after commit before response | durable receipt, consistent all owner effects, retry from independent JVM same result |
| U17 | receipt import vs ordinary movement/transfer/stocktake/closure/archive | deterministic lock schedules, conserved onHand/reserved, no deadlock leak or partial commit |
| U18 | price revision vs checkout/QR accepted quote | existing immutable snapshot untouched; new checkout follows existing price rules |
| U19 | stale/expired plan, changed settings, warning digest, lost preview | no mutation; committed replay works despite preview expiry under current auth |
| U20 | unsafe ZIP/XML, formulas/cached values/macros, external links, oversized/shared strings | bounded safe refusal, no evaluation/egress/owner writes |
| U21 | localized Excel, export error -> corrected upload | exact row mapping; safe literal values; only RM_DATA creates commands; no reused stale plan |
| U22 | result isolation/revocation and receipt lookup | no unauthorized result/diagnostic bytes, no replay bypass |
| U23 | later edit/price/stock modes | export CAS, permitted state and target, same SEC/EDIT; separate release scope |
| U24 | G2 transport and frontend journey | native real session, CSRF, MIME, bounded body, typed errors, DTO/OpenAPI parity, actual upload/preview/apply/result, scanner where required |

R0 proves existing single-operation invariants before XLSX implementation; SEC/EDIT items intrinsically requiring workbook or batch remain deferred to R1A-D per existing diagnostic, not waived, not used to pretend R0 includes an implemented importer. Full ONBOARD_SERVICE_QUALIFIED requires all applicable master SEC/EDIT plus U matrix, explicit scope for modes not released. No current SHA accepted by this document.

## 11. Work packages, gates and Definition of Done

| Package | Required output | Gate |
|---|---|---|
| G0/R0 | Current FAS and seller edit evidence, recheck source/DB precision and draft receipt, inventory scope, lock DAG review plan; resolve P0 | SERVICE_FUNCTIONAL_COMPLETE@SHA + SELLER_EDIT_SECURITY_PASS |
| R1A | Versioned template, parser, data dictionary, malicious input and exact decimal tests | TEMPLATE_PASS |
| R1B | Authorized dry-run, diagnostic export, immutable plan and expiry, no-effect SQL | PREVIEW_PASS |
| R1C | INITIAL_CREATE composition, document uniqueness/receipt design review, atomic apply/replay, failure tests | IMPORT_PASS for named initial slice |
| R1D | Populated PostgreSQL, real concurrency/crash independent JVM, 1000-row resource evidence or explicit reviewed cap | ONBOARD_SERVICE_QUALIFIED only with master gate and applicable mode denominator |
| R1E (later) | CATALOG_EDIT, PRICE_UPDATE, STOCK_RECEIVE per original scope, separately qualified | No silent extension of initial acceptance |
| G2 | Narrow Native HTTP/OpenAPI, Files admission applicability, UAT wizard, existing transport gates | No production activation by code alone |

Initial acceptance: one user can create new products, optional catalogue prices and stock receipts from one validated workbook; no silent overwrite, no hidden publish, no partial success; errors actionable; all scopes/grants and ledger/price/owner history intact; exact commit/replay verified. UX target: user can complete initial import with a single workbook and one confirmation after preview, no technical input. Performance targets before implementation are measurement candidates: benchmark 10/100/1000 rows on representative populated PG, report parse/preview/apply p50/p95, SQL count, max heap, lock waits and timeout/rollback, concurrent ordinary order/warehouse workload; no invented SLA or bypass of bounded transaction. Final cap/timeout approved from evidence, not from successful happy-path only.

## 12. Open decisions / mandatory review before code

| Decision | Proposed disposition |
|---|---|
| D01 Initial catalogue price vs immediate public offer | Catalog-only by default; offer/publish normal separate operations; user may request later integrated explicit publish workflow via change control |
| D02 Whole file transaction and request stripes | Prove DAG, canonical fact/audit join, deterministic races; HOLD if unsafe |
| D03 Preview storage, receipt schema and source-document namespace | Minimal technical persistence if required; no generic import subsystem; compare manual receipt duplicate boundary, no claim of cross-channel doc dedup until proven |
| D04 Current group revision fence | qualify owner-supported current node check; explicit pinned historical alternative requires approval |
| D05 DB numeric scale/precision, Excel limits, price date | R0 owner/schema confirmation and R1A parser test; no rounding |
| D06 Security resource caps / scanner applicability | R1A/G2 review; do not waive existing binary admission |
| D07 1000-row transaction and document splitting | benchmark; smaller cap/splitting only by explicit decision, no silent partial import |
| D08 UOM, stock correction, CRM/IAM imports, asynchronous ETL | out of first slice; original privacy/change gates retained |

All defaults and proposed API/DTO names above are design decisions pending implementation review, not existing runtime facts. No new service, migration, controller, route, test, dependency, CI policy or AUDITED promotion in this documentation commit. Production HOLD.


## 13. ONBOARD-R1U-S — Import Support API & usability contract

Owner request 2026-12-04: supporting APIs that make uploads easy; align and test them. Source review at 53e6ebb98dc257a1d9305505c9d4cd04d20d7caa. This section refines §3/5/9; no new business domain, no gate waiver, no actual HTTP admission. G0/R0 and G2 unchanged. Support operations are scoped read projections and technical validation; only apply changes business data. Prioritize initial mode; later modes separately admitted.

### 13.1 UX and support requirements

One wizard: configure → download/choose workbook → validate → inspect/fix → confirm → result. Show tenant and selected warehouse prominently. Preserve mode, locale, warehouse, document ref and timing while correcting a file; client-side transient settings scoped to current user/tenant, cleared on logout/switch. No raw workbook, session token or mutable confirmed plan in localStorage. Cross-device preference persistence is not required. After refresh reopen unexpired scoped validationId; if gone, request re-upload, not silent apply. Any changed file/settings create a new validation identity and immutable plan. Only actual upload-byte progress is reported; synchronous apply uses indeterminate progress, no fictitious job percentage or background queue.

The wizard offers a blank template plus a separate sample download (example workbook contains no importable rows in RM_DATA, examples only in RM_GUIDE; SAMPLE marker rejected by validate as an additional advisory safeguard). Existing data export for later edit modes, not mandatory initial release. Provide field-level hints, stable diagnostic codes with localized ru/kk/en messages, page/filter by invalid rows, download correctable workbook, exact result and links to ordinary product/stock screens. Display quantities/prices as exact decimal strings, not JavaScript floating arithmetic. Distinguish catalogue price from offer, receipt from on-hand, DRAFT from sellable. No automatic correction of SKU, price, qty, duplicate or category; present suggestions only, user corrects and revalidates. No arbitrary row editing or per-row writes in initial wizard; Excel remains the editor. No auto-publish, no undo import by deleting stock/catalog.

### 13.2 Existing endpoint reuse and actual gaps

| Existing qualification-only surface | Reuse | Constraint |
|---|---|---|
| GET /catalog/groups?kind=PRODUCT&currentOnly=true | current group selection and template dictionary | CATALOG_READ; bounded pages, code/immutable node not label; current revision recheck |
| GET /catalog/items?kind=PRODUCT&sku=...; /{itemId}; /{itemId}/prices | authorized existing SKU details, link to created card, later edit | current read grant, no N+1 calls from wizard validation |
| GET /organization/locations?type=WAREHOUSE&status=ACTIVE | existing organization discovery | not proof of actor warehouse assignment |
| IAM warehouse staff PUT/DELETE | ordinary owner assignment workflow | no read list of actor's permitted warehouses in reviewed controller; never assign permissions from import |
| GET /inventory/positions/{locationId}/{itemId}; /movements | navigate resulting stock/ledger | existing scope and read gates; no duplicated stock ledger |
| GET /storefront/offers?catalogItemId=...; /{offerId} | later explicit OFFER_PRICE target | existing management permission; no publish side effect |

All above relative to /api/v1/tenants/{tenantId}. Source reviewed CatalogItemController, CatalogGroupController, OrganizationLocationController, IamWarehouseScopeController, InventoryStockController, StorefrontOfferController. Native Price/Movement DTOs already use @Digits(integer=15,fraction=4); support validator must reconcile exact owner, DB and native constraints, including magnitude and scale, not introduce divergent validation. Existing group read and ordinary location list alone do not prove assigned warehouse access. Proposed context projection includes only ACTIVE WAREHOUSE rows with actor's current assignment and applicable domain/read grants via owner-approved query. If no qualified owner read port, implement narrow scoped projection in owner layer after G0 and test it; do not add generic role management. Do not call controllers from another controller; use existing trusted services. Candidate routes below are not registered.

### 13.3 Consolidated API contract (reconciles §9)

Prefix /api/v1/tenants/{tenantId}/product-imports. One qualification-only Native controller with explicit enablement and existing security envelope after G2. Use /validations/{validationId}/errors because invalid validation is not an executable preview. No two aliases or version drift. The following inventory is the canonical candidate surface for this feature; §9 references this table.

| Method/path | Purpose | Delivery |
|---|---|---|
| GET /context | available modes, locales, limits, authorized assigned warehouses (bounded/paged), requirements, current currency, safe default settings | P0 |
| GET /template | versioned blank XLSX, scoped dictionary and guide | P0 |
| GET /template/example | explicitly non-importable sample workbook | P1 |
| POST /validate | bounded multipart workbook + settings; parse and full dry-run | P0 |
| GET /validations/{validationId} | restore summary, settings, state, expiry, confirmable flag | P0 |
| GET /validations/{validationId}/rows | paged rows, diagnostics, filtered by disposition/severity/code | P0 |
| GET /validations/{validationId}/errors | correctable error XLSX, scoped short-lived handle | P0 |
| POST /apply | immutable preview + digest + requestKey + warning acknowledgement | P0 |
| GET /results | authorized own committed history, cursor paging, filters mode/date/document reference | P0 |
| GET /results/{receiptId} | immutable confirmed result and safe ordinary domain links | P0 |
| GET /results/{receiptId}/rows | paged immutable row outcomes, no fresh live stock represented as historical result | P0 |
| GET /results/by-request/{requestKey} | resolve lost response, current actor scoped | P0 |
| GET /results/{receiptId}/export | XLSX protocol of committed operations, safe literal fields | P1 |

13 candidate routes: 11 P0, 2 P1. P0 is support needed for the initial end-to-end UX; P1 convenience may be staged without blocking initial mode unless owner changes scope. No DELETE committed receipt, GET mutation or separate publish/undo endpoints. No status poll API for nonexistent asynchronous jobs. History initially only own receipts, no tenant-wide supervisor view without existing approved permission contract. Later export/edit template extends existing GET /template by mode; no generic spreadsheet CRUD.

### 13.4 DTO and paging contract

- ContextDto: supported templateId/version/modes, modeAvailability with safe reason (e.g. missing required configuration/grant), locales, KZT policy, maxBytes/maxRows/maxColumns, scopedWarehousePage, requiredSettings, allowedPriceTargets, field metadata and constraint hints. UI defaults only from currently admitted scope, not guessed warehouse or previous tenant. No all-role dump or foreign IDs. Warehouse paging limit <=100; separate context paging parameter, deterministic order and completeness. Context snapshot is advisory, never capability.
- ValidationSummary: validationId (always for stored diagnostics, INVALID or READY), previewId/planDigest only READY, state, expiresAt, settingsSummary, rowCount, counts by disposition, counts by action, issueCounts, canApply, warningsDigest if needed. INVALID never gets executable previewId. Structural failure may return only safe file diagnostics without handle if no retained data. Distinguish affected rows from issue count.
- ValidationRowsPage: stable rowNo ascending, page/size (default 50, max100), totalElements for filter, row actions, authorized values and issues. Filters do not alter plan or select only good rows for apply. Expired/missing handle uses scoped typed response; foreign handle indistinguishable from missing under approved no-leak policy. Enforce current authorization on every page/file, not only first load. No raw source file download.
- ResultSummary: receiptId, committedAt, mode, safe documentRef/warehouse summary if currently visible, actual counts, actor-own scope. Keyset history by (committedAt,receiptId) descending, cursor pair validated, max100, bounded date/document filters. Results are immutable snapshots of commit, current catalogue data accessed through existing endpoints only. Per-row results sorted by rowNo. No result if current required operation/read grant revoked; no leak via counts, filters or binary export.
- Apply follows §5–7. Frontend generates stable requestKey once for confirm intent, reuses after timeout; no new key unless explicitly new import. Exact retry works after preview expires if receipt exists; current auth first. Not-found receipt means no committed receipt observed, not proof of rollback; UI shows uncertain outcome and offers retry same key. For deterministic rollback error, preserve original safe settings and guide revalidation. Receipt path is not a bearer grant.
- HTTP mapping remains §9 with typed RFC9457; valid workbook row errors return 200 INVALID summary; invalid media/layout/oversized request use qualified transport mapping. Resource bounds/pagination, no-store, CSRF/Origin, rate limits and native auth are mandatory for every operation. Validate POST is technical state creation only. No raw source filename in logs or unsafe Content-Disposition. Distinguish validation read handles from apply credentials. Server validates settings and digests independently.

### 13.5 Required support tests and readiness

| ID | Scenario | Expected |
|---|---|---|
| S01 | context with two tenants, active assigned/unassigned/closed warehouse, read-only actor | only current admitted scope; modes disabled without required grants; no foreign info |
| S02 | template localization, dictionary >100 entries, sample | no silent truncation; exact keys and leading zeros; example never confirmable |
| S03 | invalid and valid validate, file replacement, settings change | INVALID no executable plan; new identity; old digest cannot confirm changed payload; zero business writes |
| S04 | restore preview after refresh/expiry/logout/tenant switch | authorized valid reopen only; no actor leakage; no automatic apply |
| S05 | row pages and error filters, duplicate issues per row | stable complete order/count; filtering cannot change apply plan |
| S06 | error export → corrected upload; formula and foreign values | safe literal cells, exact row linkage, no unsafe content or foreign data, new preview |
| S07 | warning acknowledgement, stale group/price/version | exact digest required; conflict and full no-effect |
| S08 | apply timeout before/after commit, reload and retry | one durable receipt, exact replay; unknown shown until resolved |
| S09 | receipt history keyset, duplicate timestamps, foreign/other employee access | full scoped traversal, no duplicates/leak; stable immutable results |
| S10 | revoke session/role/warehouse before validation/page/error/history/export | deny as applicable to current scope; no stale capability |
| S11 | result row and protocol vs owner SQL | exact recorded items/prices/movements, no live-state substitution or extra effects |
| S12 | 1000 rows, page bounds, malformed cursors, 413/415/429/503, CSRF | bounded memory/SQL, typed Problem Details, no owner mutation |
| S13 | end-to-end wizard with ordinary links, two concurrent tabs, repeated confirm | no hidden writes, stable key, single receipt, ordinary owner navigation |
| S14 | all candidate route/DTO/OpenAPI and security admission parity | exact route inventory, P0 individually qualified, P1 separate, no accidental public/OIDC exposure |

Acceptance requires real controller MVC + PostgreSQL, independent SQL no-effect/ledger verification, exact SHA and zero mandatory skips, independent JVM recovery where applicable, actual generated XLSX bytes round trip and Files scanner qualification when required. Source reconciliation, mock tests and synthetic design model do not constitute runtime PASS. G2 support work packages: S-A context/template; S-B validation recovery/rows/diagnostic export; S-C result history/rows/retry; S-D P1 sample/protocol; S-Q integrated HTTP/UAT/security/resource qualification. No separate CI gate/registry replacing existing FAS or ONBOARD. Do not initiate implementation until G0/R0; candidate HTTP only after service gate and existing G2 admission.

### 13.6 Design review stop rules

If scope projection cannot be authorized, if workbook diagnostics leak values, if preview recovery loses actor binding, if result history can be queried across employees, if an invalid plan can be applied, if a paged filter changes the business plan, or if outcome recovery duplicates receipt/price/stock, HOLD. Keep the wizard simple: no persisted preference subsystem, spreadsheet engine, asynchronous orchestration, tenant-wide history or new global permissions. Any proposed technical storage for validation/receipt remains subject to §6 review.

## 14. Design reconciliation and preliminary test execution (2026-12-04)

Status: DESIGN REVIEW / NO RUNTIME ADMISSION. Candidate support spec reviewed at 2d6c6c5dc5ef664d60629eb989fcdf47e9b3ba96. §9 reduced to reference §13.3 to prevent two route inventories. No runtime, tests, CI config or migrations changed.

Actual checks in design review:
- Static text checks: 10/10 passed after correcting the initial review script's section selector. Checks: 13 unique candidate method/path pairs, 11 P0/2 P1, only POST validate/apply, complete 14 support IDs and 24 initial IDs, preserved G0/R0, separate invalid diagnostic handle, own-only results, assigned warehouse requirement, preserved owner contract references. This checks specification consistency, not Spring route registration.
- Synthetic sequential in-memory design model: 16/16 assertions passed (after replacing unsupported structuredClone in the review harness): preview no writes; normalized duplicate SKU; negative quantity; invalid preview rejected; cross actor; cross tenant; revoked authorization; changed digest; last-row rollback; positive vs zero qty count; expired-plan committed replay; revoked replay denial; same-key changed digest conflict; duplicate source document across employees; uncommitted expiry; filtered view does not mutate plan. Model deliberately uses copied fixtures and staged sets/maps, not actual parser, SQL, security, transactional locks, HTTP, crash or production code. These are illustrative design checks only, not evidence for U/S/SEC/EDIT qualification and not a maintained test suite.
- Historical existing RM PostgreSQL log: SHA 3a2bc2bd (historical; job 145133052432, [job](https://github.com/alimbetov/RM/actions/runs/47359488823/job/145133052432)): CatalogQualificationTest 10/10, StorefrontManagementQualificationTest 19/19, SellerWarehouseScopeR0QualificationTest 7/7; total 36 executed, zero failures/errors/skips in those three classes. This establishes historical owner service evidence only; no current SELLER_EDIT_SECURITY_PASS assertion and no XLSX API tests.
- At 2d6c6c5d current push inventory returned 23 queued runs, no exact-SHA admission. Dedicated seller-edit workflow is path-filtered and workflow_dispatch enabled; a documentation-only push is not a guarantee that the dedicated required run starts. No fresh Java/PG/HTTP test execution or workflow dispatch performed by this review. All applicable exact-SHA G0/R0/U/S/SEC/EDIT checks remain required.

Next gate: establish G0/R0 at accepted SHA; implement and actually execute R1A–D in existing qualification harness, then G2 candidate routes with S01–S14 and U24, including actual workbook, PostgreSQL independent oracles and negative/concurrent/crash/recovery evidence. No AUDITED or PASS promotion. Production HOLD.


## 15. ONBOARD-R1U-A — hard architecture review and hardened contract

Owner request 2026-12-04: hard technical audit, improve usability to a high standard, design manual frontend editing in parallel. Static source baseline caaeeb059809a62426ec03d24e748b69c22896ce. This section and §16 are design refinements within original ONBOARD modes, not authorization to implement before G0/R0 or extend the frozen MVP. Existing §0–14 evidence is historical; the following explicit refinements govern the future implementation, subject to owner/architecture review. No new business module, route registration, runtime PASS, or mandatory gate weakening.

### 15.1 Findings and dispositions

| Finding | Severity | Evidence and risk | Required resolution |
|---|---|---|---|
| A01 | P0 | §6 protects requestKey and stock document but does not explicitly consume one executable preview once; fresh keys must not permit repeated non-stock effects | Unique successful receipt per executable preview within tenant/actor; exact original key replay, other key returns typed conflict and safe recovery hint |
| A02 | P0 | §6 optional volatile preview conflicts with §13 refresh recovery, diagnostics and multiple instances | Explicit ephemeral validation lifetime and storage contract; durable success receipts independent of preview; no promise of cross-node preview recovery until proven |
| A03 | P0 | Catalog item CAS, group assignment CAS and offer CAS are distinct; CatalogGroupService.assign accepts historical node, not current-head fence | Carry separate versions; group head revision race admitted only with qualified owner fence or explicit approved pinned historical contract; no guessed retarget |
| A04 | P0 | CatalogItemService.lockedDraft restricts model/name edits; price add has different eligibility; existing card form must not imply everything writable | Action-based UI and owner rule parity; PUBLISHED metadata read-only, ARCHIVED not repriced/received; no archive/recreate workaround |
| A05 | P0 | InventoryMovementService locks request stripe and owner rows; account/workspace/scope and item/stock order can conflict across a batch | Real PG lock DAG, bounded join and rollback proof; no outer TX by assumption or hidden chunking |
| A06 | P0 | VerifiedActor bound to owning Native transaction; OrganizationMembershipEntity has id/status/@Version; current grants alone cannot prove no offboard/rehire ABA between preview/apply | Fresh trusted actor for every call; bind verified lifecycle incarnation/fence if owner exposes it; qualify dismissal/rehire, no cached actor or replay authorization. If unavailable, HOLD executable plan recovery across lifecycle transition |
| A07 | P0 | Catalog price and stock DTOs both @Digits(15,4), Storefront positive price; XLSX parser and JS numbers could silently diverge | Shared canonical validation rules and database numeric proof; decimal strings, exact normalization, no binary float |
| A08 | P0 | Ordinary CatalogItemController.create/price and metadata methods use CAS/constraints but do not expose requestKey receipts | Manual UI must not blindly retry non-idempotent writes or advertise exactly-once; recover via authorized reads and explicit user decision, add owner receipt only via separate approved gap correction |
| A09 | P1 | CatalogQueryService.search returns Item summary without sourceName/effectivePrice/group; get returns Details with asOf; naive grid produces N+1 and inconsistent snapshot | Existing list + lazy detail first; qualify bounded owner projection only if measured need; no generic data patch API |
| A10 | P1 | SAMPLE metadata can be modified and Excel list validation is advisory | Example workbook with empty RM_DATA and examples only in RM_GUIDE; no importable sample data by default; SAMPLE marker additionally rejected, never a security control |
| A11 | P0 | Recoverable error file may contain sensitive or dangerous user input; diagnostic storage and authorization need clear bounds | Bounded normalized safe diagnostics, no raw binary retention by default, current authorization per page/export, TTL and cleanup, existing Files/PII policies |
| A12 | P0 | Generic editable quantity/price cells confuse receipt, stocktake, correction, catalog price and offer price | Explicit operation-specific forms, old/new data, document reference, scopes; no direct balance mutation, no price rewriting |
| A13 | P1 | Source document identity only scoped to XLSX; manual receipts lack universal document reference | Explicitly show scope of duplicate detection; do not claim cross-channel dedup. For initial import, no silent merge/splitting; manual source-document feature requires owner decision |
| A14 | P1 | Form partial success and optimistic updates may misrepresent independent manual operations | One atomic owner action per save, truthful per-action status; compound edits through qualified batch only, reconcile partial results |
| A15 | P1 | Previous 10/10 static and 16/16 synthetic checks are not runtime evidence | Keep evidence separation; executable parser/PG/HTTP/actual workbook/user journey tests with exact SHA required |

A01–A15 are design findings/risks, not claims of exploitable runtime defects in the unimplemented importer. Actual source observations: CatalogItemService, CatalogGroupService, CatalogQueryService, CatalogItemController, InventoryStockController, InventoryStocktakeController, StorefrontOfferController, VerifiedActor, NativeSessionService, OrganizationMembershipEntity, IamProfileController, IamEmployeeController, TenantEmployeeDirectory. R0 re-read HEAD and qualify applicable owners. Do not mark any as AUDITED from this document.

### 15.2 Single canonical command planning and safe replay

Build an immutable typed plan from XLSX or later approved same-mode UI input. There is exactly one source of owner rule truth; local form checks are hints, server validation is authoritative. Parser maps source to typed candidate values; resolver uses authorized owner reads; planner binds actual owner versions and action semantics; executor calls existing owner services. A workbook row is not a generic JSON patch, and the planner must not duplicate owner domain rules with permissive alternatives. Current DRAFT receipt eligibility verified statically; group version and full file atomicity not yet proven.

Each READY preview has one successful execution maximum. Bind receipt uniqueness to (tenant, actor, previewId), with separate requestKey binding and source-document identity from §6. All uniqueness constraints and owner effects in same transaction. Two tabs with same preview/new keys cannot both execute; same original requestKey + same immutable confirmation returns original receipt with fresh admission; different key for consumed preview returns PREVIEW_ALREADY_APPLIED and safe original receipt reference only if caller has present result visibility. Never reinterpret an already committed preview as a new import. Old preview not accepted with altered settings, warnings, document, new file or new identity. For different previews of same document, DOCUMENT_CONFLICT before effects. No raw cookie, JWT, password, actor or PII in preview identity. Bind authorization context to current actor and tenant and an owner-supported lifecycle incarnation; stale context cannot revive after dismissal/rehire. If a fence is not available and cannot be qualified without prohibited change, HOLD reusable executable previews for that flow. Fresh revalidation creates a new preview. Committed historical result visibility follows current authorization, not expired preview. Distinguish NO_CONFIRMED_RECEIPT from confirmed rollback; do not automatically re-submit with new key.

### 15.3 Recovery, storage, privacy and resources

Validation handle and executable preview distinct, both opaque and bound to actor/tenant. Proposed 30-minute TTL, no renewal merely by GET. While within TTL, support refresh recovery within the qualified deployment; if cache/storage lost or another node lacks it, return typed VALIDATION_UNAVAILABLE and require re-upload, not a blank success or new automatic write. Multi-instance consistent recovery is a release prerequisite only when deployment promises it; minimal short-lived normalized validation persistence if needed, reviewed against KMS/Files/privacy policy; no generic import entity/business ledger. For error workbook use only authorized normalized input and safe diagnostics; dangerous cells replaced with blank or escaped literal; no raw uploaded binary retrieval. Storage limits bound per actor/tenant and global active previews, normalized bytes, retention and cleanup, rate limits and concurrent operations. Candidate caps based on §8, no unlimited list. Quota values and storage implementation need measured qualification. Any canceled or expired plan must not erase committed receipt/document dedup tombstones. Client clears transient settings on logout/switch, does not persist sensitive rows, tokens or IAM data. Local wizard may preserve mode/locale/document/warehouse for correction within active session; recheck on each action. No new async jobs. Actual network upload bytes may show progress; no false server completion percentage.

### 15.4 Advanced usability without generic ETL

- Guided mode cards: New products / Edit product data / Change prices / Receive goods. INITIAL_CREATE first; remaining existing ONBOARD modes separate gates. Clearly show which modes available and reasons without leaking objects. Offer price explicitly distinguished; KZT default fixed, active assigned warehouse selected once; do not guess if multiple.
- Dynamic blank template, localized descriptions, list of current categories using range/named references instead of fragile inline validation string; dictionary completeness bounded, if too large offer authorized lookup/filter or safe typed code and clear instruction, never truncate silently. Example sheet separate from RM_DATA; explain leading zeros and exact decimal text; frozen header, filters, accessible required labels, column widths, no macros. Provide guide and downloadable errors.
- Preflight client file size/extension only convenience, authoritative server parser validates OOXML, no hidden/merged/unexpected data. Server processes all rows, stable physical row number. Show distinct row counts, issue counts, command counts, old/new values and actionable localized hints; warnings acknowledge exact digest. Filters and sorting are view only. No auto-fix price/quantity/SKU, no automatic substitution of similar category. Correct in Excel and revalidate same settings.
- Results: counts of cards, groups, revisions, movement lines separately; row-by-row result, existing detail links under current permission, status DRAFT/non-sellable; show history and exact retry. Sample and protocol export P1. Manual editing form per §16 accessible from same workspace. No undo business ledger; correction via owner commands.
- Accessibility and responsiveness: keyboard navigation, focus first error, explicit labels, screen-reader live summary, don't rely on color, display localized error text plus stable code, responsive single-row detail on small screen; unsaved change prompt, confirm disabled until authoritative preview; loading/empty/error/expired/conflict/unknown result distinguished. No generic spreadsheet UI or arbitrary source-column mapper in initial release.

### 15.5 Qualification additions to existing U/S/SEC/EDIT

| ID | Mandatory scenario | Independent proof |
|---|---|---|
| A-Q01 | same preview, two concurrent different keys, no stock | at most one receipt/effect, safe conflict and retry; SQL unique and history |
| A-Q02 | same preview, same key, lost response, expired preview | same durable receipt, no duplicate owner effects, fresh grant |
| A-Q03 | dismissal and safe rehire/account/role change after preview | stale plan cannot revive; new preview required; owner lifecycle evidence |
| A-Q04 | preview cache expiry/eviction/second node/restart, error export | qualified recovery or explicit unavailable; no writes/leak; committed result independent |
| A-Q05 | decimal boundaries 15 integer/4 fraction; localized text; zero/blank and precision | XLSX and manual typed commands have parity, no silent rounding |
| A-Q06 | changed group head vs assign; separate group/item version races | qualified current-head fence or HOLD; no hidden retarget |
| A-Q07 | sample download, malformed metadata, guide and hidden rows | zero example importable rows, no false execution, all real rows checked |
| A-Q08 | diagnostics limits, foreign values, unsafe formulas, concurrent quota | bounded processing, no foreign data, safe corrected workbook |
| A-Q09 | manual non-receipted command timeout | no blind replay, authorized reconciliation; explicit unknown vs success |
| A-Q10 | batch vs manual writers, movement stripe order, rollback after owner action | real concurrent PG schedules, invariant/ledger and receipts unchanged on failure |
| A-Q11 | XLSX and manual equivalent business action | same owner permissions, lifecycle constraints and histories; normalized business state equivalent |
| A-Q12 | accessible wizard and conflict feedback, filtered rows | keyboard/user path; all-or-nothing plan unchanged, no hidden mutations |

These are refinements to existing acceptance matrix; reconcile duplicate invariants, not inflated test counts. Source review is not test execution. No dedicated new CI gate; use existing qualification harness and evidence policy.

## 16. ONBOARD-R1U-M — Manual Frontend Editing Workspace

Design intent: users should not need Excel for routine work. Provide ordinary forms next to import/export in one seller workspace. Use existing owner commands and current authorized read DTOs, not a second product model or generic CRUD. This is frontend design pending G2; no claim that a frontend exists or route is production-admitted. Interpreting owner request as editing business data by users; personal account and employee forms are also covered separately in §16.6, explicitly excluded from XLSX.

### 16.1 Information architecture and forms

One workspace 'Товары и остатки': filters SKU/model/state, current tenant, product list, actions New product / Import / Export (when edit mode qualified) / History. Current list uses CatalogQueryService.search Item summaries; row detail lazy loads CatalogQueryService.get(itemId,asOf) with sourceName, effectivePrice and groupAssignment; list does not promise joined fields unavailable in current DTO. No N+1 calls per visible row. If richer grid needed, bounded tenant-authorized owner read projection after benchmark and review. Mobile detail form as alternative to grid.

| Form/action | Editable inputs | Read-only/context | Owner route relative to /api/v1/tenants/{tenantId} |
|---|---|---|---|
| New product | SKU, name/locale, optional model | PRODUCT, tenant, DRAFT | POST /catalog/items |
| Product metadata | model, localized name, language | immutable SKU/kind, item state, version | PUT /catalog/items/{itemId}/model; PUT /catalog/items/{itemId}/translation |
| Category | choose existing group code/name | current immutable node and assignment revision | PUT /catalog/groups/items/{itemId}/assignment |
| Catalogue price | amount KZT, effectiveFrom | current effective price, price history, item rowVersion | POST /catalog/items/{itemId}/prices |
| Offer price | explicit selected offer, title, positive amount, permitted currency | offer state/version, existing offer history | PUT /storefront/offers/{offerId}/price |
| Warehouse receipt | assigned active warehouse, positive quantity | product identity, current authorized balance and reserved | POST /inventory/receipts |
| Stock correction | explicit signed delta, current permissions | before/after illustration not authoritative; reserved and policy | POST /inventory/corrections |
| Stocktake | selected warehouse/items, actual counted amount >=0 | stocktake state and each line version | POST /inventory/stocktakes; PUT /inventory/stocktakes/{stocktakeId}/lines/{itemId}; POST /inventory/stocktakes/{stocktakeId}/post or /cancel |
| Product/offer publication | explicit confirmation only | prerequisites/state/version | POST /catalog/items/{itemId}/publish; POST /storefront/offers/{offerId}/publish |
| Lifecycle archive/pause/hide | separate explicit confirmation | owner blockers/history | existing /archive, /pause, /hide actions |

Exact HTTP methods/DTOs reviewed on baseline; no new route registrations. Storefront creation via existing controller createDisplayDraft and its current rules, not assumption that any service draft is identical to HTTP create. Stocktake current Start max 100 itemIds, preserve limit; not combined import of 1000 counted quantities. Receipt manual DTO currently locationId/itemId/quantity/requestKey, no businessDocumentRef; do not show a required persisted source-document field in this manual form until actual owner contract. Manual correction separate from receipt; use actual permission INVENTORY_ADJUST and ordinary service safeguards, never set onHand directly. Warehouse scope required in strict admitted mode; use §13 context projection or existing qualified scoped query, no owner grant assumption. Currency display/policy consistent with current owner routes; initial KZT import only, no automatic FX.

### 16.2 Field enablement and command parity

| State / action | DRAFT | PUBLISHED | ARCHIVED |
|---|---|---|---|
| SKU/kind update | No | No | No |
| Model/name translation | Yes with CATALOG_WRITE | No (lockedDraft) | No |
| Catalogue price revision | Yes with grant | Yes with grant | No |
| Receipt | Yes if owner/scope eligible | Yes if owner/scope eligible | No |
| Reservation | No | Existing sales/stock rules | No |
| Publish | If prerequisites + grant | No duplicate publish | No |
| Category | owner assignment contract and import current-head policy, separate CAS | same | no new archive-edit workflow without explicit owner review |

Category owner currently verifies kind and revision but not a DRAFT-only state or current head; UI should conservatively not offer archived assignment in this workspace. This is UI design choice, not assertion about current service prohibition. No change to existing owner contract unless confirmed gap and review. Read-only disabled fields with explanatory help are advisory; server enforces actual grants/status. Group dropdown search by code and label may require qualified query extension; current owner search supports kind/currentOnly/paging, not arbitrary text search.

### 16.3 Saving and conflict resolution

A manual form opens from fresh authorized detail snapshot. Keep base values and current owner version(s) separately: item rowVersion, assignment revision, offer rowVersion, stocktake line expectedVersion; not one common version. Dirty flags local only. Validate input locally using same display rules; send explicit typed owner DTO on save. For single owner command success refresh affected detail/version from response/read, show actual persisted state and history. No optimistic success before response. On 409 stale version, fetch current authorized detail, show three-way comparison base / attempted / current, preserve unsaved input, offer Reload or explicit Reapply after user reviews newer value; no auto merge/force update. If permission revoked, clear restricted values and disable save. Multiple independent edits: each manual form is one owner operation. If user chooses multiple sequential actions, show separate status and re-read version between calls; do not claim all-or-nothing across HTTP calls. For unified atomic multi-row operations use qualified import plan only. Do not automatically update price after product create or receipt before user confirms respective action.

Request recovery: movement/stocktake commands that have requestKey use stable per-intent key, same payload replay, never new key on timeout. Catalog create/price/metadata and offer update current contracts do not have dedicated request receipts; timeout remains UNKNOWN until authorized current detail/history checked. UI cannot infer authorship from current equal value; no silent replay. For conflict or outcome uncertainty show refresh and safe follow-up; only user-approved new intent after reconciliation. Sensitive data not placed in browser persistent storage. Manual results indicate command, actual status and receipt/owner identity where existing route exposes it; no fake unified import receipt for manual save.

### 16.4 Mass update via Excel, export-edit-reimport

Later original CATALOG_EDIT, PRICE_UPDATE, STOCK_RECEIVE modes, independently qualified. Export only selected authorized PRODUCT rows, explicit action mode, stable target ID/version binding (server-issued manifest or signed/opaque export context, review storage/signing key policy). Version must not be silently replaced with latest at validation. Reordering rows and editing permitted cells fine; identity cannot be forged or changed, duplicates rejected. Do not identify existing item by localized name. Exported row contains human SKU, name, current read-only context and editable columns separated; machine identity protected for usability, server verifies. Candidate per-mode forms:

| Mode | Editable | Non-editable/reference |
|---|---|---|
| CATALOG_EDIT | DRAFT model, permitted translation; optional explicit category assignment as separate action | SKU, kind, state, item version, assignment revision |
| CATALOG_PRICE | new amount, effective date per approved template policy | current price, item version, KZT |
| OFFER_PRICE | new positive amount, title only if allowed by owner | explicit offer identity/version, current currency/state |
| STOCK_RECEIVE | positive quantity | SKU, selected warehouse, source-document context; no editable onHand/reserved |

Blank update cell means no action, no implicit clear. If explicit model removal needed manual owner contract supports null only where permitted; Excel CLEAR instruction excluded until explicit versioned action review. Export old/current data is not authority; current version and grants rechecked, unchanged operations not silently converted into new revisions. Price changes with explicit distinct effectiveFrom can be intentional; no best-effort value suppression. If one row invalid/stale, no batch apply; user downloads errors, corrects, revalidates. The currently proposed 13 import routes remain canonical; no new generic patch/bulk user endpoint in this design. Later export selection may need POST bounded read-only request if URL length exceeds safe limits; separate API review, do not register or count now.

### 16.5 Manual form qualification

| ID | Scenario | Expected |
|---|---|---|
| M01 | Create DRAFT through ordinary UI | owner DTO, valid SKU, no hidden publication/price/stock |
| M02 | Edit DRAFT name/model, stale version | authorized save and history; 409 preserves dirty input, no silent overwrite |
| M03 | Published/archived form | only applicable owner actions, direct invalid request rejected |
| M04 | Group change with independent assignment revision | no confusion with item version; stale conflict |
| M05 | Catalogue vs offer price, zero/positive constraints | separate histories, immutable existing orders/quotes |
| M06 | Receipt, correction, stocktake | quantities/permissions/limits independent, ledger invariant |
| M07 | Scope revoke/tenant switch while form open | deny server write, clear unauthorized state |
| M08 | timeout and double-click for movement and non-receipted commands | stable keys where supported, otherwise unknown/reconcile, no blind duplicate |
| M09 | multi-form sequential partial failure | truthful per-action state, fresh version, no false atomicity |
| M10 | equivalent single-row XLSX vs manual | same owner invariants and histories with independent SQL comparison |
| M11 | export/edit/reimport stale/forged identity | no effect; exact CAS; corrected file new preview |
| M12 | keyboard/mobile/locale/errors and unsaved changes | usable accessible workflow; no client-only authorization |
| M13 | personal profile and employee record version conflicts | separate IAM permission/PII boundaries, no cross-tenant access or spreadsheet leakage |
| M14 | account/email/password/security actions | existing dedicated IAM flows, never generic profile patch or batch import |

M01–M14 design acceptance; relevant existing service tests reused only on same invariant and exact SHA. Manual frontend UAT uses real authorized HTTP under applicable release gates, not mock only. Backend changes limited to verified owner contract defects or explicitly approved narrow support projection. No new IAM/CRM import functionality.

### 16.6 Separate user and employee editing (if 'user data' is literal)

User account screen 'Мой профиль': GET/PUT /api/v1/iam/me/profile, fields displayName, phoneE164, expectedVersion per IamProfileController.ProfileRequest. Current user only; no userId in payload. Email change uses POST /email-change-requests, POST /email-change-confirmations, DELETE /email-change-requests; password change dedicated POST /password/change; existing verification/session invalidation semantics preserved. No credentials, password/email proof, roles or tokens in spreadsheet, logs, drafts or generic editable grid.

Employee administration screen under tenant: GET/PUT /api/v1/tenants/{tenantId}/iam/members/{userId}/personnel; search POST /iam/members/search (privacy-preserving existing contract). Personnel fields employeeNumber, lastName, firstName, middleName, expectedVersion. TenantEmployeeDirectory owner-gated, encrypted storage and versioned event history; use exact current owner contract, not assume ADMIN can edit. Separate ordinary invitation, dismissal, rehire and RBAC actions, not editable profile fields. Personal profile vs tenant personnel not merged, no cross-tenant or generic IAM bulk edits. No persisted browser draft of PII, no generic spreadsheet export of employees, no direct profile schema modifications. CRM data import remains subject to original privacy/consent gate.

## 17. Revised delivery decision and evidence requirements

- Hard design review and manual form designs can proceed in parallel with FAS; no implementation of importer before SERVICE_FUNCTIONAL_COMPLETE@SHA and SELLER_EDIT_SECURITY_PASS. Current scope freeze and approved extension authority remain unchanged.
- R0: resolve A03–A08 owner contract gaps, numeric/schema, lifecycle and lock analysis; execute existing seller-edit PostgreSQL gates, reconcile exact SHA. A01/A02/A10/A11 design proof at R1A/B; durable preview consumption/document/receipt at R1C; R1D concurrency, crash, bounded performance and independent oracle. G2-S and manual frontend UAT after existing admission; M13/M14 reuse IAM flows after their gates, no IAM expansion.
- Do not report 'most advanced' or 'best' until comparative product/UAT evidence; product target is low-friction, safe, predictable one-workbook import and equally understandable manual forms. Measure task completion, errors corrected on first retry, time from first upload to valid preview, real parse/PG latency, peak memory, lock waits and user recovery. Proposed usability targets require pilot baseline, no invented SLA.
- §13.3 remains single candidate API inventory (13 routes, 11 P0 + 2 P1); manual form routes are existing owner APIs, not new importer endpoints. No production or AUDITED promotion by this review. Prior design simulations remain illustrative, not runtime test results.
