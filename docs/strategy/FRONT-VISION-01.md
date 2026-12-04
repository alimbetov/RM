# FRONT-VISION-01 — RM Frontend Functional Vision

Дата: 2026-12-04. Статус: **IDEA SAVED / DESIGN VISION / NOT IMPLEMENTATION AUTHORIZATION**.
Исходная база: `5e9891c88800088c28ce2f47fe45911188cb5a38`. Ветка: base_dev.

## 1. Назначение и границы

Сохранить целостное представление frontend RM, предложенное в обсуждении с владельцем продукта. Проектировать не «один контроллер — одна страница», а одно рабочее пространство на завершённый пользовательский процесс. 102 представления — концептуальный каталог, не обязательные отдельные URL, не утверждённый MVP, не доказательство покрытия 337 Native REST-операций.

Обязательны [MVP Freeze](RM-MVP-CLOSURE-FREEZE-R1.md), действующие CR (Radar, Intelligence/EVT и другие явно разрешённые расширения), [FAS FINAL](../spec/RM-FAS-ALL-R1.md), [Frontend Business Audit](../spec/RM-FRONTEND-API-BUSINESS-AUDIT-R1.md), [BSR traceability](../spec/RM-BSR-R1-TRACEABILITY-R1.1.json) и [канонический реестр](../reviews/RM-FAS-AUDIT-REGISTER.md). Сохранение идеи не отменяет G1–G4, feature freeze, security и exact-SHA admission. Product boundaries остаются RM Business и RM QR Commerce; ниже предлагаются логические пространства интерфейса, не новые продукты.

## 2. Пространства интерфейса

- RM Business: рабочий стол, Radar, CRM, Tasks, Catalog, Storefront, Sales, Inventory, Returns, FX, медиатека.
- RM Buyer: mobile-first публичные QR-предложения, покупки, переговоры, получение, возвраты, согласия.
- RM Warehouse: warehouse-scoped рабочие места комплектовщика, выдачи, возврата, инвентаризации.
- RM Intelligence: аналитические представления для авторизованных ролей, отчётность при наличии допущенных контрактов.
- RM Administration: организация, сотрудники, роли, безопасность и настройки; системные операции в отдельно защищённом контуре.

Единое приложение с адаптивными layouts и permission-aware навигацией предпочтительнее пяти независимых приложений для первого этапа. Общий shell: переключатель предприятия, профиль, контекст склада при необходимости, меню доменов. Dashboard и уведомления только на основании допущенных данных, без придумывания агрегатов.

## 3. Карта 102 пользовательских представлений

### 1. IAM и личный кабинет (8)

| ID | Представление и назначение |
|---|---|
| FV-001 | Вход — Native authentication |
| FV-002 | Регистрация — создание и подтверждение аккаунта |
| FV-003 | Восстановление пароля — запрос и подтверждение |
| FV-004 | Выбор предприятия — tenant selection |
| FV-005 | Создание предприятия — onboarding |
| FV-006 | Мой профиль — данные и аватар |
| FV-007 | Безопасность аккаунта — пароль, email, сессии |
| FV-008 | Мои приглашения — принятие и персональный код |

### 2. Рабочий стол / Radar / Tasks (8)

| ID | Представление и назначение |
|---|---|
| FV-009 | Рабочий стол — оперативная сводка |
| FV-010 | Radar — сигналы, требующие внимания |
| FV-011 | Мой календарь |
| FV-012 | Календарь руководителя |
| FV-013 | Мои задачи — список и фильтры |
| FV-014 | Карточка задачи — исполнение, сроки, история, CRM-связь |
| FV-015 | Управление задачами — назначение, контроль, очередь |
| FV-016 | Просроченные задачи — личные и управленческие |

### 3. CRM (7)

| ID | Представление и назначение |
|---|---|
| FV-017 | Клиенты — PERSON / COMPANY |
| FV-018 | Customer 360 — обзор, контакты, договоры, заказы, задачи, активность, файлы, история |
| FV-019 | Контакты — согласия и история |
| FV-020 | Категории клиентов |
| FV-021 | Взаимодействия — коммуникации и follow-up |
| FV-022 | Договоры — состояние, сроки, продление |
| FV-023 | Связи с покупателями — consent, dispute, revoke, adjudication |

