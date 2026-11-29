# RM-XD-R1 — User Process First · Cross-Domain Functional Consistency & Qualification

**Repository:** alimbetov/RM · **Branch:** base_dev · **Source baseline:** `ea611a87a98e5ca7deb25dd15233a7e6d85a4422`  
**Revision:** R1.0 · **Date:** 2026-11-29 · **Status:** OWNER-REQUESTED AUDIT SPECIFICATION / PROCESS INVENTORY CANDIDATE / NOT_RUN / PRODUCTION HOLD.  
**Decision:** пользовательский процесс является первичным слоем функционального проектирования и аудита; межмодульные взаимодействия выводятся из его шагов, вариантов и наблюдаемых результатов. Не является разрешением на расширение MVP, изменение runtime, новый release gate или утверждением готовности.

## 1. Цель и нормативы

Доказать, что RM выполняет полный пользовательский процесс, включая результат для человека, переходы между ролями, отрицательные ветви, восстановление, историю, безопасность и последствия для связанных доменов. Проверять не только существующие методы, но и отсутствующие бизнес-действия, чтение результата и обратную связь. Не подменять пользовательскую ценность количеством CRUD, классов, тестов или покрытием строк.

Приоритет: [Platform Standard R2](../architecture/RM-PLATFORM-STANDARD-R2.md) → [MVP Freeze и явные CR](../strategy/RM-MVP-CLOSURE-FREEZE-R1.md) → утверждённые domain DEC/spec → действующие BSR/IE/FX/Radar/Reporting gates → [SFC](RM-SFC-INDEX.md) и настоящий метод аудита. При конфликте сохранить строгую безопасность и зафиксировать DECISION_REQUIRED.

Рабочие источники: [SFC Cross-domain](RM-SFC-CROSS-DOMAIN-R1.md), [Master Scenario Registry](RM-USER-SCENARIO-MASTER-REGISTRY-v1.json), [BSR](RM-BSR-R1-SERVICE-SCENARIO-QUALIFICATION.md), [BSR Traceability](RM-BSR-R1-TRACEABILITY-R1.1.json), [Service Capability Matrix](RM-SERVICE-CAPABILITY-MATRIX-v1.json), [Gap Register](RM-FUNCTIONAL-GAP-REGISTER-v1.json), [12-pass](RM-SERVICE-12-PASS-REVIEW-PROTOCOL-R1.md), [Execution DAG](RM-INTELLIGENT-COMMERCE-EXECUTION-DAG-R1.md), [CRM journeys](../strategy/RM-CRM-SERVICE-JOURNEY-REGISTRY-v1.json), [Dual Product](../strategy/RM-DUAL-PRODUCT-CAPABILITIES-R1.json), [Inventory Radar/EVT](RM-RADAR-EVT-INVENTORY-R1.md), [Reporting integration](RM-REPORTING-RADAR-EVT-INTEGRATION-R1.md), [EVT IE-06](RM-EVT-IE06-MULTI-DOMAIN-ADMISSION-R1.md).

Существующие 59 обязательных BSR, исторические 64 overlays/records, 383 master records, 75 R3 и отдельные qualification scopes не менять. 383 — число записей индекса, не число уникальных процессов. Новый UP-* — локальные ключи группировки пользовательских целей, не канонические BSR, не admission IDs и не дополнительный знаменатель. Привязки к источникам кандидаты до семантического review. Не создавать второй управляющий сценарный реестр; после проверки сохранять трассировки в действующих артефактах, совместимые расширения — только после проверки их schema/consumers.

## 2. Первичный слой L0 — пользователь и его процесс

Порядок декомпозиции (обозначения UP-L0…L7, не уровни Intelligence):

