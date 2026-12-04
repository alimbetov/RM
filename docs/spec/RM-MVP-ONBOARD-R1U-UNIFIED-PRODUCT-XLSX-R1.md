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

The wizard offers a blank template plus a separate sample download (sample rows cannot be mistaken for real goods; example workbook marked SAMPLE and rejected by validate). Existing data export for later edit modes, not mandatory initial release. Provide field-level hints, stable diagnostic codes with localized ru/kk/en messages, page/filter by invalid rows, download correctable workbook, exact result and links to ordinary product/stock screens. Display quantities/prices as exact decimal strings, not JavaScript floating arithmetic. Distinguish catalogue price from offer, receipt from on-hand, DRAFT from sellable. No automatic correction of SKU, price, qty, duplicate or category; present suggestions only, user corrects and revalidates. No arbitrary row editing or per-row writes in initial wizard; Excel remains the editor. No auto-publish, no undo import by deleting stock/catalog.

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
