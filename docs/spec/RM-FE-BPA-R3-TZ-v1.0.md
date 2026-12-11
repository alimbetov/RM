# RM-FE-BPA-R3 — Frontend Foundation & Controller-to-Page Reconciliation

**Техническое задание | Версия 1.0 | 08.12.2026 | Статус: PROPOSED FOR OWNER APPROVAL**

Репозиторий: `alimbetov/RM`. Рабочая ветка: `base_dev`. Baseline анализа: `27c978a58f85a18c0be4bce753b1118b9056eabe`. Владелец продукта утверждает спорные решения; ответственные за frontend, backend, QA/FAS и security назначаются перед реализацией. Документ конкретизирует R3, не заменяет RM-FE-BPA-R1, действующие стандарты и release policy.

## 1. Цель и границы

Создать единый технический фундамент React frontend, на котором могут безопасно реализовываться бизнес-рабочие места R4, мобильные операции R5 и QR Commerce R6. Установить доказуемую двустороннюю связь Controller → HTTP API → Page/Action → BSR → owner service → evidence. Страницы проектируются вокруг задач пользователя, а не по числу контроллеров.

Результат R3 — запускаемое приложение, типизированный транспорт, безопасная навигация, переиспользуемые компоненты, эталонные интеграционные срезы, машиночитаемая матрица и воспроизводимая CI-квалификация. Это **не** завершение всех бизнес-страниц, не общий FRONTEND_READY и не Production GO.

Не расширять MVP, не вводить новые backend endpoints, DDL, права, бизнес-состояния и новые функции ради интерфейса. Подтверждённый блокирующий недостаток существующего API фиксировать как finding с BSR и минимальным воспроизведением; исправлять отдельным согласованным backend-пакетом по FAS. Не подменять owner commands оркестрацией нескольких необратимых команд в браузере. Не вводить микрофронтенды, нативное мобильное приложение, offline mutations, внешнюю аналитику поведения и POST-MVP функции.

## 2. Нормативные источники и исходный baseline

Проверенные источники на baseline:

- `docs/spec/RM-FE-BPA-R1.md` — §5, 7–9, 12–14, 17–21, 24, 27–29, 34; существующие workplace/page/action IDs, PFCM, roadmap.
- `docs/spec/RM-PUBLIC-URL-DEPLOYMENT.md` (RM-URL-STANDARD-R1), `docs/architecture/RM-PLATFORM-STANDARD-R2.md` и `AGENTS.md` — нормативные ограничения.
- `docs/spec/RM-FAS-ALL-R1.md`, `docs/reviews/RM-FAS-AUDIT-REGISTER.md` — единственный канонический FAS.
- `docs/spec/RM-BSR-R1-TRACEABILITY-R1.1.json`, `docs/reviews/RM-GAZ-BACKEND-FINAL-BSR-MATRIX.md`, `docs/reviews/RM-GAZ-FINAL-ADMISSION.md` — scope и применимость evidence.
- `docs/api/`, frozen route inventories (включая `src/test/resources/contracts/native-v1.routes`), реальные Java controllers, DTO, security filters, owner services — действующие контракты; сверять не только документацию.

| Метрика | Исходное значение, подлежит live reconciliation R3.0 |
|---|---:|
| Active contract operations | 378 = 361 Native + 17 non-Native |
| Reviewed active OpenAPI files | 19 |
| Staged management operations | 13 = Reporting 5 + EVT 8 |
| FAS operation records | 64 = 51 active + 13 staged |
| FAS controller records | 10 |
| BSR | 64 = 59 required + 2 regression if present + 3 post-MVP |
| Рабочие места | 13 |
| Записи представлений в §8 FE-BPA | 223 |

223 записи посчитаны по строкам ID в §8 (включают страницы, панели, вкладки, диалоги, wizard); не равно 223 URL. Исторические FAS records привязаны к принятым SHA, не автоматически к текущему HEAD. Указанные 378/19 — документированный baseline, не заново выполненный runtime scanner в рамках составления ТЗ. R3.0 пересчитывает знаменатели и объясняет изменения, а не подгоняет результат под эти числа.

Текущий backend GAZ: RM-GAZ-BACKEND-FINAL.06T–06W-RQ.4.1; целевой FAS 64 → 77 ещё не считается принятым. Feature Freeze и Production HOLD сохраняются. Параллельность допустима только без инвалидирования замороженного кандидата: подготовка локальных changes возможна, публикация в `base_dev` после согласованного checkpoint GAZ или явного принятия нового SHA. Отдельные ветки и прямые коммиты в `main` не создавать без решения владельца. Перед записью перечитать HEAD/общие blobs, объединить чужие изменения, non-force update с expected SHA, не перезаписывать чужие evidence.

