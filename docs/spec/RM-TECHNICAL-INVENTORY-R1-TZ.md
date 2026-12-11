# RM-TECHNICAL-INVENTORY-R1 — единая инженерная база знаний Backend → Frontend

**Техническое задание v1.0 | 2026-12-11 | WORKING CANDIDATE — реализация и квалификация не выполнены.**

Репозиторий: alimbetov/RM. Ветка: base_dev. Baseline инвентаризации: 566b15db5804b74a72079e36409c34b13f6eff99. Целевой владелец стандарта — архитектор RM; владельцы доменов, security, QA/FAS и frontend отвечают за свои части. Назначение ответственных и спорные решения — владельцу продукта.

## 1. Проблема и цель

RM содержит большую взаимосвязанную систему контроллеров, DTO, Spring Security, owner services, SQL-инвариантов, событий и сценариев. История отдельных чатов и отчётов не может служить полной технической памятью. Ручная повторная инвентаризация создаёт риск забытых операций, повторных исправлений, расхождения frontend с backend и ошибочного переноса исторической квалификации на новый SHA.

Создать **воспроизводимую, версионируемую, инкрементальную техническую базу знаний проекта**, которая по каждому контроллеру, операции, DTO, правилу доступа и обязательному бизнес-процессу отвечает:

- Что существует в исходниках и какие профили включают маршрут?
- Кто может выполнить действие, над каким объектом, при каком состоянии и при каких совокупных правах?
- Какие фактические request/response и ошибки получает frontend?
- Какие данные позволяют пользователю найти, открыть, изменить, повторно открыть и восстановить объект?
- Какой owner service выполняет команду, какие транзакционные эффекты и инварианты гарантирует?
- Какие доказательства действительно исполнены, к какому SHA применимы и что требуется проверить после изменения?
- Что конкретно остаётся сделать для полного выполнения утверждённого бизнес-процесса через frontend?

Цель не в создании ещё одного CRUD-реестра. Итог — техническая трассировка Controller → HTTP → DTO → Security → Owner → Persistence → Business Scenario → Frontend → Evidence и возможность продолжить работу с любого сохранённого контрольного пункта без памяти диалога.

## 2. Границы, источники истины и совместимость

Это развитие RM-FE-BPA-R3.0 и FAS-FINAL, а не замена существующих стандартов и не новое разрешение на изменение gates. Применять AGENTS.md, Feature Freeze, утверждённые 59 обязательных BSR и ранее одобренные расширения.

| Область | Источник истины |
|---|---|
| Фактические HTTP handlers, DTO, профили | Java исходники и фактический Spring MVC/Jackson export |
| Security admission | Spring Security chains, explicit matchers, filters, actor resolver, owner policy и транзакционные fences |
| Согласованный API contract | docs/api/, frozen route inventories, отдельно staged contracts |
| URL | RM-URL-STANDARD-R1, ApiRoutes и существующие resolvers |
| Бизнес-правила | RM-CORE-FUNCTIONAL-CLOSURE-R1, RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION, утверждённые доменные спецификации |
| UI scope | RM-FE-BPA-R1, RM-FE-BPA-R3-TZ-v1.1, существующие WP/page/action IDs и RM UI Kit |
| FAS acceptance | Единственный docs/reviews/RM-FAS-AUDIT-REGISTER.md |
| Фактическое исполнение | Exact-SHA manifests, CI run/job/attempt, проверенные артефакты, testcases и owner oracles |
| Очередь разработки | fe-ready-r1-workqueue.json и существующий GAZ roadmap; проекции не становятся нормативными реестрами |

При расхождении источников записать finding и фактические наблюдения отдельно; не «исправлять» несовпадение автоматическим изменением security, OpenAPI или BSR. Отсутствие FAS записи не означает отсутствие реализации. Не придумывать API для внутренних сервисов, не включать staged routes и не расширять MVP (Finance settlement, Marketing, Subscription и другие неутверждённые направления). ONBOARD имеет отдельный gate. Никакой параллельной canonical FAS, BSR, RBAC или OpenAPI базы.