| Слой | Предмет | Обязательный артефакт |
|---|---|---|
| UP-L0 | Пользовательская цель и наблюдаемый результат | Роль, JTBD, начало/конец, критерий успеха |
| UP-L1 | Пользовательский journey | Шаги, альтернативы, передачи между ролями, возвраты, отказ и повтор |
| UP-L2 | Бизнес-сценарий и правила | Existing namespace:ID:variant, предусловия, состояние, разрешения, инвариант |
| UP-L3 | Междоменные контракты | Provider, consumer, owner, sync/async, schema/version, dependency |
| UP-L4 | Исполнение сервисов и данные | Verified entrypoint, method, SQL/DDL, tenant FK, locks, transaction, event |
| UP-L5 | Эффекты и обратная связь | Ответ, read model, история, notification, recovery, отсутствие запрещённых эффектов |
| UP-L6 | Доказательство | Independent oracle, variants, executable test, exact SHA/run/job/artifact |
| UP-L7 | Приёмка | Service G1, external G2, pilot G3, release G4 согласно действующим gates |

Обратная проверка снизу вверх обязательна: у каждого production entrypoint, worker, feature flag, owner write и пользовательского read должен быть конкретный потребитель/процесс либо обоснованная инфраструктурная роль. Не удалять код только из-за отсутствия связи в статическом индексе.

### 2.1. Роли и контексты

Различать platform actor, tenant owner, tenant employee с функциональными grants, складского оператора с warehouse scope, менеджера продаж, CRM-оператора, аналитика, руководителя, получателя уведомлений, внешнего покупателя и независимого service principal. Это пользовательские персоны, НЕ новые IAM roles. Реальные права брать из DomainPermission, membership, tenant role, warehouse/object scope и актуального решения владельца. Один user может находиться в A и B; actor AB выполняет действие только в выбранном tenant. Включать отсутствие гранта, отозванный grant, SUSPENDED/LEFT, отключённый tenant, просроченный токен, смену контекста, чужой UUID. Platform admin не получает произвольное право на PII или бизнес-мутацию.

### 2.2. Карточка процесса (обязательна для каждой семьи и варианта)

| Поле | Содержание |
|---|---|
| processKey | UP-xx, локальная группа; canonical refs namespace:ID:variant и источник версии |
| persona / goal | Кто инициирует и зачем; кто отвечает за следующий шаг |
| scope / trigger | CORE_MVP / APPROVED_EXTENSION / POST_MVP / DECISION_REQUIRED; ручной, срок, факт, расчёт |
| preconditions | Состояние сущностей, verified actor, tenant, объект, grants, версии, качество данных |
| journey | Нумерованные шаги пользователя/системы, ввод, наблюдаемый ответ и переходы между ролями |
| branches | Happy path, отказ, отмена, повтор, изменение/архив/восстановление если допустимо, partial execution |
| result | Что человек может увидеть, перечитать, найти, исправить или подтвердить; UAT отдельно |
| effects / forbidden | Ожидаемые owner deltas, события, историю, отсутствие запрещённых writes/PII/duplicate |
| edges | Междоменные контракты для каждого шага; допустимое окно eventual consistency |
| tests / evidence | Positive, negative, concurrent, recovery, migration, read-after-write, exact SHA |
| open issues | Контрактные конфликты, пробелы, доказательства, внешняя зависимость, решение owner |

UI-экран, кнопка и REST не являются обязательными для G1: воспроизводить процесс через реальные service entrypoints; UX/HTTP acceptance не считать пройденной. Операции чтения, поиска, фильтрации, pagination, истории и корректного отказа включать как пользовательские действия, а не только backend writes.

## 3. Первичный каталог пользовательских процессов

Ниже стартовая карта из 30 семейств. Она задаёт цели и ожидаемый пользовательский результат; не подтверждает реализацию каждого шага. Сопоставить каждое семейство со всеми применимыми master records, BSR, R3, CRM-U, B5, IE, Radar, FX и Reporting сценариями. Указанные ссылки — candidate anchors, не тождество. Варианты вне approved scope остаются BLOCKED_BY_SCOPE/POST_MVP либо DECISION_REQUIRED. Не менять порядок действующего DAG.