## 3. Архитектурные решения

| Область | Требование |
|---|---|
| Application | React + TypeScript strict + Vite; один modular frontend |
| Routing | React Router; public/buyer/business/admin layouts; deep links |
| UI | Ant Design, theme tokens, композиция доменных компонентов |
| Server state | TanStack Query; единая фабрика query keys; scope-aware invalidation |
| Local UI state | React state/context; Zustand только при доказанной необходимости |
| Forms | Один механизм (предлагается Ant Design Form); DTO-specific adapters |
| API | Генератор TypeScript из reviewed OpenAPI, один HTTP transport и раздельные admission adapters |
| Tests | Vitest, Testing Library, Playwright; реальные browser/API сценарии отдельно от mock tests |
| Localization | ru, kk, en; единый словарь бизнес-терминов, Intl, проверка полноты ключей |
| Analytics | ECharts в следующих срезах при наличии контрактов; в R3 не требуется создавать фиктивные метрики |

Версии Node LTS, package manager, libraries и generator фиксируются после проверки совместимости и существующего frontend. Предлагаемый default при отсутствии существующего пакета — npm с lockfile и `npm ci`. Использовать существующий подход, если он уже утверждён. Не добавлять второй frontend. Все зависимости фиксировать; documented license/security review. Сборка не требует доступа к production, секретов или ручного редактирования generated code.

Предлагаемая структура (относительно существующего frontend root; при отсутствии — `frontend/`):

```text
frontend/
  src/
    app/{bootstrap,providers,routing,security,configuration}/
    shared/{http,api,ui,forms,errors,i18n,utilities}/
    generated/                      # воспроизводимый output, read-only вручную
    entities/                        # presentation types и общие resource keys
    features/<domain>/{pages,api,model,ui}/
    widgets/{application-shell,navigation}/
    pages/{public,buyer,business,administration}/
  tests/{unit,component,contract,e2e}/
  scripts/
  package.json
  package-lock.json                 # либо lockfile принятого package manager
  README.md
```

Границы: `app` связывает провайдеры и route registry; features используют shared и собственные адаптеры; cross-feature переходы передают только идентификатор и безопасные параметры, target сам загружает данные. `generated` не импортирует UI; shared не зависит от feature. Запрет прямого fetch/axios из страниц (кроме согласованного transport); проверка import boundaries и hardcoded URL. Никакой общей мегакомпоненты CRUD, способной запускать произвольные mutations. View models отдельно от wire DTO. Backend — единственный источник lifecycle, разрешений, сумм, результатов.

## 4. R3.0 — Controller → API → Page → Action → BSR Matrix

**Цель:** машиночитаемый актуальный инвентарь и согласованный UX scope без придумывания маршрутов. Сначала проверить дерево frontend и существующие генераторы/registry, не создавать дубликаты.

1. Зафиксировать HEAD, profile set и active/staged inventories; собрать фактические method/path mappings, FQCN#method, DTO, operationId, security matcher, admission mode, URL policy, owner service. Различать внутренние сервисы, system routes, public/native/OIDC и profile-gated routes. Верифицировать совпадение controller/frozen inventory/OpenAPI, включая method, path variables, status, content type, validation, nullability/enums, pagination, errors. Не считать static match runtime qualification.
2. Переиспользовать все существующие page IDs и 13 WP: Owner, Manager, CRM, Sales, Catalog, Warehouse manager, Warehouse operator, Picker, Handover, Returns, Analyst, Buyer, Platform admin. Классифицировать 223 записи как route/tab/panel/dialog/wizard/owner-only; сохранить исторические ID и documented aliases. У каждого пользовательского действия стабильный ID; client-only actions имеют обоснование.
3. Для каждого обязательного BSR указать UI/owner journey, действия и семантические варианты, не просто сходный тест. Internal-only BSR не требует выдуманного UI. Для каждого API указать использование (action/support/internal/non-UI/staged/out-of-scope/decision required); отсутствие потребителя не означает дефект. Раздельно фиксировать source, contract, backendEvidence, UI evidence и feature admission.
4. Согласовать список blockers (P0/P1), affected pages и existing finding IDs. Переиспользовать FAS и BSR evidence только после проверки применимости. Не дублировать их как второй канонический реестр. Сравнить существующие кандидаты 175 operationId с актуальной картой.

Предлагаемые артефакты (путь адаптировать к уже имеющимся registry):

- `docs/frontend/r3/controller-api-inventory.json`
- `docs/frontend/r3/page-action-bsr-matrix.json`
- `docs/frontend/r3/contract-dispositions.json`
- `docs/frontend/r3/reconciliation-report.md`
- `frontend/scripts/verify-page-action-matrix.*` и JSON Schema/валидатор; детерминированный sorted output без времени в содержимом, timestamp отдельно.