## 3. Исходный измеряемый baseline

Проверены историческая matrix v0.4, frozen inventories и канонический FAS на baseline. Это стартовые контрольные значения, не постоянные hardcoded цели и не свежая runtime-квалификация.

| Метрика | Baseline |
|---|---:|
| Java controllers | 73 |
| Active HTTP operations | 378 = 361 Native + 17 non-Native |
| Staged management operations | 13 = Reporting 5 + EVT 8 |
| Общие structural bindings | 391 |
| Active authored OpenAPI files | 19 |
| Canonical FAS operations | 106 = 93 active + 13 staged |
| Active без индивидуальной FAS записи | 285 |
| Controller-level FAS records | 10 |
| Required BSR | 59 |
| Workplaces / view records | 13 / 223 |
| Views с action candidates / остаток | 181 / 42 |
| Historical direct permission reviews (partial) | 66 |
| Historical Native OPEN without direct review | 195 |
| Historical UI-qualified actions | 0 |

R1A–E: IAM 75, Organization 12, Catalog 15, CRM 61, Storefront 23 — 186 active, из них 17 зарегистрированы исторически, 169 без индивидуальной записи. Группировка по Java owner package; бизнес-домен может пересекать несколько пакетов. Текущие 378 и 391 должны пересчитываться при утверждённых изменениях scope.

Историческая controller-api-page-matrix-v0.4.json сохраняется неизменной как baseline, не как current evidence. Её исходное воспроизведение зависит от внешних архивов. R1 устраняет этот недостаток.

## 4. Архитектура технической базы знаний

Предпочтение: файловый version-controlled registry и детерминированные проекции, без новой runtime БД, microservice, vector database или обязательного внешнего AI. Использовать существующие exporter, тесты, скрипты и manifest pipeline. Полный snapshot и incremental diff должны воспроизводиться из pinned inputs; ручные семантические решения сохраняются отдельно от generated output.

Предлагаемая структура (после проверки пересечений с R3.0 и существующими генераторами; не заводить дубли):

    docs/technical-inventory/
      README.md
      schema/                       # versioned JSON Schema
      inputs/                       # provenance / ссылки на authoritative inputs
      review/<domain>/              # ручные source/security/business reviews
      decisions/                    # ссылки на утверждённые scope decisions
      findings/<domain>/            # ссылки на existing finding IDs
      snapshots/                    # компактный latest index/manifest
      checkpoints/                  # пакет, статус, остаток, next action
    scripts/qualification/          # расширение existing tooling
    target/rm-technical-inventory/  # generated full graphs, diff, reports, CI artifacts

Крупные generated snapshots допускается хранить как CI artifacts с checksums; Git должен содержать достаточные source inputs, versioned schema, stable IDs, ручные reviews, команды генерации и checkpoints. Воспроизведение не должно требовать чата, удалённого неархивированного prompt или неопределённого внешнего файла. Если evidence expired, сохранить ссылку, digest и статус UNAVAILABLE; не подменять оригинал новым PASS.

Модель графа: Controller, Operation, DtoType, DtoField, SecurityRule, Actor, PermissionPredicate, ResourceScope, OwnerMethod, TransactionInvariant, BusinessScenario, ScenarioVariant, Workplace, Page, Action, EvidenceRef, Finding, Decision, SourceFingerprint. Связи many-to-many; для каждого обязательного типа определить JSON Schema, cardinality и обратную трассировку.

Canonical key операции: normalized METHOD + application path template; transport/profile — отдельные dimensions с явным admission. Не объединять разные Native/OIDC routes по смыслу. Stable operationId, handler FQCN#signature, alias/rename history. Коллизия или неоднозначность → finding, не молчаливое объединение. Идентификатор DTO: FQCN и wire schema revision, не простое имя. Различать route key и operationId, не считать смену имени новой бизнес-функцией.

## 5. Инвентаризация контроллеров и HTTP