| UP | Пользователь / цель | Основной маршрут и наблюдаемый результат | Домены / кандидаты |
|---|---|---|---|
| UP-01 | Новый пользователь: войти и управлять своей идентичностью | Регистрация/верификация → вход → собственный профиль/смена email → повторный вход; пользователь видит только разрешённые данные | IAM, KMS, Audit; CORE-IAM-01/02, PII R2.5 |
| UP-02 | Собственник: начать работу компании | Создать tenant → выбрать контекст → зарегистрировать локации и базовые настройки → перечитать | IAM, ORG, GEO, KMS, Subscription; BIZ-IAM-01, BIZ-ORG-03, CRM-U01 |
| UP-03 | Собственник/сотрудник: подключить команду | Найти/пригласить → принять → назначить роль/склад → проверить собственный доступ; отзыв, отказ, expiry/reinvite только после scope review | IAM, ORG, Inventory; BIZ-STAFF-02, CORE-IAM-03/04 |
| UP-04 | Собственник: управлять жизненным циклом команды | Карточка, поиск, роли, suspend/restore → offboarding/leave/rejoin и handover ответственности как кандидаты; другие tenant не затронуты | IAM, ORG, CRM, TASK, EVT, Warehouse, Audit |
| UP-05 | Собственник/platform admin: обеспечить непрерывность доступа | Передача ownership с согласием → аварийное восстановление по политике → безопасная блокировка/возврат; последний owner защищён | IAM, ORG, Audit; CORE-IAM family |
| UP-06 | CRM-оператор: создать и найти клиента | PERSON/COMPANY → контакт → поиск/чтение → правка/архив/восстановление разрешённых данных | CRM, IAM, KMS; CRM-U02/U11 |
| UP-07 | CRM-оператор: управлять согласием и взаимодействиями | Consent → NOTE/interaction → назначение ответственного → исход коммуникации → история; отзыв consent прекращает недопущенную коммуникацию | CRM, IAM, EVT, Audit; CRM-U03/U04/U05 |
| UP-08 | Менеджер: вести договор и связанные задачи | Создать/версионировать/активировать договор → follow-up → закрыть задачу → увидеть историю | CRM, TASK, Files; CRM-U06/U07 |
| UP-09 | Контент-оператор: безопасно прикрепить файл | Upload → scan → attach → list/download → detach/archive по политике; quarantine не раскрывается | Files, CRM, Catalog, KMS, IAM; CRM-U10, BSR-FILES family |
| UP-10 | Каталог-менеджер: управлять товаром | Категория/SKU → атрибуты/UOM/цена → публикация → поиск → архив/восстановление по зависимостям | Catalog, ORG, Files, Storefront, Inventory; SHR-CATALOG-06 |
| UP-11 | Продавец: управлять витриной | Создать предложение → цены/видимость → publish QR → проверить public card → снять с публикации | Storefront, Catalog, QR, Files, FX; SHR-OFFER-07, QR-PUBLIC-11 |
| UP-12 | Коммерческий менеджер: контролировать валютный риск | Политика → anchor/context → проверка/согласование → применение/отзыв по допущенному режиму → история | FX, ORG, Catalog, Sales, Storefront, Audit; BSR-FX, R2C |
| UP-13 | Складской оператор: принять товар | Выбрать активный склад/SKU → оприходовать → увидеть movement и остаток → повтор/отказ без двойного прихода | Inventory, ORG, Catalog, IAM, Canonical Fact; SHR-INVENTORY-09 |
| UP-14 | Складской оператор: переместить и сверить товар | Transfer → обе стороны → stocktake → posting → сверка; частичный отказ не оставляет несогласованные ноги | Inventory, ORG, IAM, Intelligence; SHR-INVENTORY-09 |
| UP-15 | Менеджер продаж: создать и подтвердить заказ | Найти клиента и SKU → draft/offer → price snapshot → confirm/reserve → прочитать результат и историю | CRM, Sales, AutoOrder, Catalog, FX, Inventory; CORE-XD-01, SHR-SALES-LIFECYCLE-10 |
| UP-16 | QR-покупатель: купить по опубликованной цене | Scan → public card → verified checkout/acknowledge → order receipt → доступная история | QR, Storefront, IAM, Sales, Inventory, CRM; QR-LIST-PRICE-12, SHR-CHECKOUT-08 |
| UP-17 | Покупатель/продавец: согласовать цену | Offer/negotiation → accept/reject/expiry → sealed price → checkout; старое предложение не меняет заказ | QR, Sales, Storefront, FX; QR-NEGOTIATION-13 |
| UP-18 | Складской оператор/покупатель: подготовить и получить товар | Reserve → pick → READY → credential → handover → receipt/history; повтор не выдаёт второй раз | Sales, Inventory, Picking, QR, IAM; QR-PREPARATION-14, QR-HANDOVER-15 |
| UP-19 | Продавец/покупатель: отменить заказ | Проверить state → cancel → release → история и доступный остаток; гонка confirm/handover разрешается контрактом | Sales, Inventory, QR, Canonical Fact; SHR-SALES-LIFECYCLE-10 |
| UP-20 | Покупатель/оператор: вернуть товар | RMA → reception → inspection → RESTOCK/DISPOSE по допуску → posting → история и допустимая компенсация | Returns, Sales, Inventory, Finance, Canonical Fact; QR-RETURNS-16, CORE-XD-02 |
| UP-21 | Клиент/менеджер: просмотреть связь заказов и клиента | Verified buyer link → authorized history → отзыв доступа/исправление связи по контракту; без email fuzzy matching | CRM, Sales, IAM; CRM-U08/U09, SHR-BUYER-LINK-05 |
| UP-22 | Сотрудник/руководитель: организовать работу | Create/assign/complete task → календарь → просрочка → просмотр результата; reschedule/cancel по state contract | TASK, CRM, IAM, Radar; BSR-TASK, Radar R0.1 |
| UP-23 | Аналитик: получить достоверные показатели | Выбрать период/измерение → квалифицированный результат → drilldown/lineage → сверить с фактами; PARTIAL/UNKNOWN явно видны | SALES/INV, Canonical Fact, L1/L2/L3, Scheduler, IAM; INT-01 |
| UP-24 | Менеджер: понять состояние клиента/склада | Customer 360 или Warehouse 360 → сопоставимые срезы → ABC/XYZ по квалифицированной методике → действие вручную | CRM, Inventory, Intelligence; INT-02/03 |
| UP-25 | Руководитель: обнаружить изменение бизнеса | Тренд/аномалия/фактор → evidence-backed conclusion или abstain → открыть разрешённый источник | Intelligence, Sales, Inventory, Scheduler; B5, INT |
| UP-26 | Ответственный: увидеть и устранить проблему | Оперативное состояние/READY metric → evaluation → Radar → изменение severity/recovery → сверить устранение | TASK, Inventory, Intelligence, Radar; R0.1 и I01–I04 с отдельным scope |
| UP-27 | Администратор правила/получатель: настроить реакцию | Draft → typed conditions → audience → preview → simulation → допустимая activation/delivery → inbox → read/ack; pause/archive | EVT, IAM, SALES, Inventory, Radar, Intelligence; EVT-01, IE-06 |
| UP-28 | Аналитик/руководитель: получить отчёт | Выбрать отчёт/период → dataset quality → file verify → authoritative publication → каталог → разрешённое чтение/скачивание; schedule/EVT после admission | Intelligence, Scheduler, Reporting, Files, IAM, EVT, Radar; P4.2/RP-J |
| UP-29 | Аудитор/владелец: сверить деятельность и историю | Сверить товар, заказы, факты, денежные данные где ledger authoritative → sanitized history → объяснение расхождения; не выдавать booked за revenue | Audit, Finance, Sales, Inventory, CRM, Intelligence; CRM-U12, BSR-FIN |
| UP-30 | Владелец: управлять дополнительными возможностями | Subscription entitlement и Marketing consent/campaign только в утверждённом scope; проверить, что отключение не уничтожает историю | Subscription, Marketing, IAM, CRM, EVT; post-MVP review |