Запись action (схема; route для UI — проектное предложение, API — фактический reviewed контракт):

```yaml
pageId: SAL-P02
viewKind: route
frontendRoute: /app/sales/orders/:orderId
actionId: SAL-P02.CONFIRM
workplaces: [WP-04]
bsrIds: [CORE-SAL-03, CORE-SAL-04, CORE-SAL-05]
api:
  controller: kz.rm.sales.SalesOrderController#confirm
  operationId: confirmSellerOrder
  method: POST
  path: /api/v1/tenants/{tenantId}/sales/orders/{orderId}/confirm
  admission: NATIVE_SESSION
  requestDto: Confirm
  responseDto: CommandResult
  requiredPermissions: [SALES_ORDER_CONFIRM, INVENTORY_RESERVE]
  objectScope: tenant-and-order-and-warehouse
  preconditions: derive_from_reviewed_owner_contract
  ownerService: SalesInventoryCommandService
contractStatus: REVIEW_PENDING
backendEvidence: {status: QUALIFICATION_PENDING, acceptedSha: null, fasRef: null}
uiEvidence: {status: NOT_RUN, runId: null, artifactSha256: null}
featureAdmission: QUALIFICATION_ONLY
```

Для реальной записи обязательны также DTO schema refs, state transitions, `version/requestKey` (или обоснованный N/A), success/error/no-effect, refresh/recovery/navigation, PFCM applicability, source SHA, finding IDs, evidence applicability. Sample не устанавливает статус AUDITED или исчерпывающую state policy.

**Acceptance R3.0:** 100% фактических inventory записей классифицированы; 100% существующих page records имеют disposition; 59/59 обязательных BSR mapped к UI или owner flow с семантическими требованиями; 100% обязательных действий имеют reviewed API/client-only основание или явный gap/decision. Нулевые duplicate operationId, dangling references, silent omissions, active actions без contract. BLOCKED/DECISION_REQUIRED не скрывать: обязательный нерешённый gap блокирует admission соответствующей страницы, а критический foundation gap — R3.Q. Воспроизводимая проверка матрицы должна падать при удалении обязательной связи или изменении маршрута.

## 5. R3.1 — React Application Shell & Design System

Собрать startup/error boundary, router, providers, shell (header, sidebar, breadcrumbs, workspace switcher, user menu), public/buyer layouts и compact mobile layout. Route registry связывает page ID, path, feature gate, auth context, permission policy и lazy-loaded module. Неавторизованный deep link не показывает приватные данные. Вход/выход возвращают только на проверенные локальные пути; open redirect запрещён. Не реализованные модули не получают активных меню и fake CRUD; можно показывать честное feature unavailable в qualification-only catalog. Токены цвета, spacing, typography, focus, density, status; один набор компонентов. Поддержать клавиатуру, skip link, focus management, accessible dialogs; статус не только цветом.

**Результат:** runnable shell, public 404/forbidden/unavailable pages, role-aware navigation adapter interface, documented component gallery в dev-only mode. **Acceptance:** production build, strict typecheck, routes uniqueness, browser reload/deep link/back/forward, responsive shell, accessibility smoke; нет фиктивных dashboard KPI или активных незавершённых операций.

## 6. R3.2 — TypeScript API Client & URL-specific Transport

Выбрать один OpenAPI generator после проверки формата спецификаций. Создать deterministic codegen из reviewed active contracts (на baseline 19 файлов), сохранять source hashes/manifest, unique operationId, типы DTO, path/query encoding, error/status/content-type. Отдельный staged namespace, если он нужен квалификации, не включать в production bundle/active navigation; default disabled. Не публиковать staged management contracts в active `docs/api` ради codegen. Не редактировать generated files вручную, не превращать unknown schemas в `any` без documented gap. Сгенерированный клиент не является runtime доказательством.

Транспорт: один origin-neutral HTTP adapter с Native cookie/CSRF, отдельные public, buyer и OIDC контексты по фактическим контрактам; не имитировать OIDC Native cookie и не хранить bearer/refresh tokens в browser storage. Реальную OIDC/browser integration выполнять по approved auth profile, при его отсутствии фиксировать blocked (signed synthetic qualification не равна external IdP acceptance).

Строго соблюдать RM-URL-STANDARD-R1: same-origin относительные маршруты с доверенным внешним prefix; discovery через действующий `GET /api/v1/health`, `X-RM-Public-Base`, `X-RM-Api-Base`. Проверять origin и допустимый prefix, fail closed при некорректных заголовках, не отправлять credentials произвольному origin. OpenAPI paths уже содержат `/api/v1`; объединять их с public base, не удваивать API base. Не хардкодить hostname/IP/localhost в production JS/TS или dist. Development/test configuration отдельно; тестовые hostile origins разрешены только как fixtures. Не строить собственные абсолютные ссылки для QR/files; использовать contract-provided safe links и разрешённые локальные routes. Проверить root и `/rm`, два hostname, redirect, encoding, relative links, binary upload/download, 204 и ошибки. Не помещать секреты в Vite build-time env (они публичны).