### 4. Catalog / Storefront (7)

| ID | Представление и назначение |
|---|---|
| FV-024 | Каталог — PRODUCT / SERVICE |
| FV-025 | Product 360 — модель, SKU, переводы, галерея, цены, группы, остатки, предложения, аналитика, история |
| FV-026 | Группы каталога — ревизии и назначения |
| FV-027 | Управление витриной — создание, публикация, пауза |
| FV-028 | Коммерческие предложения — список |
| FV-029 | Карточка предложения — цена, контекст, история, lifecycle |
| FV-030 | QR-материалы — выпуск, печать, отзыв, перевыпуск |

### 5. Sales (6)

| ID | Представление и назначение |
|---|---|
| FV-031 | Заказы — поиск, фильтры |
| FV-032 | Order 360 — состав, immutable price, резерв, подтверждение, отмена, история |
| FV-033 | Ценовые переговоры — предложения и ответы |
| FV-034 | Упаковочные услуги — каталог и решения покупателя |
| FV-035 | Возвраты — рассмотрение, согласование, отклонение |
| FV-036 | Карточка возврата — состав, основания, история и исполнение |

### 6. Warehouse (17)

| ID | Представление и назначение |
|---|---|
| FV-037 | Рабочий стол склада — очереди и нагрузка |
| FV-038 | Остатки — on-hand, reserved, available |
| FV-039 | Складская позиция — движения и резервы |
| FV-040 | Приход товара |
| FV-041 | Перемещение |
| FV-042 | Списание и корректировка |
| FV-043 | Инвентаризации — список и создание |
| FV-044 | Проведение инвентаризации — измеренный факт |
| FV-045 | Сверка остатков — durable runs и findings |
| FV-046 | Очередь комплектации |
| FV-047 | Рабочее место комплектовщика — сборка по позициям |
| FV-048 | Проблемы комплектации — недостача, повреждение, restart |
| FV-049 | Выдача заказа — QR proof, preview, complete |
| FV-050 | Восстановление выдачи — no-show, buyer change, reverse picking |
| FV-051 | Приёмка возврата |
| FV-052 | Инспекция возврата — RESTOCK, QUARANTINE, WRITE_OFF |
| FV-053 | Карантин — resolution |

### 7. FX (5)

| ID | Представление и назначение |
|---|---|
| FV-054 | Валютные курсы — НБРК и ревизии |
| FV-055 | Валютная политика — разрешённые валюты и pricing anchors |
| FV-056 | Управление ценами — policies и guardrails |
| FV-057 | FX-калькуляции — расчёт и решение продавца |
| FV-058 | FX Governance — ревизии, approval, revoke, simulation |

### 8. Intelligence / Reporting (9)

| ID | Представление и назначение |
|---|---|
| FV-059 | Аналитический Dashboard |
| FV-060 | Аналитика продаж |
| FV-061 | Аналитика клиентов |
| FV-062 | Warehouse 360 — обзор склада |
| FV-063 | ABC/XYZ — полнота и качество истории |
| FV-064 | Аналитика товара — исторические остатки, движения, резервы |
| FV-065 | Факторы и закономерности |
| FV-066 | Центр отчётности — XLSX |
| FV-067 | История формирования отчётов — datasets и публикации |

### 9. Files (3)

| ID | Представление и назначение |
|---|---|
| FV-068 | Медиатека предприятия |
| FV-069 | Карточка файла — метаданные, references, удаление |
| FV-070 | Загрузка — intent, scanning, retry |

### 10. Organization / Administration (14)

