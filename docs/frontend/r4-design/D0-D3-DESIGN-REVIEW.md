# D0–D3 — application shell & individual design drafts

Baseline 4a6f74e48a1e621758bb312292968bd5ee407d7c. Scope 108 views, 227 unique API candidates, 227 exact method/path/operationId matches in 10 authored OpenAPI docs. Findings 0. All live actions HOLD. No React/production API change.

## Shell information architecture
Public entry (login/registration/reset/public storefront) separate from buyer, tenant business and platform administration. Tenant application: top bar active tenant selector, profile, notification entry; sidebar grouped by workplace and current grants; breadcrumbs and context-sensitive actions; main content list/detail/form; secondary drawer only for non-destructive details. On small screens replace sidebar with disclosure, preserve tenant context and keyboard focus. On tenant switch cancel in-flight queries, clear tenant cache, reauthorize deep links. Do not infer global roles from workplace labels. No placeholder KPI values.

Design tokens: existing RM UI Kit, Sage Slate navigation, semantic colors and four themes. Page-level layout specifications (not visual mockups) in 108 individual Markdown files. No independent visual system. D0 UI paths OPEN until route type and role composition review. Route/tab/dialog/composition/hold are proposed dispositions, not final URLs.

## Three initial cross-domain flow drafts
1. Identity → enterprise → employees: IAM-P01/P05/P06 → ORG-P01/P06/P08/P09/P07/P10/P11/P12. Verify authentication, tenant create/selection, distinct inviter and invitee actors, effective permission refresh and revocation. ORG-P01 has no direct API; ORG-P09 discovery gap; don't pretend invitation sent/accepted based on response alone.
2. Customer → interaction → followup → task: CRM-P01/P02/P03/P04/P09/P10 → TSK-P11/P04/P05/P09 → RAD-P03/P05. Owner commands and role switches, read-after-write; lost response check pending reconciliation; no duplicate follow-up; denied target no effects. CRM-P11 composition and CRM-P18 recovery require semantic review.
3. Item → media → offer → public QR: CAT-P01/P03/P05/P07/P09 → FIL-P03 → STO-P01/P05/P06/P07/P09/P10/P11/P12. Upload intent/content/scan/attach independent; only published approved offer visible via public contract; revoked QR cannot reveal seller private fields; don't issue QR by local URL construction; transport and currency gates remain independent.
These are candidate journeys, not BSR acceptance. Link exact BSR IDs using each dossier and verify semantics separately. Negative tests include foreign tenant, stale grants, invalid states, conflict/replay and reload.

## Files
- [navigation-and-page-design-d0-d3.json](navigation-and-page-design-d0-d3.json)
- [contract-index-d0-d3.json](contract-index-d0-d3.json) — authored parameters/request/responses/security plus recursive local ref closure; not actual DTO parity.
- Individual dossiers in pages/ (108). Field-level UI binding, final wireframes, browser tests and owner approval still OPEN.