**Acceptance:** clean checkout → codegen → typecheck → build; повторный codegen не меняет output; CI drift detector; contract fixtures для JSON, arrays/Page, nullability, enums, binary, multipart и RFC 9457; нет непроверенных active operation IDs; staged routes не активируются; URL tests root/prefix/alternate host и отказ hostile origin. Live TLS/browser evidence отдельно от unit tests.

## 7. R3.3 — Native Session, CSRF & Tenant Context

Фактические Native маршруты из frozen route inventory baseline:

| Назначение | Метод и путь |
|---|---|
| CSRF bootstrap | GET `/api/v1/iam/auth/csrf` |
| Login/logout | POST `/api/v1/iam/auth/login`, POST `/api/v1/iam/auth/logout` |
| Profile | GET `/api/v1/iam/me/profile` |
| Tenant list | GET `/api/v1/iam/me/tenants` |
| Select tenant | POST `/api/v1/iam/me/tenants/{tenantId}/select` |
| Current access | GET `/api/v1/tenants/{tenantId}/iam/me/access` |

На baseline `RmNativeHttpSecurity` задаёт CSRF cookie `__Host-rm-csrf`, header `X-RM-CSRF`, Secure, Path=/, SameSite=Strict; session cookie выдаётся сервером с HttpOnly/Secure. DTO, cookie rotation, status/error codes и реальный auth flow сверить при реализации; не угадывать тело запроса. Не хранить пароли, PII, session IDs, токены в localStorage/sessionStorage/IndexedDB, URL, логах или telemetry; CSRF читать только штатным способом для заголовка unsafe request. `credentials: same-origin` для соответствующих API. HTTPS для интеграционных тестов; не отключать CSRF/Origin ради удобства разработки.

Session state: BOOTSTRAPPING → ANONYMOUS / AUTHENTICATED_NO_TENANT / AUTHENTICATED_TENANT → SESSION_EXPIRED / ACCESS_REVOKED. Startup восстанавливает серверную сессию, перечень tenant и допустимый выбранный контекст; не доверять локальному tenantId как полномочию. При login/rotation повторно получить CSRF согласно контракту. При 401 очистить чувствительный state, сохранить только safe return route. При logout, tenant switch, account/membership revocation: увеличить context generation, отменить старые reads, убрать приватный query cache и drafts, закрыть dialogues, revoke object URLs, блокировать старые mutations; каждый ответ перед применением проверяет generation. Не обещать отмену уже принятого сервером write: неизвестный итог требует recovery в исходном scope. Раздельные cache keys: auth context + account scope + tenant + resource + ID + normalized params. Не кешировать private data через service worker; offline shell только если явно разрешён.

**Acceptance:** реальный login→tenant selection→access→logout; reload, expired session, invalid CSRF/Origin, tenant A→B при задержанном ответе A, stale response после logout, revoked member, denied foreign tenant, second-device reopen. UI не показывает данные другого tenant ни в DOM, ни в cache, ни после возврата назад. Не подменять эти проверки mock-only сценариями.

## 8. R3.4 — RBAC Navigation & Action Admission

Использовать актуальный effective access из backend, не роль по её названию. Dynamic route/menu registry и action guards учитывают auth transport, tenant, permission conjunctions, object/warehouse/manager scope, membership/account state, lifecycle и feature gate. UI guard не является security enforcement: backend остаётся authority. Unknown permission/state/contract → fail closed. Не отображать приватные данные при permission loading. Не раскрывать существование чужого объекта посредством запрещённых пунктов или сообщений. Для каждой страницы/кнопки хранить идентификатор action из матрицы; разрешения подтверждать по owner service. 403 приводит к очистке защищённой части, обновлению access и разрешённой навигации, не к безусловному logout. При revoke между read и confirm — безопасный отказ/no effect. Rehire не наследует старые права.

Эталонный пример: `confirmSellerOrder` требует SALES_ORDER_CONFIRM и INVENTORY_RESERVE плюс фактический warehouse scope; `cancelSellerOrder` — SALES_ORDER_CANCEL и INVENTORY_RELEASE; `fulfillSellerOrder` — SALES_ORDER_FULFILL и INVENTORY_FULFILL и применимый fulfillment mode. Inventory Reconciliation HTTP требует TENANT_RBAC_MANAGE + INVENTORY_STOCK_READ; обычный stock reader не получает административные действия. Не считать новый backend тест принят до actual evidence.