Для каждого UP добавить варианты пользователя, включая первый запуск/обычную работу/изменение/прекращение, межролевую передачу, историю, запрет, восстановление, доступ A/B/AB. Системные процессы (migration, replay/backfill, rotation, lease recovery, operational health) не искусственно превращать в user actions: привязать к тому, как они сохраняют пользовательские гарантии. CORE-XD-03/04/05 — сквозные обязательства над всеми применимыми UP.

## 4. Межмодульный контракт (выводится из UP-L1/L2)

Одна строка на фактическое взаимодействие, не на произвольную пару пакетов. Обязательные поля: processKey + step + namespace:ID:variant; owner aggregate/table; source/target; provider method и consumer method (path + reviewed SHA); input/output и type/version; data ownership; tenant composite key, actor/permission/object/warehouse scope; sync call / DB read / event / job / configuration; transaction and linearization point; lock order; event identity and schema; receipt/idempotency/fencing; temporal basis/quality/currency/UOM; retry/replay/compensation; observed result/negative effects; independent oracle; test path/method/run/job/artifact; status axes.

Обнаруживать Java/JDBC/JPA dependencies, SQL joins/writes, FK/DDL/triggers, configuration readers, Spring scheduling, event producer/consumers, file/KMS/IdP ports, audit and service principals. Отдельно фиксировать запрещённые cross-owner writes, обход facade, циклы, lock inversion, missing producer/consumer и orphaned flag. Статический импорт не доказывает runtime call; SQL dependency не обязательно нарушение owner boundary. Любой спор о владении — DECISION_REQUIRED.