## Design index
- [IAM-P01 — Вход](pages/IAM-P01.md) — form
- [IAM-P02 — Регистрация](pages/IAM-P02.md) — form
- [IAM-P03 — Подтверждение email](pages/IAM-P03.md) — form
- [IAM-P04 — Восстановление пароля](pages/IAM-P04.md) — wizard
- [IAM-P05 — Выбор предприятия](pages/IAM-P05.md) — route
- [IAM-P06 — Создание предприятия](pages/IAM-P06.md) — form
- [IAM-P07 — Профиль](pages/IAM-P07.md) — route
- [IAM-P08 — Изменение email](pages/IAM-P08.md) — wizard
- [IAM-P09 — Безопасность](pages/IAM-P09.md) — form
- [IAM-P10 — Сессии](pages/IAM-P10.md) — route
- [IAM-P11 — Входящие приглашения](pages/IAM-P11.md) — route
- [IAM-P12 — Удаление аккаунта](pages/IAM-P12.md) — hold
- [ORG-P01 — Профиль предприятия](pages/ORG-P01.md) — route
- [ORG-P02 — Структура](pages/ORG-P02.md) — composition
- [ORG-P03 — Подразделения](pages/ORG-P03.md) — route
- [ORG-P04 — Торговые точки](pages/ORG-P04.md) — route
- [ORG-P05 — Склады](pages/ORG-P05.md) — route
- [ORG-P06 — Сотрудники](pages/ORG-P06.md) — route
- [ORG-P07 — Карточка сотрудника](pages/ORG-P07.md) — route
- [ORG-P08 — Приглашение](pages/ORG-P08.md) — dialog
- [ORG-P09 — Исходящие приглашения](pages/ORG-P09.md) — route
- [ORG-P10 — Роли](pages/ORG-P10.md) — route
- [ORG-P11 — Матрица полномочий](pages/ORG-P11.md) — route
- [ORG-P12 — Эффективный доступ](pages/ORG-P12.md) — route
- [ORG-P13 — Руководители](pages/ORG-P13.md) — panel
- [ORG-P14 — Складские назначения](pages/ORG-P14.md) — panel
- [ORG-P15 — Приостановка](pages/ORG-P15.md) — dialog
- [ORG-P16 — Увольнение](pages/ORG-P16.md) — wizard
- [ORG-P17 — Responsibility recovery](pages/ORG-P17.md) — composition
- [ORG-P18 — Rehire](pages/ORG-P18.md) — dialog
- [ORG-P19 — Передача владения](pages/ORG-P19.md) — wizard
- [ORG-P20 — Административный аудит](pages/ORG-P20.md) — route
- [SET-P01 — Общие настройки](pages/SET-P01.md) — hold
- [SET-P02 — География](pages/SET-P02.md) — route
- [SET-P03 — Справочники](pages/SET-P03.md) — hold
- [SET-P04 — Аудит](pages/SET-P04.md) — composition
- [SET-P05 — Безопасность](pages/SET-P05.md) — composition
- [ADM-P01 — Администрирование](pages/ADM-P01.md) — hold
- [RAD-P01 — Персональный рабочий стол](pages/RAD-P01.md) — composition
- [RAD-P02 — Рабочий стол руководителя](pages/RAD-P02.md) — composition
- [RAD-P03 — Мой календарь](pages/RAD-P03.md) — route
- [RAD-P04 — Календарь команды](pages/RAD-P04.md) — route
- [RAD-P05 — Мои просрочки](pages/RAD-P05.md) — route
- [RAD-P06 — Просрочки команды](pages/RAD-P06.md) — route
- [RAD-P07 — Timing](pages/RAD-P07.md) — panel
- [RAD-P08 — Управленческие отклонения](pages/RAD-P08.md) — composition
- [RAD-P09 — Контроль устранения](pages/RAD-P09.md) — composition
- [TSK-P01 — Мои задачи](pages/TSK-P01.md) — route
- [TSK-P02 — Доска](pages/TSK-P02.md) — route
- [TSK-P03 — Создание](pages/TSK-P03.md) — form
- [TSK-P04 — Карточка](pages/TSK-P04.md) — route
- [TSK-P05 — Выполнение](pages/TSK-P05.md) — panel
- [TSK-P06 — Срок](pages/TSK-P06.md) — dialog
- [TSK-P07 — Переназначение](pages/TSK-P07.md) — dialog
- [TSK-P08 — Очередь руководителя](pages/TSK-P08.md) — route
- [TSK-P09 — История](pages/TSK-P09.md) — tab
- [TSK-P10 — Отмена/архив](pages/TSK-P10.md) — dialog
- [TSK-P11 — CRM-задачи](pages/TSK-P11.md) — panel
- [TSK-P12 — Recovery](pages/TSK-P12.md) — wizard
- [CRM-P01 — Клиенты](pages/CRM-P01.md) — route
- [CRM-P02 — Физлицо](pages/CRM-P02.md) — form
- [CRM-P03 — Юрлицо](pages/CRM-P03.md) — form
- [CRM-P04 — Customer 360](pages/CRM-P04.md) — route
- [CRM-P05 — Контакты](pages/CRM-P05.md) — tab
- [CRM-P06 — Категории](pages/CRM-P06.md) — route
- [CRM-P07 — Договоры](pages/CRM-P07.md) — route
- [CRM-P08 — Карточка договора](pages/CRM-P08.md) — route
- [CRM-P09 — Взаимодействия](pages/CRM-P09.md) — route
- [CRM-P10 — Follow-up](pages/CRM-P10.md) — panel
- [CRM-P11 — Задачи клиента](pages/CRM-P11.md) — composition
- [CRM-P12 — Заказы клиента](pages/CRM-P12.md) — tab
- [CRM-P13 — Документы](pages/CRM-P13.md) — tab
- [CRM-P14 — Buyer link](pages/CRM-P14.md) — wizard
- [CRM-P15 — Спорные связи](pages/CRM-P15.md) — route
- [CRM-P16 — Согласия](pages/CRM-P16.md) — tab
- [CRM-P17 — История клиента](pages/CRM-P17.md) — tab
- [CRM-P18 — Recovery](pages/CRM-P18.md) — hold
- [CAT-P01 — Каталог](pages/CAT-P01.md) — route
- [CAT-P02 — Дерево групп](pages/CAT-P02.md) — route
- [CAT-P03 — Товар](pages/CAT-P03.md) — form
- [CAT-P04 — Услуга](pages/CAT-P04.md) — form
- [CAT-P05 — Карточка позиции](pages/CAT-P05.md) — route
- [CAT-P06 — Характеристики/переводы](pages/CAT-P06.md) — tab
- [CAT-P07 — Цены](pages/CAT-P07.md) — tab
- [CAT-P08 — Группа](pages/CAT-P08.md) — panel
- [CAT-P09 — Галерея](pages/CAT-P09.md) — tab
- [CAT-P10 — Lifecycle](pages/CAT-P10.md) — dialog
- [CAT-P11 — История](pages/CAT-P11.md) — tab
- [CAT-P12 — Остатки](pages/CAT-P12.md) — composition
- [CAT-P13 — Предложения](pages/CAT-P13.md) — composition
- [FIL-P01 — Медиатека](pages/FIL-P01.md) — route
- [FIL-P02 — Карточка файла](pages/FIL-P02.md) — route
- [FIL-P03 — Безопасная загрузка](pages/FIL-P03.md) — wizard
- [FIL-P04 — Удаление](pages/FIL-P04.md) — dialog
- [FIL-P05 — Аватары](pages/FIL-P05.md) — panel
- [FIL-P06 — CRM attachments](pages/FIL-P06.md) — tab
- [STO-P01 — Управление витриной](pages/STO-P01.md) — route
- [STO-P02 — Создание](pages/STO-P02.md) — form
- [STO-P03 — Lifecycle](pages/STO-P03.md) — dialog
- [STO-P04 — Предложения](pages/STO-P04.md) — route
- [STO-P05 — Создание предложения](pages/STO-P05.md) — form
- [STO-P06 — Карточка](pages/STO-P06.md) — route
- [STO-P07 — Цена](pages/STO-P07.md) — panel
- [STO-P08 — История цен](pages/STO-P08.md) — tab
- [STO-P09 — Коммерческий контекст](pages/STO-P09.md) — panel
- [STO-P10 — Публикация](pages/STO-P10.md) — dialog
- [STO-P11 — QR](pages/STO-P11.md) — panel
- [STO-P12 — Публичный preview](pages/STO-P12.md) — route