**Acceptance:** матрица 13 workplaces/roles, least privilege, no-role actor, owner, reader, warehouse scope, multi-tenant, direct route, crafted request, revoke after load, role refresh и staged deny; все applicable отрицательные проверки подтверждают отсутствие business effect через backend evidence. Никакой универсальной роли SUPER_ADMIN в клиенте или bypass.

## 9. R3.5 — Universal Tables, Forms & Cards

Реализовать composable primitives:

| Компонент | Контракт |
|---|---|
| EntityTable | Server-side search/filter/page/sort только поддерживаемые параметры; reset page; empty/loading/error; safe URL state; selection стабильна по ID |
| EntityCard/DetailLayout | Заголовок, business number, status, вкладки, scope-aware lazy loads, reopen по deep link |
| BusinessForm | Typed mapping, backend validation parity, inline errors, сохранение допустимого draft, no duplicate submit |
| EntitySelector | Bounded server search, tenant/object scope, нет preload всего каталога |
| Lifecycle/History | Серверная история/порядок, без синтетических событий, понятная дата и actor по DTO |
| ConfirmationDialog | Объект, последствия, текущая версия/условия; focus, cancel, progress |
| PermissionBoundary/States | Loading, empty, denied, not found, unavailable, retry-safe; no stale private view |
| Money/Quantity/Date | Точные decimal strings либо безопасный wire type; currency/minor-unit правила из контракта; timestamp/timezone явные |
| Binary/QR primitives | Безопасный file progress, scanner status и download handling; QR input не заменяет серверный proof |

Не считать деньги через JS floating point; неизвестный enum показывать нейтрально и блокировать mutation. Различать ноль и unknown. Не раскрывать UUID как business number без необходимости. Не загружать тысячи записей для client-side фильтрации. Pagination semantics API (offset/keyset/cursor) сохраняется; не обещать snapshot для live pages. Уточнить ограничения backend на size, quantity, lengths, versions. Не помещать PII filters в URL.

**Acceptance:** unit/component тесты keyboard, loading/error/empty, server pagination, race responses, decimal/precision, field error, duplicate click, accessible dialogs, safe history rendering, binary Content-Type, object URL cleanup. Эталонные компоненты используют один shared transport, не mock-only бизнес-таблицу как готовый продукт.

## 10. R3.6 — Error Handling, Idempotency & Recovery

Нормализованный error adapter: parse Problem Details согласно reviewed schema, стабильный business code → localized safe message, field errors только при фактической структуре, correlation ID только при наличии и без PII. Не выводить stack trace, raw response и внутренние details. Классифицировать:

| Состояние | Реакция |
|---|---|
| 400/422 по контракту | Валидация, сохранить разрешённый ввод; не retry автоматически |
| 401 | Re-auth; очистить protected cache; unknown write сохраняет recovery obligation |
| 403 | Обновить доступ, удалить защищённые данные, не повторять mutation |
| 404 | Безопасный not found, не раскрывать foreign existence |
| 409 | Refresh authoritative detail, показать изменения, новое явное намерение и version |
| 429/503 | Backoff для безопасных reads по Retry-After при наличии; write только по replay contract |
| Timeout/network/5xx/invalid response | UNKNOWN_OUTCOME для потенциально принятой команды; receipt/status или точный replay только по договорённому протоколу |
| 204/binary | Не пытаться читать как JSON; правильная invalidation/download |

Command state machine: IDLE → VALIDATED → SUBMITTING → CONFIRMED / REJECTED / CONFLICT / UNKNOWN_OUTCOME → RESOLVING → CONFIRMED / REJECTED / MANUAL_RECONCILIATION. SUCCESS только после подтверждённого server result. RequestKey создаётся один раз на логическое намерение, immutable payload + expectedVersion, тот же ключ лишь при разрешённом точном replay. Запрет автоматического повторения необратимых команд без доказанного протокола. Нельзя считать timeout rollback, менять key на повторном клике, автоматически перезаписывать свежую версию. При reload, network loss, backend restart и смене устройства — серверный discovery/reopen/receipt. Durable client storage разрешён только для явно утверждённых неприватных recovery references; не хранить order payload с PII/секретами. Если протокол не позволяет восстановить исход, сохранить честный неопределённый результат и передать на разрешённую ручную сверку. Точный replay не подменяет повторное подтверждение нового намерения.

**Acceptance:** deterministic tests before-send failure vs lost response after commit, double click, same-key/same-payload, different-payload conflict, stale version, access revoked midflight, tenant switch, retry restrictions. Для эталонной mutation реальное backend persisted oracle: один эффект либо no-effect согласно контракту; mock tests не доказывают SQL integrity. Результат/список/история после команды обновляются через server state.