| ID | Представление и назначение |
|---|---|
| FV-071 | Настройки предприятия |
| FV-072 | Подразделения и склады — locations |
| FV-073 | Карточка подразделения — lifecycle |
| FV-074 | Сотрудники — поиск |
| FV-075 | Employee 360 — personnel, роли, warehouse scopes, effective access |
| FV-076 | Организационная структура — manager hierarchy |
| FV-077 | Роли — RBAC |
| FV-078 | Матрица полномочий — grants и assignments |
| FV-079 | Приглашения сотрудников |
| FV-080 | Увольнение и повторный приём |
| FV-081 | Восстановление ответственности |
| FV-082 | Передача владения |
| FV-083 | Аудит безопасности и управления |
| FV-084 | Настройки складского учёта — cost policy |

### 11. Buyer (12)

| ID | Представление и назначение |
|---|---|
| FV-085 | Главная покупателя |
| FV-086 | Сканирование QR |
| FV-087 | Публичная карточка предложения — цена, изображение, региональная доступность |
| FV-088 | Оформление заказа — QR checkout |
| FV-089 | Мои заказы |
| FV-090 | Карточка покупки — статус, состав, изменения |
| FV-091 | Получение заказа — QR proof и ротация |
| FV-092 | Ценовые переговоры — ответ и quote checkout |
| FV-093 | Решения по упаковке |
| FV-094 | Мои возвраты — список и оформление |
| FV-095 | Карточка возврата — reception proof |
| FV-096 | Связи с продавцами — consent, dispute, revoke |

### 12. System Operations (6)

| ID | Представление и назначение |
|---|---|
| FV-097 | System Health |
| FV-098 | Scheduler Monitor |
| FV-099 | Event Monitor — EVT, ошибки, retries |
| FV-100 | Security Operations — KMS, защищённый аудит |
| FV-101 | Backup & Recovery |
| FV-102 | Notification Center — уведомления и состояние доставки |

## 4. Пять центральных рабочих объектов

Customer 360 объединяет CRM, контакты, договоры, заказы, задачи, активность, файлы и историю при независимых grants и consent.
Product 360 объединяет каталог, переводы, группы, цены, галерею, остатки, предложения и аналитику.
Order 360 показывает immutable accepted price, состав, резерв, историю, разрешённые переходы, исполнение и связанные возвраты.
Employee 360 объединяет personnel, manager hierarchy, роли, эффективные права, warehouse scopes и lifecycle.
Warehouse 360 объединяет остатки, движения, резервы, очереди, расхождения и квалифицированные показатели.

Не создавать новый агрегирующий backend API автоматически; использовать существующие контракты с независимой авторизацией и честным представлением partial/unknown/error.

## 5. UX принципы

- Desktop business: списки с фильтрами, пагинацией, карточками, вкладками, историей и контекстными действиями. Discovery/reopen без ранее сохранённых ID, где контракт допускает.
- Warehouse: крупные элементы, минимум текста, видимые quantities и progress, camera/manual QR по утверждённым контрактам. Сканирование SKU — идея интерфейса, не новая обязательная возможность. Не считать физический факт завершённым до подтверждения backend.
- Buyer: mobile-first, открытие public QR без авторизации, trusted login перед private checkout, QR получения/возврата, явное состояние и восстановление после ошибки. Не обещать marketplace, оплату, refund или доставку вне scope.
- Order timeline: placed → confirmed/reserved → picking → ready → handover; return — отдельный lifecycle. Это иллюстрация, не нормативный enum.
- Backend остаётся единственным источником решений о допустимых действиях. UI не заменяет RBAC, tenant/warehouse isolation, consent и lifecycle fencing.
- Ошибки RFC 9457, stale versions, exact replay только при поддержке receipt, reload/reopen при конфликте. Не делать blind retry мутаций с неизвестным исходом.
- Не показывать UNKNOWN XYZ как измеренный ноль; не обещать full-history аналитику без evidence.
- KMS: без доступа к ключевому материалу. OPS, health, backup/restore, scheduler и external delivery не предполагают наличие пользовательских API и могут обслуживаться отдельными инструментами.
- FX_AUTO, внешние уведомления, универсальная отчётность, расширенная аналитика, packaging и другие условные возможности допускаются только согласно действующим CR и отдельным gates. EVT typed builder/preview и in-app из разрешённого CR — будущая детализация карты, не разрешение внешней доставки.

## 6. Предлагаемая frontend архитектура