Для каждого контроллера: module, business domain, FQCN, source path/blob, class/method mapping, bean/profile conditions, dependencies, owner services, operation set, active/staged/support classification, controller findings и derived readiness. Сканировать фактические annotations и runtime mappings; учитывать inheritance, class prefixes, composed annotations, parameter placeholders и conditional beans. Не считать наличие .java файла гарантией доступности маршрута.

Для каждой операции обязательны:

| Группа | Поля |
|---|---|
| Identity | stable key, operationId, controller, handler, owner, source refs, applicable profiles |
| HTTP | method, path, path/query/header/cookie inputs, request/response content types, success status, response headers |
| Contract | authored OpenAPI file + JSON pointer, runtime export pointer, schema refs, compatibility/drift disposition |
| DTO | request/response graph, validation, enum, nullable/required, default, read/write-only, exposure disposition |
| Security | chain/filter/matcher, transport, actor, tenant/object scope, full predicate, lifecycle, revocation |
| Business | preconditions, owner call, transaction, invariants, effects/events, version/requestKey, replay/rollback/recovery |
| Frontend | workplace, page/action IDs, discover/reopen/history, refresh, error recovery, dependency/action admission |
| Evidence | existing FAS ref, BSR variants, source/runtime/UI evidence status, finding refs, exact provenance |

У каждого поля должен быть источник либо явное UNKNOWN / NOT_APPLICABLE с причиной. Запрещены пустые заглушки PASS, предположительные permissions или автоматически «готовые» UI actions.

Сверять Native/non-Native inventories, staged contracts, runtime mapping, security admission и OpenAPI отдельно по каждому profile set. Unbound route, orphan security matcher, duplicate method/path, unexpected enablement, path/status/content mismatch — finding. Новые маршруты допустимы только для подтверждённого утверждённого бизнес-gap по действующему API change checklist.

## 6. Полная DTO / wire инвентаризация

Собирать recursively Java records/classes, вложенные DTO, коллекции/maps, generics, pagination envelopes, request/response asymmetry, Jackson naming/aliases, enum values, validation groups, min/max/size/pattern, nullable vs absent, required/default, format UUID/date/time/decimal, precision, binary/multipart, content disposition, headers и error bodies.

Сопоставлять реальные Java types, application Jackson serialization/deserialization, Bean Validation и authored OpenAPI 3.1. Java enum не всегда совпадает с JSON wire; проверка реальной сериализацией. Запрещено скрывать drift посредством any, unknown cast, generic Map или произвольной optional-модели в generated TS. Для legitimately open value обосновать контракт. Изменения nullable/enum, числа или scale, required, security, error code, pagination, timestamps считать compatibility-sensitive.

Классифицировать public/private/sensitive/secret поля, owner-only fields, маскирование, логирование, кэширование, exposure inventory. Не сохранять реальные токены, cookies, password/proof, персональные данные или ключи в registry, fixtures и артефактах. Frontend не получает persistence entities, storage credentials, internal URLs, raw diagnostics.

По ошибкам: HTTP status + stable Problem.code + тип/headers + recoverability + frontend reaction. Учитывать 400/401/403/404/409/429/503 и реально применимые другие ответы, no-store, Retry-After, empty responses, binary failure. Не превращать неизвестную 500 в business conflict и не обещать JSON для каждого transport failure без доказательства. Проверить existing scripts/qa/audit_error_contracts.py.

## 7. Security inventory: от ingress до commit

Не ограничиваться @PreAuthorize или названиями ролей. Регистрировать полный путь:

1. Ingress / canonical origin / context path / profile.
2. Spring Security chain order, method/path matcher и deny-by-default.
3. Native cookie session, CSRF_ONLY, public/capability, OIDC commercial/binary и иные фактические admission modes; issuer/audience/expiry для OIDC, Origin/CSRF для applicable unsafe Native routes.
4. Verified actor, membership, tenant context, object owner, warehouse/location, subject/recipient, role/permission conjunction/disjunction и conditional rules.
5. Lifecycle guards (active/suspended/archived/closed и т.п.), права в момент команды, transaction/lock order при concurrent revoke, no-effect при отказе.
6. Response exposure, resource link reauthorization, cache/control и audit effects.