## 11. R3.7 — Responsive UI & Localization

Три обязательные локали ru/kk/en, единый i18n dictionary с проверкой parity и no missing keys. Русский и казахский тексты проверяет владелец/назначенный reviewer, английские — по тому же glossary. Не переводить machine codes/IDs, сохранять canonical API enum, локализовать presentation labels. Intl для дат, валют, decimal, plural; timezone не хардкодить в клиенте, использовать утверждённый профиль/контракт. Переключение языка без потери route/разрешённой формы. Не сохранять приватное содержимое в preference storage. Длинные казахские подписи, overflow и zoom. Mobile-first для warehouse/picking/handover, desktop/tablet для остальных; в R3 квалифицируется shell и эталонные компоненты, не все будущие экраны.

Предложенные проверяемые viewport targets: 360×800, 768×1024, 1440×900; клавиатурная навигация, visible focus, label, accessible error, 200% zoom, контраст и WCAG 2.2 AA как проектная цель. Chromium/Firefox/WebKit — рекомендуемая матрица; утвердить устройства/браузеры до R3.Q, отклонения обосновать. Horizontal scroll допускается только в явно обозначенных сложных таблицах. PWA installability/offline caching — только если утверждён safe scope, не кешировать private API responses. Камера/QR разрешения и fallback input — по существующему proof contract, фактическая device qualification в R5/R6.

**Acceptance:** 3/3 locale bundles, 0 missing required translation keys, no clipped critical controls, responsive and accessibility checks на утверждённой матрице, UI без фиктивных данных; ручная проверка терминологии зафиксирована. Численные performance targets согласовать с владельцем по measured baseline, не объявлять выдуманные SLA.

## 12. Эталонные вертикальные срезы R3.Q (не полный R4)

| Slice | Scope | Проверяемый результат |
|---|---|---|
| FE-R3-S01 | Native login, tenant selection, effective access, logout | Реальная сессия/CSRF, tenant isolation, direct route |
| FE-R3-S02 | Storefront/QR public read и seller read/discovery | Использовать исторически принятые и актуально применимые read contracts, безопасные ссылки; public/private separation |
| FE-R3-S03 | Sales detail/history + одно разрешённое командное действие, например confirm | Использовать фактически квалифицированный контракт; версия/permission, recovery, persisted reserve/no-effect; если admission ещё HOLD — qualification-only и BLOCKED, не показывать как принятый |
| FE-R3-S04 | Inventory positions и Reconciliation read/denial | Stock-only reader видит обычные позиции, reconciliation требует оба grants; RQ4 evidence обязательно при принятии этих действий |
| FE-R3-S05 | Safe file metadata/authorized binary read (при принятом контракте) | Correct content type, authorization, no foreign bytes, cleanup |

Срезы опираются на реальные endpoints, минимальный набор существующих BSR и тестовых fixtures через утверждённые lifecycle. В R3 не строить весь checkout/picking/returns journey; полноценный browser UAT — R4/R5/R6/R8. Если contract требует ещё не закрытую FAS/GAZ qualification, допускается implementation candidate в изолированном профиле, но этот slice не PASS. Окончательный набор command slice подтвердить на R3.0, не расширять scope для получения GREEN. Не менять реальные production данные; synthetic test tenants, isolated PG/storage/IdP fixture только в test qualification.

## 13. R3.Q — Frontend Foundation Qualification

Создать/адаптировать один воспроизводимый frontend CI workflow; при изменении workflow соблюдать AGENTS.md, review и inventory sync, не ослаблять ни одного backend gate, не добавлять новые mandatory workflow без явного согласования политики. Точный набор jobs определяется существующим CI. Smoke/targeted/full раздельно; retry не скрывает flaky failures; required unexpected skip = FAIL. При frontend-only change всё равно действуют правила current exact SHA и applicable backend regression. Полная qualification не наследуется от предыдущего SHA автоматически.

Предлагаемые команды (согласовать с package manager): `npm ci`, `npm run api:generate`, `npm run api:check`, `npm run matrix:check`, `npm run lint`, `npm run typecheck`, `npm run test:unit`, `npm run test:component`, `npm run test:contract`, `npm run build`, `npm run test:e2e`. CI с clean checkout и pinned versions, no hidden local dependency, isolated services HTTPS/PG/RustFS при необходимости. Статический scanner URL/import boundaries, dependency audit, secret scan (не логировать секреты), generated drift, i18n parity. Не публиковать Playwright traces/videos/HTML с чувствительными данными; synthetic fixtures, controlled artifact access and retention.