React + TypeScript (предпочтение, не окончательный ADR). Business / Buyer / Warehouse / Admin layouts, Intelligence внутри соответствующего рабочего пространства. Domain feature modules: IAM, CRM, Tasks, Radar, Catalog, Storefront, Sales, Inventory, Files, FX, Intelligence. Typed API client на reviewed OpenAPI, DTO, RFC 9457, native session + CSRF + Origin contract, CAS/receipt. Не хранить session secrets в JS storage; не утрачивать точность money, quantities и versions. Отдельное состояние tenant и warehouse; очищать scoped caches при смене identity/tenant и отзыве доступа. Не считать structural draft утверждённым контрактом.

## 7. Предлагаемые волны

| Пакет | Содержание |
|---|---|
| FE-W0 | Foundation: дизайн-система, layouts, API client, error handling |
| FE-W1 | Identity: IAM, Organization, сотрудники, RBAC |
| FE-W2 | CRM: Customer 360, Tasks, Radar |
| FE-W3 | Commerce: Catalog, Storefront, Media, QR |
| FE-W4 | Buyer: покупки, переговоры, checkout |
| FE-W5 | Operations: Sales, Inventory |
| FE-W6 | Warehouse: Picking, Handover, Returns |
| FE-W7 | Intelligence: FX, analytics, reporting |
| FE-W8 | Operations Admin: EVT, Scheduler, monitoring |
| FE-Q | UI E2E, browser/camera qualification, UAT |

Волны — порядок проектирования, не разрешение на implementation до нормативных gates. Приоритет реальных BUS-MVP-J1, QR-MVP-J1 и разрешённого BUS-MVP-I1 над полнотой меню.

## 8. RM-FE-MAP-R1 — будущая матрица покрытия

Page ID → User role / permission → approved BSR or CR scenario → exact method/path → controller/DTO/OpenAPI → FAS accepted SHA/evidence → UI E2E → scope disposition.

Для каждого FV-ID определить IN_MVP / APPROVED_EXTENSION / CONDITIONAL_REGRESSION / POST_MVP / OPS_ONLY, необходимые данные, положительные/отрицательные сценарии, роли, empty/loading/error/stale states, зависимости и критерий допуска. Один endpoint может участвовать в нескольких представлениях; background/internal service не требует пользовательской страницы. Проверить полный инвентарь включая public/OIDC separately; 337 Native routes — исходный ориентир, не полный denominator всех интерфейсов. Не расширять MVP для закрытия conceptual map.

## 9. Ограничения

Концепция сохранена по запросу владельца. Не выполнена полная semantic page-to-route/BSR matrix; наличие API для dashboard, переговорных списков, оргструктуры, reporting, notification builder/center, системного мониторинга и иных агрегатов требует проверки. 102 представления не исчерпывают доказанно весь функционал; допускается консолидация и корректировка карты после review. Не присвоены AUDITED, не изменены runtime, CI, production gates или основной scope. Production HOLD.

## 10. Report-ready navigation via Radar — owner clarification (2026-12-04)

FV-010 Radar is the primary operational discovery point for newly published reports, with safe deep link to the authorized Reporting instance. FV-066/FV-067 remain catalog/history fallback and full archive. See [RP-J01 user journey elaboration](../spec/RM-REPORTING-RADAR-EVT-INTEGRATION-R1.md#7-owner-requested-user-journey-elaboration--rp-j01--front-vision-01-2026-12-04). Reporting owns publication and access, Files owns storage, EVT owns recipient/delivery, Radar is read-only and not dependent on successful notification delivery for authoritative discovery. No storage URL or credentials in card. Fresh authorization on open/download. This clarification adds no FV-ID or approved runtime scope; P4.2, Radar resumption, EVT and G2 gates remain open.

## 11. Report ownership and audience (2026-12-04)
FV-010/FV-066/FV-067 show tenant-owned published reports to authorized employees of the selected tenant, not just the employee who generated them. Preserve source-specific permissions, tenant isolation, fresh authorization and no foreign metadata or bytes. See Reporting integration §8.