Пример (candidate): UP-15 / confirm → Sales владеет заказом, Inventory владеет резервом и остатком, FX/price snapshot immutable согласно owner contracts; атомарность подтверждения и резерва в согласованной транзакции; при конфликте отсутствуют orphan reservation, ошибочный status и лишний факт; факт/receipt проверяются отдельно. Exact class/method/schema/identity берутся из фактического кода, не из этого примера.

## 5. Пользовательские и междоменные инварианты

| Контур | Обязательные проверки |
|---|---|
| IAM / ORG | Доступ ограничен текущим tenant/object; отзыв vs command/delivery в обоих commit orders; no self escalation, last owner safety; глобальное удаление не заменяет tenant offboarding |
| CRM / Files | Consent, immutable history, tenant and object authorization; PII, scan/quarantine, download revocation, retention |
| Catalog / Storefront / FX | Published/active eligibility; исторические price/currency/quantity snapshots не переписываются; revoked offer/policy не применяется без допуска |
| Sales / Inventory / Picking / Returns | Нет oversell, double reserve, double handover, double restock; release/fulfillment/transfer legs; return disposition и физический/финансовый эффект раздельны |
| Finance / Audit | Booked != paid != revenue; компенсация только по authoritative contract, immutable evidence и no duplicate posting; никакого фиктивного ledger |
| Canonical Fact / INT | Atomic owner event where required; stable key, schema, event vs recorded time, exact distinct, comparable period/UOM/currency, coverage and generation fence |
| Radar / EVT | Сигнал не равен факту/уведомлению; один owner состояния; dedup по логической идентичности; unknown != normal; rule version и свежая audience authorization |
| Reporting / Scheduler | Закрытый период, qualified dataset, committed publication; file AVAILABLE != PUBLISHED; schedule occurrence не равен успешному вычислению |
| KMS / GEO / Subscription / Marketing | Источники истины, scoped keys/territory/entitlement/consent; только реально допущенные функции; не распространять post-MVP на core |