| Gate | Проверяемое условие выхода R3 |
|---|---|
| R3Q-01 Inventory | 100% обязательных BSR/action mapped или explicit blocker; все активные/staged операции и записи страниц классифицированы, zero orphan/duplicate |
| R3Q-02 Build | Clean install/codegen/typecheck/lint/build PASS; reproducible locked dependencies; no generated drift |
| R3Q-03 Transport | URL-specific root/prefix/hostile origin, wire JSON/204/binary, auth adapters PASS |
| R3Q-04 Security | Реальный Native session/CSRF/tenant/RBAC, context fencing, stale response, revoked access PASS |
| R3Q-05 Components | Shared primitives, accessibility, 3 locales, responsive test matrix PASS |
| R3Q-06 Recovery | Version, idempotency, unknown-outcome, no duplicate/no-effect oracle для выбранного реального среза PASS |
| R3Q-07 Browser | Обязательные эталонные срезы approved, actual browser+backend execution PASS; mandatory gaps не скрыты |
| R3Q-08 Evidence | Current exact SHA, run/job/attempt, test IDs/counts, artifact SHA-256/CRC, applicable backend evidence и manifest verified |
| R3Q-09 Scope | Нет открытых блокирующих P0/P1 для foundation; остаточные R4–R8 items классифицированы, staged/production HOLD |

Для R3Q-01 mapping с blocker допустим как честный результат инвентаризации, но обязательный foundation blocker не позволяет R3Q PASS. Required skip, отсутствующее evidence, stale SHA, непроверенный artifact или mandatory test failure → HOLD. Нельзя считать push diagnostic заменой strict admission. Exact-SHA `workflow_dispatch` запускается на актуальном `base_dev` с `require_release=false` для qualification, когда необходимые backend gates завершены; explicit release request — отдельная политика, не менять/обходить её. При отсутствии доступа к dispatch фиксировать BLOCKED и действие авторизованного оператора. `R3_FOUNDATION_READY` — только scoped решение по R3 после фактического выполнения всех gates; не `FRONTEND_READY`, не production admission, не автоматическая смена FAS/BSR.

### 13.1 Evidence manifest (предлагаемый формат)

`rm-fe-r3-qualification-manifest.json`: schemaVersion, frontendSha, backendSha, branch, dependencyLockDigest, activeOpenApiDigests, matrixDigest, profile, testedOrigins (без секретов), browserVersions, requiredCaseIds, actual case outcomes, tests total/pass/fail/error/skip, run/job/attempt, artifact IDs/URI/digests, source evidence refs, URL compliance, findings, gate decisions, limitations, productionReleaseGate=HOLD unless independently authorized. Суммы пересекающихся test executions не выдавать за уникальные сценарии. ZIP hash/CRC и XML/JSON проверять по реально скачанным bytes, не только по metadata/log. Отдельные qualification и release statuses. FAS — только canonical register; per-operation promotion при доказанной применимости с exact accepted SHA. BSR closure требует всех нормативных семантических вариантов, не одного успешного browser flow.

## 14. Порядок реализации и зависимости

| Инкремент | Предшественники | Выходной артефакт / решение |
|---|---|---|
| R3.0 | Current HEAD, FE-BPA/BSR/FAS/URL | Registry + matrix + gap disposition |
| R3.1 | R3.0 architecture/route subset | App shell + tokens + route registry |
| R3.2 | R3.0 reviewed contracts | Generated client + URL transport + drift checks |
| R3.3 | R3.1, R3.2 | Session/CSRF/tenant lifecycle |
| R3.4 | R3.0, R3.3 | Permission/action policy + navigation |
| R3.5 | R3.1, R3.2 | Shared UI/forms/tables/cards |
| R3.6 | R3.2, R3.3, R3.5 | Error/recovery layer + test protocol |
| R3.7 | R3.1, R3.5 | Responsive and i18n qualification |
| R3.Q | Все предшествующие и применимый backend evidence | Actual CI, manifest, signed decision |

Независимые work items допускаются параллельно (например R3.1/R3.2, R3.4/R3.5), но запись в shared paths serial/expected SHA. Перед стартом каждого инкремента перечитать live roadmap §34 и предыдущие результаты; не объявлять `gaz done` по плану без факта. Не выполнять production deployment.

## 15. Definition of Done инкремента

Каждый increment: (1) согласован scope/IDs и parent SHA; (2) source/contract/security/URL parity; (3) реализованный code и tests с documented N/A; (4) реальный результат тестов и ссылка на run/job/attempt/artifact; (5) matrix/FAS links актуальны; (6) findings и known limitations; (7) non-force commit в согласованный checkpoint; (8) следующий точный блокер/действие. Различать IMPLEMENTED, QUALIFICATION_PENDING, QUALIFIED, BLOCKED. Не повышать FAS и Page status автоматически. Для страниц использовать существующую цепочку DESIGNED → API_MAPPED → API_CANDIDATE → API_QUALIFIED → UI_IMPLEMENTED → UI_QUALIFIED → E2E_QUALIFIED → FRONTEND_READY; axes contract/backend/UI evidence хранить независимо, даже если candidate UI реализован раньше API qualification. Полный Page DoD §27 FE-BPA сохраняется.