Представлять permission predicate структурой AND/OR/conditional, scope и источником (FQCN#method/blob/line). Частичный source review помечать PARTIAL, не автоматически COMPLETE. Не использовать frontend роли как источник полномочий. Effective access может управлять видимостью/доступностью кнопки, но backend повторно проверяет полномочия.

Security test matrix per applicable operation: authorized actor; anonymous/invalid session; invalid token/transport substitution; missing CSRF/hostile Origin; missing permission; wrong tenant; foreign object/warehouse; stale/revoked grants; invalid lifecycle; denied action no effect; обе допустимые последовательности concurrent revoke/commit. Для публичных/токенных операций — соответствующие anonymous positive, invalid/revoked capability, disclosure checks. Неприменимость с конкретным обоснованием, не искусственный тест всех комбинаций.

Любое изменение chain/matcher/filter/owner policy должно помечать затронутые операции и связанные страницы, BSR и controller acceptance для повторной проверки применимости.

## 8. Полнота бизнес-процесса и frontend sufficiency

Проверять не только CRUD и не только наличие endpoint. Для каждого утверждённого процесса определить actor, trigger, data prerequisites, start/end state, variants, expected business result и independent persisted oracle.

Типовой жизненный цикл (применимые этапы):

    discover/search → list/filter/page → detail → authorized command
    → persisted transition/owner effect → reopen/refresh → history/audit
    → retry/conflict handling → recovery/terminal state

Для каждого BSR/extension указать ordered steps, operation keys или internal owner calls, frontend page/action IDs, required DTO fields, role/permission predicates, state transitions, invariants, branches, error/no-effect и evidence refs. UI-only step и internal-only process имеют обоснованную disposition, не выдуманный API. Multi-domain workflow не оркестрировать из браузера последовательностью необратимых команд, если owner transaction обязана обеспечивать атомарность.

Обязательные классы сценариев: успешный путь; discovery/reopen; invalid input; denied actor/object; stale version; duplicate/replay; concurrent commands; rollback/no partial effect; recovery/restart/lost response; audit/history and irreversible outcomes; applicable integration faults. Для каждой комбинации определять необходимость по нормативному BSR, не обещать полный Cartesian product.

| Срез | Проверяемый бизнес-результат |
|---|---|
| IAM + Organization | Регистрация/сессия/tenant, сотрудник, роли, склад, отзыв доступа и продолжение допустимых операций |
| CRM | Поиск/создание/контакт/договор/взаимодействие/согласие/история, scoped customer context |
| Catalog + Storefront | SKU/группы/цены/публикация/QR/архив и неизменность ранее совершённых сделок |
| Sales + Inventory | Заказ/подтверждение/резерв/отмена/списание, история и отсутствие oversell |
| Picking + Handover + Returns | Физическая сборка/выдача/возврат/карантин, recovery и эксклюзивность |
| Tasks + Radar | Assignment/lifecycle/manager calendar, revocation, CRM-linked tasks и recovery |
| Files + FX + Intelligence + Reporting + EVT | Бинарные права и scan, валютная политика, достоверность метрик, отчёты/уведомления; gated features отдельно |

Это примеры приоритетных срезов, не новые нормативные сценарии. 59 BSR сохраняются. Отдельно учитывать cross-domain, KMS, audit, scheduler, COMMON, GEO и прочие supporting/internal компоненты. Полный бизнес-процесс считается достаточным только после семантической проверки всех применимых шагов, а не по количеству routes или FAS records.

## 9. Frontend inventory и Action Admission

Сохранить 13 workplaces, существующие 223 view records и stable IDs. Тип view: route/tab/panel/dialog/wizard/support/owner-only. Для каждой страницы: purpose, actor(s), route, required data, queries, commands, conditional availability, loading/empty/error/denied states, deep link, pagination/filter, refresh and cache invalidation, read-after-write, history/recovery, localization/a11y, affected BSR.

Каждое действие связывается с operation(s) или обоснованным client-only behavior. Alternative transport не создаёт дублирующую кнопку. Support, staged, internal, decision required имеют explicit disposition. Кандидатные 378 action IDs не означают, что все разрешены к активации.

Переиспользовать React/TypeScript strict, existing RM UI Kit, typed clients из reviewed OpenAPI, same-origin transport, tenant-aware query keys, explicit auth/CSRF, approved URL policy. Не хранить credentials/token в generated inventory. Не придумывать бизнес-состояния и не генерировать UI из DB tables. Для mutations определить version/requestKey, duplicate submit, uncertain response, state re-fetch и safe retry. Не включать действия на основании статического match или наличия endpoint.

Action admission requires reviewed wire, full effective owner policy, applicable accepted FAS, actual browser/HTTP evidence и existing feature gate. Unknown → disabled. Development shell/design/codegen в qualification-only режиме может идти параллельно, без расширения прав и production activation.

## 10. Состояния, доказательства и запрет ложной готовности

Хранить независимые оси статуса, не единый ручной процент:

- structural: DISCOVERED / MATCH / DRIFT / UNKNOWN;
- contract: CANDIDATE / REVIEWED_DOCUMENT / NEEDS_REWORK;
- security: NOT_REVIEWED / PARTIAL / REVIEWED / NEEDS_REWORK;
- business: MAPPED / PARTIAL / VERIFIED_VARIANTS / GAP;
- execution: NOT_RUN / QUEUED / RUNNING / PASS / FAIL / CANCELLED / SKIPPED / UNAVAILABLE;
- FAS: NOT_REGISTERED / HISTORICAL_REGISTERED / APPLICABILITY_REVIEW / ссылка на accepted canonical record;
- frontend: NOT_RUN / QUALIFICATION_ONLY / verified action admission по действующим правилам;
- release: проекция существующего admission, не самостоятельный GO.

EvidenceRef: repository, branch, source/execution SHA, workflow/run/job/attempt, trigger, test class/method/case/variant, status, artifact URI/id, SHA-256, XML digest при применимости, provenance verification, scope, limitations, reviewed dependency fingerprints. Отдельно source-reviewed и actually executed. Test assertion должен соответствовать варианту; имя теста не является доказательством. Проверять ZIP integrity, named unskipped cases, owner oracle и actual exact-SHA manifest по существующей процедуре. Исторические записи не становятся current PASS после merge/rebase/docs-only push. Переиспользование только по правилам FAS и с проверенной applicability; не ослаблять strict fresh admission.

Controller-level и BSR acceptance выводятся независимо. Только canonical FAS может регистрировать AUDITED. Пустая evidence list, unknown или cancelled не дают PASS. Staged FAS != activation. Не выводить общий «90% готовности» без отдельного знаменателя и методики.

## 11. Incremental change detection и техническая память

Сохранять reviewed source fingerprints по фактическим blobs и semantics: controller, DTO recursive closure, security config/filter, owner service, relevant dependent methods, transaction SQL/migrations, OpenAPI, normative BSR, test sources и workflow/evidence policy. При невозможности точной dependency closure консервативно расширять affected scope, не считать отсутствие diff доказательством применимости.

На новом HEAD:

1. Считать live SHA и tree; проверить schema version и checkpoint.
2. Построить свежую inventory из исходников и runtime export там, где доступно.
3. Сравнить stable keys, blobs, contracts и edges. Выдать ADDED/REMOVED/CHANGED/UNCHANGED/UNKNOWN и impact report с affected pages/actions/BSR/evidence.
4. Сохранить ручные review и rationale неизменённых записей, пометить изменившуюся/неопределённую применимость. Не затирать исторические доказательства.
5. Открыть только обоснованный residual work queue; выполнять fixes, tests, evidence acceptance по действующим gates.
6. Атомарно сохранять checkpoint после каждого пакета с SHA, done/open/blocked, finding IDs, evidence refs, next action и ограничениями.

Параллельные чаты/разработчики: reread current HEAD and shared blobs, merge only intended records, non-force expected-SHA commit; при конфликте перечитать и объединить. Не переписывать canonical register и roadmap чужими устаревшими копиями. Данные сортировать по stable keys, не включать wall-clock time в deterministic content; timestamp execution metadata отдельно.

Checkpoint должен позволять новой сессии за один начальный read получить current SHA, scope, counters, changed impact, current evidence, top P0/P1 и следующий конкретный пакет. Запросы «покажи все API для страницы», «кто имеет доступ», «что блокирует BSR», «какие тесты/DTO затронуты коммитом» обслуживаются локальными projections/CLI без обращения к памяти AI.

## 12. Генератор, CI и проверяемость

Предлагаемые команды (имена подлежат reconciliation с существующим tooling; пока не реализованы):

    python3 scripts/qualification/rm_inventory.py collect --ref <SHA>
    python3 scripts/qualification/rm_inventory.py validate --snapshot <path>
    python3 scripts/qualification/rm_inventory.py diff --base <SHA> --head <SHA>
    python3 scripts/qualification/rm_inventory.py report --domain IAM
    python3 scripts/qualification/rm_inventory.py trace --bsr CORE-IAM-01

Не создавать отдельный тяжёлый PostgreSQL suite, дублирующий существующие. Переиспользовать NativeOpenApiQualificationExport, actual route/security inventories, existing non-Native/staged qualification, error audit, FAS/Exact-SHA manifest pipeline. Offline source-only collect must explicitly mark unavailable runtime data; runtime reconciliation uses actual Spring context. Не выдавать static reflection за реальный runtime business proof.

CI rollout: shadow/advisory first, deterministic output and runtime/cost measurement; после независимой квалификации и owner approval — включение структурного drift validation в существующие gates. Не заменять mandatory workflows или текущую оптимизацию Maven. Не блокировать CI на исторических известных semantic gaps без согласованного transition plan; новые silent omissions и unintended exposure должны выявляться. Проекция statuses fail closed для UI независимо от advisory rollout.

Verifier tests: duplicate route/ID, removed/missing page or BSR reference, stale fingerprints, security drift, DTO enum/nullability change, orphan matcher, staged leakage, wrong-SHA/attempt/artifact, skipped case, incomplete source coverage, unknown profile, forged evidence, corrupt schema, unknown fields, output determinism, parallel merge conflict, credential leakage, alias/rename. Negative fixture обязана показать отказ/explicit finding, не просто happy path.

## 13. Отчёты и рабочий интерфейс аудита

Генерировать из одного snapshot:
- module/controller matrix: discovered/active/staged, contract/RBAC/DTO findings, FAS reference counts, affected pages;
- operation/DTO/security details с source links;
- BSR/variant coverage и missing lifecycle steps;
- frontend page/action blockers и допустимые qualification slices;
- impact report между SHA, prioritized queue и компактный checkpoint;
- evidence applicability report, список unavailable archives и exact-SHA status.

Метрики: controller count, active/staged operation count, DTO graph nodes/fields, complete vs partial security review, reviewed contracts, actual execution, historical FAS/current applicability, controller-level records, BSR variants and qualified pages/actions. Для каждого счётчика определять denominator и метод дедупликации. Не считать historical matrix binding count покрытием runtime.

Первая версия — markdown/JSON/CLI; отдельный защищённый developer dashboard возможен только после согласования, без публичного diagnostic endpoint и раскрытия permission internals или приватных данных.

## 14. Пакеты реализации

| Пакет | Результат | Приоритет |
|---|---|---|
| INV-R0 | Read live sources, architecture decision, reconcile existing R3.0, freeze schema/IDs, baseline manifest | P0 |
| INV-R1A | Deterministic controller/route/profile inventory, active/staged/non-Native crosswalk, drift verifier | P0 |
| INV-R1B | Recursive DTO/wire/validation/error inventory, schema drift and typed client candidate classification | P0 |
| INV-R1C | Security predicate/tenant/object/warehouse/revocation inventory, IAM pilot and negative matrix | P0 |
| INV-R2A | Owner service/transaction/invariant links, BSR variants and UI lifecycle; pilot IAM→Organization | P0 |
| INV-R2B | Catalog/Storefront + CRM cross-domain slice, extend R1A–E queue | P0 |
| INV-R2C | Sales/Inventory/Picking/Handover/Returns, Tasks/Radar and remaining modules; 59 BSR reconciliation | P0 |
| INV-R3 | Evidence projection, exact-SHA applicability, impact analysis, checkpoint/resume, reports | P0 |
| INV-R4 | Shadow CI, deterministic/negative qualification, performance and security review | P0 |
| INV-R5 | Typed frontend action admission handoff, existing R3.0Q/R1Q reconciliation, separate release decision | P0 |

Пакетная реализация разрешена в base_dev без ожидания каждого промежуточного CI по существующим правилам. Не объявлять INV-Rn accepted до actual qualification. R0 Maven stability и FE-READY R1A–E продолжаются; inventory должен уменьшать их повторный аудит, а не заменить их или остановить независимую работу.

## 15. Definition of Done и критерии приёмки

Inventory STRUCTURAL complete: 100% обнаруженных controller operations и profiles reconciled/explicitly classified, включая baseline 391 bindings; ноль unexplained duplicate/dangling/missing routes. 100% DTO refs и security rules mapped либо explicit unknown with finding. 100% 223 view records and 59 required BSR mapped to explicit disposition, variants and owner flow; не считать это доказанной полнотой.

Inventory REVIEW complete: для каждого in-scope route complete applicable contract/security/owner policy и business semantic review, либо открытый blocker. Все mandatory lifecycle gaps имеют finding, priority, owner and next action. No unclassified unknowns; unresolved mandatory gaps keep admission HOLD. Показатели меняются вслед за утверждённым scope.

Inventory ENGINEERING accepted: два независимых запуска на одинаковых inputs дают одинаковый canonical output; drift/negative tests PASS; новый checkout воспроизводит inventory без memory чата; проверка изменения DTO, grant и owner method показывает корректный impact; checkpoints позволяют продолжить незавершённую работу; historical evidence remains historical; нет утечки секретов.

Business/frontend acceptance: только по действующим FAS, BSR, R3.0Q/R3Q и exact-SHA gates; все применимые required scenarios verified, accepted evidence and browser tests. Inventory acceptance само по себе не равно controller/feature/production acceptance. Ни одна staged операция не активируется автоматически.

## 16. Пример будущей записи (не новый контракт и не утверждение квалификации)

    operationKey: POST /api/v1/iam/auth/login
    operationId: rmNativeLogin
    handler: kz.rm.iam.IamAuthController#login
    scope: ACTIVE_CONTRACT
    admission: CSRF_ONLY
    requestDto: IamAuthController.LoginRequest
    successStatus: 204
    security: {origin: required, csrf: required, actor: public-auth-attempt}
    owner: NativeAuthHttpAdmission#login → NativeSessionService#login
    errorExample: {status: 429, code: AUTH_RATE_LIMITED, retryAfter: "60"}
    contractRef: docs/api/rm-native-auth-v1.openapi.json
    findingRef: FE-READY-AUTH-001
    frontend: resolve existing page/action IDs from reviewed matrix
    sourceReview: PARTIAL
    currentRuntime: NOT_ASSERTED
    fas: NOT_REGISTERED
    featureAdmission: QUALIFICATION_ONLY

Полная запись обязана содержать проверенные source refs, DTO graph, all applicable errors, security predicates, BSR variant refs и evidence. Этот пример описывает существующую операцию и недавно исправленный candidate contract; он не заменяет runtime test.

## 17. Правило возобновления аудита

Перед любым новым пакетом inventory/GAZ/FAS читать live HEAD, актуальный generated index (или построить его), checkpoint, FAS register и existing roadmap. Не начинать с нуля, не переносить устаревшие claims, не дублировать уже принятые тесты без причины. Сначала фиксировать найденный gap, затем минимальный repair и actual evidence. После пакета сохранять изменённые records, scope, результаты, ограничения, next priority.

На дату данного ТЗ: implementation NOT_STARTED, Feature Freeze ACTIVE, FAS 106 unchanged, Production HOLD. Изменений Java, API, security, DTO, CI gates, feature activation или FAS acceptance этим документом не производится.