Сквозной пример UP-13→15→18→20: 100 единиц, reserve 20 → on_hand 100/reserved 20/available 80; handover 20 → 80/0/80; RESTOCK 5 → 85/0/85. Это синтетический oracle для конкретного полностью исполненного SKU/warehouse/UOM, не universal accounting formula. Заказ остаётся историческим; 1 заказ не равен 20 товарам, возврат не доказывает денежную выплату. Для каждого шага проверить разрешённое read/history, отрицательный вариант, receipts/facts и независимый SQL after commit. Сопоставлять только фактически допущенные event producers/metrics.

## 6. Особый сквозной контур INT × Radar × EVT × Reporting

Пользовательские первичные процессы UP-23…28, а не три независимых новых модуля. Owner fact/state → qualified analytical result или оперативный owner observation → domain-owned signal evaluation/state → независимый read Radar и допущенный EVT consumer → Inbox/действие пользователя → новая owner observation/reconciliation. Intelligence не зависит от delivery; Radar не пересчитывает метрики и не владеет уведомлениями; EVT не меняет owner state без отдельно допущенной команды. Scheduler владеет occurrence, Reporting публикацией, Files integrity.

Первый inventory vertical I01 использовать из действующего ТЗ; polling-first, затем только допущенная event acceleration. Reservation change может менять availability без STOCK_MOVEMENT. Не считать текущий balance историческим as-of. Качество данных, calendar policy, generation/source revision, method version, period, SKU/warehouse, UOM/currency и evidence ref входят в допуск результата. Для alert identity использовать stable business identity + policy/episode semantics; generation/source version — evidence, не самостоятельный ключ дублирования. UNKNOWN/PARTIAL не превращать в NORMAL или нулевое значение. Смена версии правила не переписывает историческую оценку. Recovery distinct from Inbox read/ack.

| Variant family (локальная метка, не новый BSR) | Oracle |
|---|---|
| RAE-A: duplicate/replay/out of order/late fact | Один логический эффект; корректная реконструкция затронутого периода; отсутствуют потерянные факты |
| RAE-B: G1/G2 unchanged/changed, stale qualification, incomplete coverage | Нет повторного сигнала для эквивалентного результата; корректная переоценка изменения; недопущенное качество не порождает ложный сигнал |
| RAE-C: NORMAL/WARNING/CRITICAL/recovery/UNKNOWN | Переходы и hysteresis по owner policy, стабильный episode, без повторного уведомления на каждом расчёте |
| RAE-D: rule edit/pause/replay, recipient revoke, A/B/AB | Versioned rule, fresh permission, warehouse/owner scope, no stale delivery/read, tenant isolation |
| RAE-E: worker unavailable/lease expiry/crash/parallel workers | Бизнес-команда и независимые consumers продолжают работу; durable retry and receipt, one logical effect, no remote I/O under locks |
| RAE-F: report dataset/file ready vs publication/revoke/supersession | Нет ложного REPORT_PUBLISHED; только owner commit + admitted audience; старое событие не восстанавливает доступ |
| RAE-G: mixed workload | Existing Radar thresholds/obligations, owner command latency, exact evidence; no threshold waiver; измерить актуальные query plans |

Advanced analytical alerts, automatic actions, external email/SMS/push, R0.2, I01+ и REPORT_PUBLISHED не объявлять разрешёнными только из-за этой карты. Сохранять P4.1A.5-Q → P4.2, applicable IE gates, R0.1D/F2H/C3 resumption, active scope and exact-SHA rules. Если есть новое owner decision — ссылаться на него явно, не выводить из наличия кода.

## 7. Двенадцать проходов на каждый процесс