## 16. Результирующие материалы и принятие

Поставить исходный frontend/или изменения существующего пакета, lockfile, architecture decision log, generated client + generation manifest, controller/page/action/BSR registry + verifier, shell/design primitives, security/recovery adapters, i18n, тесты и CI evidence, README (local HTTPS startup/test commands без production secrets), qualification report и handoff для R4/R5/R6. Все proposed artifact paths/численные UX цели/инструменты являются defaults, подлежат сверке с существующим кодом и утверждению, не заменяют нормативных документов.

В финальном отчёте указать: actual HEAD и source baseline, counts active/staged/owner-only, page/view/action/BSR denominators и mapped/blocked/qualified counts, перечень изменённых файлов, actual CI, evidence checksums, URL/security/tenant и browser test results, unresolved P0/P1/P2, backend/FAS applicability, exceptions, owner decision и next increment. Ответственные за frontend и QA принимают foundation evidence, backend/FAS owner подтверждает applicable backend scope, владелец продукта принимает R3.Q. В отсутствие назначенных reviewers статус `AWAITING_APPROVAL`, не PASS от имени владельца.

**Следующий пакет после R3.Q:** R4 Business Pages (сначала утверждённый коммерческий vertical slice), затем R5 Operations, R6 QR Commerce, R8 Integrated QA; R7 ONBOARD — по самостоятельному gate. Feature Freeze, staged admission и Production HOLD сохраняются независимо от готовности foundation.

---

## Приложение A. Controller-to-Page примеры для первого reconciliation

Все API paths ниже относительны к `/api/v1/tenants/{tenantId}`; использовать actual reviewed operationId и DTO. UI routing — предложение, не текущий runtime frontend.

| Page IDs | HTTP method/path suffix | Operation ID | Применение |
|---|---|---|---|
| SAL-P03 | POST `/sales/orders` | createSellerManualOrder | Форма ручного заказа |
| SAL-P07 | GET `/sales/orders/{orderId}/events` | getSellerOrderEvents | Вкладка истории |
| SAL-P04 | POST `/sales/orders/{orderId}/confirm` | confirmSellerOrder | Диалог подтверждения |
| SAL-P05 | POST `/sales/orders/{orderId}/cancel` | cancelSellerOrder | Диалог отмены |
| SAL-P06 | POST `/sales/orders/{orderId}/fulfill` | fulfillSellerOrder | Допустимое STANDARD исполнение |
| INV-P17 | GET `/inventory/reconciliation/positions/{locationId}/{itemId}` | inspectInventoryReconciliationPosition | Карточка позиции |
| INV-P17 | GET `/inventory/reconciliation/positions` | scanInventoryReconciliationPositions | Диагностика, keyset |
| INV-P18 | POST `/inventory/reconciliation/runs` | startInventoryReconciliationRun | Запуск |
| INV-P18 | GET `/inventory/reconciliation/runs` | listInventoryReconciliationRuns | Реестр |
| INV-P18 | GET `/inventory/reconciliation/runs/{runId}` | getInventoryReconciliationRun | Reopen |
| INV-P18 | POST `/inventory/reconciliation/runs/{runId}/advance` | advanceInventoryReconciliationRun | Checkpoint |
| INV-P18 | POST `/inventory/reconciliation/runs/{runId}/fail` | failInventoryReconciliationRun | Допустимый отказ |
| INV-P18 | GET `/inventory/reconciliation/runs/{runId}/findings` | listInventoryReconciliationFindings | Findings |

GAZ acceptance для этих 13 операций остаётся отдельной. Никаких 13 отдельных UI URL не требуется.

## Приложение B. Команда для реализации

> RM-FE-BPA-R3.0 — Frontend Inventory & Controller-to-Page Reconciliation. Прочитать живой HEAD `base_dev`, RM-FE-BPA-R1 §34, AGENTS.md, FAS, BSR и URL standard. Найти существующий frontend и generators, пересчитать active/staged contracts и все page/action IDs. Подготовить детерминированную матрицу и валидатор, зафиксировать реальное evidence и blockers. Не вводить новые backend APIs, не активировать staged/production, не инвалидировать текущий GAZ SHA без согласованного checkpoint. После R3.0 переходить к R3.1/R3.2 только по подтверждённым границам. Не заявлять PASS без выполнения.