| Pass | Проверка | Доказательство |
|---|---|---|
| 01 | User goal, actors, start/end, alternatives | Journey and observable result |
| 02 | Фактический service graph | Entry points, consumer, dead/stub branches |
| 03 | Owner/data/schema | FK, joins, constraints, version, populated history |
| 04 | Commands and legal transitions | Valid/invalid CRUD and lifecycle; no generic DELETE of history |
| 05 | Read/queries/history/feedback | Get/list/search/count/filter/pagination, PII, stable sort |
| 06 | Transaction/idempotency | Rollback, lock order, whole-transaction retry, same key conflict |
| 07 | Settings and flags | Change configuration → observe effect; disabled route fail closed |
| 08 | Cross-domain/event delivery | Owner contract, receipt/outbox/replay, schema and consumer admission |
| 09 | Security | VerifiedActor, service principal, A/B/AB, revocation both orders |
| 10 | Concurrent workload/failure/recovery | Real PG sessions, deterministic barriers/failpoints, crash and recovery |
| 11 | Mathematical/financial/legal semantics | Independent oracle, currency/UOM/time, retention; no fake accounting |
| 12 | Acceptance and trace | Test/variant → actual artifact/attempt/SHA, gaps/decisions, review |

## 8. План выполнения XD-R1

| Этап | Объём | Результат |
|---|---|---|
| R1.0A | UP-L0/L1, роли, источники, master records | Карта journeys, все записи mapped / not-a-user-process / alias-review / unassigned с причиной |
| R1.0B | UP-L2/L3, actual source graph | Provider/consumer matrix, owner map, conflicts, missing edges, reverse coverage |
| R1.1 | Shared kernel, tenant FK, transactions/locks/transport | Invariant catalogue и приоритеты evidence |
| R1.2 | UP-01…09,21,22 | IAM/ORG/CRM/TASK/Files functional closure audit |
| R1.3 | UP-10…12,15…17,19 | Catalog/Storefront/QR/Sales/AutoOrder/FX |
| R1.4 | UP-13/14/18/20 | Inventory/Picking/Returns/Finance |
| R1.5 | Owner fact/replay/backfill across applicable UP | Atomicity, receipt, independent source oracle |
| R1.6 | UP-23…25 | Aggregation/Scheduler, quality, calendar, generation |
| R1.7 | UP-26…28 | Radar/EVT/Reporting, RAE variants |
| R1.8 | UP-29/30 and cross-cutting constraints | Audit/KMS/GEO/Finance/Subscription/Marketing, mixed failure/upgrade/security |
| R1.9 | Existing BSR + admitted extension trace | Full service closure evidence, existing gates only |

Это audit work breakdown, не новый scheduler/DAG и не порядок разрешения реализации. R1.0 — read-only audit; после него изменения только по подтверждённому gap и действующему scope, минимальным инкрементом. Не останавливать независимые разрешённые работы и не пересматривать их admission. Не менять frozen candidate без явного решения; этот документ — запрошенное doc-only изменение.

## 9. Квалификация и доказательства

Использовать existing JUnit/Spring service tests, H2 smoke и actual PostgreSQL квалификацию. Existing test infrastructure прежде новых dependencies. Production entrypoints с signed synthetic identity допустимы для service G1 согласно действующим BSR, external IdP/UAT отдельно. Не выполнять бизнес-действия через SQL/repository fixtures вместо owner service; SQL read-only independent oracle после commit на fresh connection. Fixture setup явно отделять. В конкуренции использовать независимые транзакции и барьеры, проверять A-first/B-first; не маскировать race sleeps. Проверять rollback до/после owner commit, crash before/after receipt, restart, replay, old populated migration, history digest, denied zero-effects. Для смешанной нагрузки сохранить действующие workload and thresholds, не утверждать p95 без артефакта.

Статусы независимы: scope, contract, implementation, evidence, admission по SFC. Findings: CONTRACT_CONFLICT, CONFIRMED_DEFECT (repro/source/expected vs actual), MISSING_CAPABILITY (approved requirement), PARTIAL_IMPLEMENTATION, EVIDENCE_GAP, NOT_RUN, BLOCKED_BY_SCOPE, DECISION_REQUIRED. Допускается N/A только с обоснованием и reviewer. Ни source presence, ни green unrelated workflow не являются PASS. Exact candidate commit, actual workflow/run/job/attempt, tests, artifacts and existing verifier mandatory; no inherited GREEN from previous SHA.

## 10. Метрики и критерии завершения

Раздельно считать: (1) рассмотренные source records / все applicable records; (2) reviewed process families / согласованный набор; (3) traced applicable scenario variants / approved variants; (4) verified edges / reviewed required edges; (5) PASS at candidate SHA / required applicable variants. Отдельно показывать unassigned, alias review, conflict, missing, FAIL, NOT_RUN, BLOCKED, justified N/A и post-MVP. Не складывать разные denominator, не считать BLOCKED как PASS. Для отсутствующего denominator — NOT_MEASURED. Цель 100% — только в рамках согласованного обязательного набора, не всех теоретических состояний. Утверждённые базовые BSR и extension gates не изменяются.

DoD R1.0: зафиксирован source SHA; все существующие master records и документальные требования инвентаризированы и классифицированы (или явно перечислены непроверенные); карта ролей/UP содержит вход, выход, варианты, read and feedback; traced edges с источником и владельцем; reverse coverage, conflicts, missing user actions и prioritized gap list; документально отделены scope/implementation/evidence; no false PASS. DoD R1.9: обязательные варианты имеют actual service/PG evidence на exact SHA, нет открытых P0, existing gates satisfy, unresolved decisions отдельно. Service G1 не означает frontend/API/G2/pilot/G4. 

Рабочие результаты сохранять в SFC module files, existing traceability/gap/evidence registries по согласованным схемам; ссылки на артефакты, не дублировать их. Первый отчёт R1.0A/B: primary process map, trace mapping, owner & dependency matrix, orphan/unmapped list, gaps and proposed execution order. Отсутствие фактического аудита здесь обозначено NOT_RUN.

## 11. Ограничения

Service-first. Ветка base_dev. Без новых контроллеров/микросервисов/веток, generic CRUD engine, дополнительного event bus, Redis/Kafka, прямых cross-owner writes, новой IAM-модели, автоматической рассылки, изменений CI thresholds/gates, main merge или production activation. Новые зависимости только после доказанной необходимости и scope admission. Не изменять production Java, DDL, runtime flags, существующие registry IDs или evidence этим ТЗ. Роли/маршруты UP, предложенные здесь, подлежат семантической проверке, а не автоматической реализации. Production Admission HOLD.


## R1.0A — structured inventory checkpoint (2026-11-29)

[Review](../reviews/RM-XD-R1.0A-PRIMARY-USER-PROCESS-INVENTORY.md) · [Derived crosswalk](../reviews/RM-XD-R1.0A-PROCESS-CROSSWALK-v1.json). 383/383 source keys classified, 379 linked to primary UP, 4 cross-cutting controls, 30 UP families reviewed at initial level, 9 alias candidates, 11 targeted findings. No unassigned source key. This is structural mapping only, not semantic closure or PASS: 118 documentary queue entries remain, variant adjudication and actual provider/consumer audit open. Next R1.0A semantic remainder → R1.0B actual source graph under existing scope/DAG. No new BSR or production changes.


## R1.0A.2 — documentary depth checkpoint (2026-11-29)

[Documentary review](../reviews/RM-XD-R1.0A.2-DOCUMENTARY-RECONCILIATION.md) · [30 user process cards](../reviews/RM-XD-R1.0A.2-USER-PROCESS-CARDS.md). All 118 queued documents fetched/indexed; 30 candidate process cards and 180 local steps, 17 normative reconciliation points. Semantic atomic obligation/variant adjudication and actual source graph remain OPEN; no new PASS or scope. R1.0B read-only source inventory next, semantic remainder explicit prerequisite to functional closure. Production HOLD.


## Owner decisions — solo owner, employee disablement, pickup no-show

[RM-XD-R1.0C](RM-XD-R1.0C-OWNER-SOLO-STAFF-RECOVERY-PICKUP-NOSHOW-R1.md) records owner-approved outcomes and a bounded IAM/TASK development candidate with executable tests. Ordinary self-assignment and READY cancellation fences unchanged. IN_PROGRESS recovery and reverse-pick implementation remain open; no new production admission. Existing XD scope/traceability and exact-SHA evidence rules unchanged.
