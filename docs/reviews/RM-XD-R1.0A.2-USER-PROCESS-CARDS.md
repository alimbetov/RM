# RM-XD-R1.0A.2 — 30 User Process Cards

Reviewed SHA: `a15989cdf0d85eb79b662c0d4ff658b79893fe89`. 30 families / 180 local steps. Documentary candidates, not a replacement for canonical BSR or evidence. Persona labels do not grant permissions; scope is per normative Freeze and CR, never blanket admission. All state names marked logical or pending verification require actual owner check. Common security/negative/retry/observable result conditions in [review](RM-XD-R1.0A.2-DOCUMENTARY-RECONCILIATION.md) apply to every step. Source link Dxxx corresponds to original 118-doc queue. Full atomic variant mapping remains open.

## UP-01 — Идентичность и профиль

**Персоны:** Новый пользователь; владелец аккаунта; platform operator только в пределах governance.  
**Scope:** CORE + PII R2.5; external G2/HOLD.  
**Master candidate references:** 10 primary / 10 related (см. R1.0A; не evidence).  
**Источники:** D001 [IAM-CRM-R22E-DELETION-RETENTION-POLICY.md](../../docs/architecture/IAM-CRM-R22E-DELETION-RETENTION-POLICY.md); D002 [IAM-CRM-R22F-OIDC-REVOCATION-OUTBOX.md](../../docs/architecture/IAM-CRM-R22F-OIDC-REVOCATION-OUTBOX.md); D046 [RM-IAM-PII-R2.5-GLOBAL-PROFILE-EMAIL-VERIFICATION.md](../../docs/spec/RM-IAM-PII-R2.5-GLOBAL-PROFILE-EMAIL-VERIFICATION.md); D047 [RM-IDENTITY-ORG-CRM-R0.md](../../docs/spec/RM-IDENTITY-ORG-CRM-R0.md); D061 [RM-MAIL-OTP-R1.md](../../docs/spec/RM-MAIL-OTP-R1.md); D085 [RM-R4-W0.1-REAL-IDENTITY-FIRST-TENANT.md](../../docs/spec/RM-R4-W0.1-REAL-IDENTITY-FIRST-TENANT.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-01.S01` — Ввести идентификатор и инициировать регистрацию.
2. `UP-01.S02` — Получить challenge, подтвердить email разовым proof.
3. `UP-01.S03` — Пройти отдельное доверенное OIDC-подтверждение и открыть разрешённый контекст.
4. `UP-01.S04` — Прочитать/изменить собственный профиль; запросить смену email.
5. `UP-01.S05` — Подтвердить новый email или отменить запрос; проверить текущий адрес.
6. `UP-01.S06` — Запросить восстановление или прекращение аккаунта только по допущенному контракту.

- **Переходы / owner state:** Email PENDING→CURRENT→HISTORICAL; account ACTIVE/SUSPENDED/DELETED по owner контракту, email proof не login.
- **Альтернативы и негативные ветви:** Expired/reused/wrong-purpose proof; duplicate identity; смена адреса при конфликте; revoke session; восстановление и внешний провайдер отдельно.
- **Результат и обратная связь:** Текущий подтверждённый адрес остаётся до atomic switch; доступ или явный отказ; история без secret/PII leak.
- **Связи для R1.0B:** IAM→KMS→OIDC/revocation; owner deletion не каскадирует CRM/Sales. Verify actual registration/recovery routes and external evidence..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-02 — Первый tenant и локации

**Персоны:** Verified пользователь/ORG_OWNER; platform recovery отдельно.  
**Scope:** CORE; entitlement/bulk import only admitted scope.  
**Master candidate references:** 17 primary / 7 related (см. R1.0A; не evidence).  
**Источники:** D014 [RM-DUAL-PRODUCT-FOUNDATION-R1.md](../../docs/architecture/RM-DUAL-PRODUCT-FOUNDATION-R1.md); D036 [RM-CURRENCY-R1-TENANT-MARKET-CURRENCY-POLICY.md](../../docs/spec/RM-CURRENCY-R1-TENANT-MARKET-CURRENCY-POLICY.md); D047 [RM-IDENTITY-ORG-CRM-R0.md](../../docs/spec/RM-IDENTITY-ORG-CRM-R0.md); D064 [RM-MVP-ONBOARD-01-XLSX-SELLER-EDITS-TENANT-RBAC-R1.md](../../docs/spec/RM-MVP-ONBOARD-01-XLSX-SELLER-EDITS-TENANT-RBAC-R1.md); D066 [RM-ORG-CRM-R1.md](../../docs/spec/RM-ORG-CRM-R1.md); D067 [RM-ORG-FUNCTIONAL-DEPTH-R1-12-PASSES.md](../../docs/spec/RM-ORG-FUNCTIONAL-DEPTH-R1-12-PASSES.md); D085 [RM-R4-W0.1-REAL-IDENTITY-FIRST-TENANT.md](../../docs/spec/RM-R4-W0.1-REAL-IDENTITY-FIRST-TENANT.md); D113 [RM-MVP-CLOSURE-FREEZE-R1.md](../../docs/strategy/RM-MVP-CLOSURE-FREEZE-R1.md); D114 [RM-PRODUCT-STRATEGY-R2-SMB-QR.md](../../docs/strategy/RM-PRODUCT-STRATEGY-R2-SMB-QR.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-02.S01` — Пройти admission verified principal.
2. `UP-02.S02` — Создать первую организацию с ключом повтора.
3. `UP-02.S03` — Выбрать собственный tenant и прочитать его настройки.
4. `UP-02.S04` — Создать/найти локацию с допустимым типом и KATO.
5. `UP-02.S05` — Изменить профиль локации с CAS; деактивировать/закрыть по правилам.
6. `UP-02.S06` — Проверить, что зависимые складские и торговые операции ведут себя согласованно.

- **Переходы / owner state:** Tenant ACTIVE/SUSPENDED; location ACTIVE/INACTIVE/CLOSED; stable workspace tenantId.
- **Альтернативы и негативные ветви:** Повтор/parallel provisioning; foreign tenant; invalid KATO; reserve vs close both orders; failed setup; no silent default warehouse.
- **Результат и обратная связь:** Один допустимый tenant; читаемый список локаций, version/conflict, причины запрета.
- **Связи для R1.0B:** IAM→ORG→GEO/KMS→Inventory/Sales; no fake personal/paid plan admission..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-03 — Приглашение и права

**Персоны:** Tenant owner/authorized administrator; приглашённый employee.  
**Scope:** CORE existing-member path; nonregistered invite lifecycle decision required.  
**Master candidate references:** 11 primary / 6 related (см. R1.0A; не evidence).  
**Источники:** D047 [RM-IDENTITY-ORG-CRM-R0.md](../../docs/spec/RM-IDENTITY-ORG-CRM-R0.md); D061 [RM-MAIL-OTP-R1.md](../../docs/spec/RM-MAIL-OTP-R1.md); D067 [RM-ORG-FUNCTIONAL-DEPTH-R1-12-PASSES.md](../../docs/spec/RM-ORG-FUNCTIONAL-DEPTH-R1-12-PASSES.md); D088 [RM-SEC-R1.0-UNIFIED-DOMAIN-AUTHORIZATION.md](../../docs/spec/RM-SEC-R1.0-UNIFIED-DOMAIN-AUTHORIZATION.md); D089 [RM-SEC-R1.1-TENANT-RBAC.md](../../docs/spec/RM-SEC-R1.1-TENANT-RBAC.md); D105 [RM-TENANT-CRUD-COMPLETION-R1.md](../../docs/spec/RM-TENANT-CRUD-COMPLETION-R1.md); D106 [RM-TENANT-SERVICES-COMPLETION-R1.md](../../docs/spec/RM-TENANT-SERVICES-COMPLETION-R1.md); D113 [RM-MVP-CLOSURE-FREEZE-R1.md](../../docs/strategy/RM-MVP-CLOSURE-FREEZE-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-03.S01` — Найти существующего пользователя допустимым способом.
2. `UP-03.S02` — Создать приглашение в выбранную организацию.
3. `UP-03.S03` — Приглашённый читает/принимает приглашение в своём контексте.
4. `UP-03.S04` — Назначить функциональные роли, выдать warehouse scope.
5. `UP-03.S05` — Сотрудник выбирает tenant, проверяет собственные effective grants.
6. `UP-03.S06` — Проверить изменение/отзыв приглашения, expiry и повторное приглашение как отдельные кандидаты.

- **Переходы / owner state:** INVITED→ACTIVE; SUSPENDED/LEFT отдельно; proposed token invitation statuses не назначать без owner decision.
- **Альтернативы и негативные ветви:** Duplicate invite, wrong recipient, foreign/suspended account, revoked owner, no self escalation; unregistered target email/phone requires decision and proof.
- **Результат и обратная связь:** Собственник видит статус членства, сотрудник видит только выданные права; явный deny.
- **Связи для R1.0B:** IAM→ORG→Warehouse/TASK/CRM/Sales/EVT; source limited to invite/accept/list, F01 remains..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-04 — Сотрудник: lifecycle и ответственность

**Персоны:** Owner/limited delegated administrator, employee, successor.  
**Scope:** Core revoke/suspend; LEFT/rejoin/personnel profile DECISION_REQUIRED.  
**Master candidate references:** 1 primary / 11 related (см. R1.0A; не evidence).  
**Источники:** D001 [IAM-CRM-R22E-DELETION-RETENTION-POLICY.md](../../docs/architecture/IAM-CRM-R22E-DELETION-RETENTION-POLICY.md); D002 [IAM-CRM-R22F-OIDC-REVOCATION-OUTBOX.md](../../docs/architecture/IAM-CRM-R22F-OIDC-REVOCATION-OUTBOX.md); D037 [RM-DOMAIN-FIELDS-PRIVACY-DELETE-R1.md](../../docs/spec/RM-DOMAIN-FIELDS-PRIVACY-DELETE-R1.md); D047 [RM-IDENTITY-ORG-CRM-R0.md](../../docs/spec/RM-IDENTITY-ORG-CRM-R0.md); D067 [RM-ORG-FUNCTIONAL-DEPTH-R1-12-PASSES.md](../../docs/spec/RM-ORG-FUNCTIONAL-DEPTH-R1-12-PASSES.md); D088 [RM-SEC-R1.0-UNIFIED-DOMAIN-AUTHORIZATION.md](../../docs/spec/RM-SEC-R1.0-UNIFIED-DOMAIN-AUTHORIZATION.md); D089 [RM-SEC-R1.1-TENANT-RBAC.md](../../docs/spec/RM-SEC-R1.1-TENANT-RBAC.md); D105 [RM-TENANT-CRUD-COMPLETION-R1.md](../../docs/spec/RM-TENANT-CRUD-COMPLETION-R1.md); D106 [RM-TENANT-SERVICES-COMPLETION-R1.md](../../docs/spec/RM-TENANT-SERVICES-COMPLETION-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-04.S01` — Найти участника и прочитать tenant-local карточку/роли.
2. `UP-04.S02` — Изменить допустимые локальные атрибуты и grants.
3. `UP-04.S03` — Приостановить/восстановить членство.
4. `UP-04.S04` — Перед offboarding проверить задачи, customer assignment, warehouse scope и owner constraint.
5. `UP-04.S05` — Выполнить remove/leave и передачу ответственности только по согласованному контракту.
6. `UP-04.S06` — Проверить rehire/rejoin, старые receipts и исторические действия.

- **Переходы / owner state:** ACTIVE↔SUSPENDED; LEFT предусмотрен моделью, но полный writer/transition audit open.
- **Альтернативы и негативные ветви:** Последний owner; concurrent revoke×command; actor AB; pending tasks; rehire не восстанавливает старые права автоматически.
- **Результат и обратная связь:** Доступ A прекращён без воздействия на B; история сохранена; ответственный назначен либо явно unresolved.
- **Связи для R1.0B:** IAM→CRM/TASK/Inventory/EVT/Audit; no global delete, F02; missing read/search and offboard decision..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-05 — Ownership и recovery

**Персоны:** Current owner, принимающий owner, platform recovery actor.  
**Scope:** CORE governance, external recovery admission separate.  
**Master candidate references:** 1 primary / 0 related (см. R1.0A; не evidence).  
**Источники:** D001 [IAM-CRM-R22E-DELETION-RETENTION-POLICY.md](../../docs/architecture/IAM-CRM-R22E-DELETION-RETENTION-POLICY.md); D002 [IAM-CRM-R22F-OIDC-REVOCATION-OUTBOX.md](../../docs/architecture/IAM-CRM-R22F-OIDC-REVOCATION-OUTBOX.md); D047 [RM-IDENTITY-ORG-CRM-R0.md](../../docs/spec/RM-IDENTITY-ORG-CRM-R0.md); D067 [RM-ORG-FUNCTIONAL-DEPTH-R1-12-PASSES.md](../../docs/spec/RM-ORG-FUNCTIONAL-DEPTH-R1-12-PASSES.md); D085 [RM-R4-W0.1-REAL-IDENTITY-FIRST-TENANT.md](../../docs/spec/RM-R4-W0.1-REAL-IDENTITY-FIRST-TENANT.md); D088 [RM-SEC-R1.0-UNIFIED-DOMAIN-AUTHORIZATION.md](../../docs/spec/RM-SEC-R1.0-UNIFIED-DOMAIN-AUTHORIZATION.md); D089 [RM-SEC-R1.1-TENANT-RBAC.md](../../docs/spec/RM-SEC-R1.1-TENANT-RBAC.md); D105 [RM-TENANT-CRUD-COMPLETION-R1.md](../../docs/spec/RM-TENANT-CRUD-COMPLETION-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-05.S01` — Просмотреть текущие ownership и eligibility.
2. `UP-05.S02` — Инициировать передачу с проверкой нового владельца.
3. `UP-05.S03` — Получатель принимает или инициатор отменяет по контракту.
4. `UP-05.S04` — Проверить новый owner и ограничения прежнего.
5. `UP-05.S05` — Проверить suspend/restore/administrative recovery по допустимой процедуре.
6. `UP-05.S06` — Просмотреть audit и проверить отказ при последнем активном owner.

- **Переходы / owner state:** Ownership request pending→accepted/cancelled (logical, exact enum review); account/tenant suspend→restore.
- **Альтернативы и негативные ветви:** Expired or conflicting transfer; self grant; disabled target; concurrent recovery/ownership; no last-owner removal.
- **Результат и обратная связь:** Однозначный owner, защищённая история, причина deny; нет скрытых прав platform admin.
- **Связи для R1.0B:** IAM/ORG/Audit; recovery & break-glass identity proof external scope..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-06 — Клиенты и контакты

**Персоны:** CRM employee/manager; PII reader отдельно.  
**Scope:** CORE bounded CRM lifecycle.  
**Master candidate references:** 28 primary / 42 related (см. R1.0A; не evidence).  
**Источники:** D029 [RM-CRM-PERSIST-R1.2-CATEGORIES-CONTRACTS.md](../../docs/spec/RM-CRM-PERSIST-R1.2-CATEGORIES-CONTRACTS.md); D030 [RM-CRM-R1.3-CUSTOMER-CONTRACT-CRUD.md](../../docs/spec/RM-CRM-R1.3-CUSTOMER-CONTRACT-CRUD.md); D031 [RM-CRM-R1.4-CONTACT-CRUD-LIFECYCLE.md](../../docs/spec/RM-CRM-R1.4-CONTACT-CRUD-LIFECYCLE.md); D037 [RM-DOMAIN-FIELDS-PRIVACY-DELETE-R1.md](../../docs/spec/RM-DOMAIN-FIELDS-PRIVACY-DELETE-R1.md); D047 [RM-IDENTITY-ORG-CRM-R0.md](../../docs/spec/RM-IDENTITY-ORG-CRM-R0.md); D066 [RM-ORG-CRM-R1.md](../../docs/spec/RM-ORG-CRM-R1.md); D096 [RM-SVC-R2A-FILTERING-PAGINATION-CONTRACT.md](../../docs/spec/RM-SVC-R2A-FILTERING-PAGINATION-CONTRACT.md); D097 [RM-SVC-R2B-PREIMPLEMENTATION-DOMAIN-DECISIONS.md](../../docs/spec/RM-SVC-R2B-PREIMPLEMENTATION-DOMAIN-DECISIONS.md); D116 [RM-PROJECT-KNOWLEDGE-AND-CRM-SERVICE-ROADMAP-R1.md](../../docs/strategy/RM-PROJECT-KNOWLEDGE-AND-CRM-SERVICE-ROADMAP-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-06.S01` — Создать PERSON/COMPANY с валидированными полями.
2. `UP-06.S02` — Найти клиента по tenant-scoped фильтрам, открыть карточку.
3. `UP-06.S03` — Добавить/прочитать контакт только с нужными grants.
4. `UP-06.S04` — Изменить клиента/контакт с версией, нормализовать данные.
5. `UP-06.S05` — Архивировать клиента/контакт с проверкой активных зависимостей.
6. `UP-06.S06` — Восстановить разрешённый объект, перечитать историю.

- **Переходы / owner state:** Customer/contact ACTIVE↔ARCHIVED (semantic lifecycle); contract ACTIVE blocks customer archive; restore doesn't modify consent/status of child.
- **Альтернативы и негативные ветви:** Same version races; escaped wildcard/deep page; wrong tenant; missing PII read; archived parent; duplicate contact policy; primary switching beyond reviewed R1.4.
- **Результат и обратная связь:** Актуальная карточка/поиск, audit/version, deny reason, исторические ссылки и protected PII.
- **Связи для R1.0B:** CRM→KMS→ORG/GEO→Sales/Files/Tasks; no hard delete; primary switching decision..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-07 — Consent и взаимодействия

**Персоны:** CRM employee, manager, contact as consent subject.  
**Scope:** CORE CRM; campaign and external sending excluded.  
**Master candidate references:** 26 primary / 23 related (см. R1.0A; не evidence).  
**Источники:** D029 [RM-CRM-PERSIST-R1.2-CATEGORIES-CONTRACTS.md](../../docs/spec/RM-CRM-PERSIST-R1.2-CATEGORIES-CONTRACTS.md); D031 [RM-CRM-R1.4-CONTACT-CRUD-LIFECYCLE.md](../../docs/spec/RM-CRM-R1.4-CONTACT-CRUD-LIFECYCLE.md); D037 [RM-DOMAIN-FIELDS-PRIVACY-DELETE-R1.md](../../docs/spec/RM-DOMAIN-FIELDS-PRIVACY-DELETE-R1.md); D066 [RM-ORG-CRM-R1.md](../../docs/spec/RM-ORG-CRM-R1.md); D098 [RM-TASK-01B-CRM-INTERACTION-FOLLOWUP-R1.md](../../docs/spec/RM-TASK-01B-CRM-INTERACTION-FOLLOWUP-R1.md); D099 [RM-TASK-01B-R2-LIFECYCLE-HARDENING.md](../../docs/spec/RM-TASK-01B-R2-LIFECYCLE-HARDENING.md); D100 [RM-TASK-01B-R3-CANCELLATION-RECONCILIATION.md](../../docs/spec/RM-TASK-01B-R3-CANCELLATION-RECONCILIATION.md); D103 [RM-TASK-01B-R3.2B-SLA-POLICY-DURABLE-OUTBOX-FOUNDATION.md](../../docs/spec/RM-TASK-01B-R3.2B-SLA-POLICY-DURABLE-OUTBOX-FOUNDATION.md); D116 [RM-PROJECT-KNOWLEDGE-AND-CRM-SERVICE-ROADMAP-R1.md](../../docs/strategy/RM-PROJECT-KNOWLEDGE-AND-CRM-SERVICE-ROADMAP-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-07.S01` — Открыть активного клиента/контакт.
2. `UP-07.S02` — Зафиксировать consent по purpose или отзыв.
3. `UP-07.S03` — Создать CALL/MEETING/NOTE с защищёнными полями.
4. `UP-07.S04` — Назначить активного ответственного; next action.
5. `UP-07.S05` — Завершить/отменить взаимодействие допустимой командой.
6. `UP-07.S06` — Прочитать timeline и проверить допустимость следующего сообщения.

- **Переходы / owner state:** Consent grant/revoke history; interaction lifecycle owner-defined; restored contact не получает новый opt-in автоматически.
- **Альтернативы и негативные ветви:** Same request key diff payload; foreign/archived contact; revoke × communication; confidential NOTE; invalid assignee; no fabricated delivery.
- **Результат и обратная связь:** Outcome/history, видимое состояние follow-up, отсутствие недопущенного сообщения.
- **Связи для R1.0B:** CRM→IAM/KMS→TASK/EVT; no actual campaign dispatch; F03..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-08 — Договор и follow-up

**Персоны:** CRM manager/employee; TASK manager/assignee.  
**Scope:** CORE contracts/tasks, SLA automation separate.  
**Master candidate references:** 11 primary / 17 related (см. R1.0A; не evidence).  
**Источники:** D029 [RM-CRM-PERSIST-R1.2-CATEGORIES-CONTRACTS.md](../../docs/spec/RM-CRM-PERSIST-R1.2-CATEGORIES-CONTRACTS.md); D030 [RM-CRM-R1.3-CUSTOMER-CONTRACT-CRUD.md](../../docs/spec/RM-CRM-R1.3-CUSTOMER-CONTRACT-CRUD.md); D066 [RM-ORG-CRM-R1.md](../../docs/spec/RM-ORG-CRM-R1.md); D097 [RM-SVC-R2B-PREIMPLEMENTATION-DOMAIN-DECISIONS.md](../../docs/spec/RM-SVC-R2B-PREIMPLEMENTATION-DOMAIN-DECISIONS.md); D098 [RM-TASK-01B-CRM-INTERACTION-FOLLOWUP-R1.md](../../docs/spec/RM-TASK-01B-CRM-INTERACTION-FOLLOWUP-R1.md); D099 [RM-TASK-01B-R2-LIFECYCLE-HARDENING.md](../../docs/spec/RM-TASK-01B-R2-LIFECYCLE-HARDENING.md); D100 [RM-TASK-01B-R3-CANCELLATION-RECONCILIATION.md](../../docs/spec/RM-TASK-01B-R3-CANCELLATION-RECONCILIATION.md); D101 [RM-TASK-01B-R3.1-QUEUE-RECONCILIATION-HARDENING.md](../../docs/spec/RM-TASK-01B-R3.1-QUEUE-RECONCILIATION-HARDENING.md); D102 [RM-TASK-01B-R3.2-OPERATIONAL-RECONCILIATION.md](../../docs/spec/RM-TASK-01B-R3.2-OPERATIONAL-RECONCILIATION.md); D103 [RM-TASK-01B-R3.2B-SLA-POLICY-DURABLE-OUTBOX-FOUNDATION.md](../../docs/spec/RM-TASK-01B-R3.2B-SLA-POLICY-DURABLE-OUTBOX-FOUNDATION.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-08.S01` — Создать договор в DRAFT под активным клиентом.
2. `UP-08.S02` — Изменить даты/разрешённые атрибуты и активировать.
3. `UP-08.S03` — Прочитать версию, срок и историю.
4. `UP-08.S04` — Создать взаимодействие и типизированный follow-up через TASK owner.
5. `UP-08.S05` — При необходимости продлить/закрыть/отменить по versioned contract.
6. `UP-08.S06` — При отмене источника открыть pending list и явно reconcile выбранную задачу.

- **Переходы / owner state:** DRAFT→ACTIVE→CLOSED/CANCELLED; renewal ACTIVE fixed term strictly later; TASK separate state machine.
- **Альтернативы и негативные ветви:** Archived customer; invalid dates/revision; race cancel × task completion; no implicit auto-cancel; completed task unchanged.
- **Результат и обратная связь:** Согласованные contract revision/linked task/history; pending reconciliation видим уполномоченному менеджеру.
- **Связи для R1.0B:** CRM→TASK→Radar; R3 overrides older cancellation gap, R3.2B not active; F03..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-09 — Файлы и вложения

**Персоны:** Authorized file uploader/owner-domain reader.  
**Scope:** CORE admitted public media + bounded private attachments; real confidential data separate.  
**Master candidate references:** 18 primary / 4 related (см. R1.0A; не evidence).  
**Источники:** D037 [RM-DOMAIN-FIELDS-PRIVACY-DELETE-R1.md](../../docs/spec/RM-DOMAIN-FIELDS-PRIVACY-DELETE-R1.md); D041 [RM-FILES-R1.0-SERVICE-CORE-IMPLEMENTATION-DECISIONS.md](../../docs/spec/RM-FILES-R1.0-SERVICE-CORE-IMPLEMENTATION-DECISIONS.md); D042 [RM-FILES-R1.md](../../docs/spec/RM-FILES-R1.md); D059 [RM-KMS-QUAL-R1.md](../../docs/spec/RM-KMS-QUAL-R1.md); D060 [RM-KMS-SPEC-R1.md](../../docs/spec/RM-KMS-SPEC-R1.md); D070 [RM-QR-02A-FILES-PUBLIC-PRODUCT-MEDIA.md](../../docs/spec/RM-QR-02A-FILES-PUBLIC-PRODUCT-MEDIA.md); D096 [RM-SVC-R2A-FILTERING-PAGINATION-CONTRACT.md](../../docs/spec/RM-SVC-R2A-FILTERING-PAGINATION-CONTRACT.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-09.S01` — Начать upload с typed ownerRef и requestKey.
2. `UP-09.S02` — Передать ограниченный stream, проверить MIME/hash/size и scan.
3. `UP-09.S03` — Завершить staging только после проверенных bytes.
4. `UP-09.S04` — Прикрепить к разрешённому owner; list/get metadata.
5. `UP-09.S05` — Открыть/download после fresh owner permission.
6. `UP-09.S06` — Detach и reclaim только при отсутствии защищённых ссылок; повтор после сбоя.

- **Переходы / owner state:** STAGED→verified AVAILABLE; rejected/quarantine/error fail closed; detach not hard delete.
- **Альтернативы и негативные ветви:** EICAR/scan timeout; storage-before-commit crash; revoked read; wrong owner; public vs private media; no secret storage URL.
- **Результат и обратная связь:** Понятный статус загрузки, безопасный отказ, attachment history, bytes только при доступе.
- **Связи для R1.0B:** FILES→typed CRM/CATALOG owners→KMS/scan/storage; reconcile older unencrypted vs encrypted publication requirements; no global policy assumption..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-10 — Каталог

**Персоны:** Catalog manager/seller.  
**Scope:** CORE product SKU/price; bulk/optional categories gated.  
**Master candidate references:** 8 primary / 3 related (см. R1.0A; не evidence).  
**Источники:** D021 [DEC-B4-GEO-NOM-MULTIDIMENSIONAL.md](../../docs/design/intelligent-commerce/DEC-B4-GEO-NOM-MULTIDIMENSIONAL.md); D024 [RM-CATALOG-FUNCTIONAL-DEPTH-R1-12-PASSES.md](../../docs/spec/RM-CATALOG-FUNCTIONAL-DEPTH-R1-12-PASSES.md); D064 [RM-MVP-ONBOARD-01-XLSX-SELLER-EDITS-TENANT-RBAC-R1.md](../../docs/spec/RM-MVP-ONBOARD-01-XLSX-SELLER-EDITS-TENANT-RBAC-R1.md); D087 [RM-SALES-AUTOORDER-FUNCTIONAL-DEPTH-R1-12-PASSES.md](../../docs/spec/RM-SALES-AUTOORDER-FUNCTIONAL-DEPTH-R1-12-PASSES.md); D097 [RM-SVC-R2B-PREIMPLEMENTATION-DOMAIN-DECISIONS.md](../../docs/spec/RM-SVC-R2B-PREIMPLEMENTATION-DOMAIN-DECISIONS.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-10.S01` — Создать категорию/товар/SKU с предметными атрибутами и unit.
2. `UP-10.S02` — Создать/изменить draft, price revision и разрешённые currency.
3. `UP-10.S03` — Прикрепить допущенное product media.
4. `UP-10.S04` — Publish sellable SKU, найти/перечитать его.
5. `UP-10.S05` — Изменить цену/категорию с expectedVersion, проверить исторические снимки.
6. `UP-10.S06` — Архивировать/восстановить по guards склада/offer/заказа.

- **Переходы / owner state:** DRAFT→PUBLISHED→archive per owner; immutable historical price; exact enum review.
- **Альтернативы и негативные ветви:** Duplicate SKU; stale CAS; invalid currency/UOM; active offers/stock commitments; category reassign vs historical dimensions; XLSX gate.
- **Результат и обратная связь:** Витрина и заказ видят правильную версию; история immutable; отказ понятен.
- **Связи для R1.0B:** Catalog→Files/Storefront/Inventory/INT; source price and historical category distinct..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-11 — Витрина и публичное предложение

**Персоны:** Seller, anonymous visitor, verified buyer.  
**Scope:** CORE public QR offer; no identity bypass.  
**Master candidate references:** 12 primary / 7 related (см. R1.0A; не evidence).  
**Источники:** D014 [RM-DUAL-PRODUCT-FOUNDATION-R1.md](../../docs/architecture/RM-DUAL-PRODUCT-FOUNDATION-R1.md); D032 [RM-CUR-R1C-COMMERCE-ADMISSION.md](../../docs/spec/RM-CUR-R1C-COMMERCE-ADMISSION.md); D069 [RM-QR-00-QR-01-CODE-TRACE-AND-GATES.md](../../docs/spec/RM-QR-00-QR-01-CODE-TRACE-AND-GATES.md); D070 [RM-QR-02A-FILES-PUBLIC-PRODUCT-MEDIA.md](../../docs/spec/RM-QR-02A-FILES-PUBLIC-PRODUCT-MEDIA.md); D071 [RM-QR-02B-LIVE-REGIONAL-AVAILABILITY.md](../../docs/spec/RM-QR-02B-LIVE-REGIONAL-AVAILABILITY.md); D079 [RM-QR-R1-ALIGNMENT-BUSINESS-FLOWS-STATE-MACHINES-DTO-QA.md](../../docs/spec/RM-QR-R1-ALIGNMENT-BUSINESS-FLOWS-STATE-MACHINES-DTO-QA.md); D081 [RM-QR-R1.4-CANONICAL-FUNCTIONAL-TECHNICAL-CONTRACT.md](../../docs/spec/RM-QR-R1.4-CANONICAL-FUNCTIONAL-TECHNICAL-CONTRACT.md); D092 [RM-STOREFRONT-AUTOORDER-R1.md](../../docs/spec/RM-STOREFRONT-AUTOORDER-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-11.S01` — Создать/изменить storefront draft и offer.
2. `UP-11.S02` — Привязать published SKU, цену и public media.
3. `UP-11.S03` — Publish и получить stable QR reference.
4. `UP-11.S04` — Посетитель открывает public card и региональную availability.
5. `UP-11.S05` — Seller меняет цену/видимость с versioned audit.
6. `UP-11.S06` — Pause/resume/withdraw, затем проверить checkout и старую ссылку.

- **Переходы / owner state:** Storefront draft/published/paused; offer exact owner state; QR stable reference != authorization.
- **Альтернативы и негативные ветви:** Hidden/revoked/archived product; stale price reconfirm; empty/unknown region; public card no PII; pause vs checkout.
- **Результат и обратная связь:** Публичная карточка содержит только допустимые данные; актуальная цена/статус и запрет покупки.
- **Связи для R1.0B:** Catalog→Storefront→QR/Files/GEO/Inventory→Sales; advisory availability not reservation..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-12 — Smart FX Shield

**Персоны:** Seller owner with actual grants, commercial manager, authorized rate operator.  
**Scope:** CORE currency admission; manual/auto FX separately scoped.  
**Master candidate references:** 2 primary / 27 related (см. R1.0A; не evidence).  
**Источники:** D032 [RM-CUR-R1C-COMMERCE-ADMISSION.md](../../docs/spec/RM-CUR-R1C-COMMERCE-ADMISSION.md); D033 [RM-CUR-R2A-IMMUTABLE-SKU-FX-APPROVAL.md](../../docs/spec/RM-CUR-R2A-IMMUTABLE-SKU-FX-APPROVAL.md); D034 [RM-CUR-R2B-SELLER-FX-PRICING-GUARDRAILS.md](../../docs/spec/RM-CUR-R2B-SELLER-FX-PRICING-GUARDRAILS.md); D035 [RM-CUR-R2C-SMART-FX-SHIELD-CONTROLLED-AUTO-PRICING-R1.md](../../docs/spec/RM-CUR-R2C-SMART-FX-SHIELD-CONTROLLED-AUTO-PRICING-R1.md); D036 [RM-CURRENCY-R1-TENANT-MARKET-CURRENCY-POLICY.md](../../docs/spec/RM-CURRENCY-R1-TENANT-MARKET-CURRENCY-POLICY.md); D043 [RM-FX-PRICING-R1-SMART-FX-SELLING-PRICE.md](../../docs/spec/RM-FX-PRICING-R1-SMART-FX-SELLING-PRICE.md); D044 [RM-FX-R1A3-TRUSTED-NBRK-INGESTION.md](../../docs/spec/RM-FX-R1A3-TRUSTED-NBRK-INGESTION.md); D113 [RM-MVP-CLOSURE-FREEZE-R1.md](../../docs/strategy/RM-MVP-CLOSURE-FREEZE-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-12.S01` — Настроить допустимую currency policy и прочитать ее версию.
2. `UP-12.S02` — Получить допущенный rate/effective date, проверить источник.
3. `UP-12.S03` — Рассчитать candidate относительно anchor и immutable pricing context.
4. `UP-12.S04` — Просмотреть объяснение, bounds/budget и approve/reject.
5. `UP-12.S05` — Применить только разрешённый manual/auto режим через owner pricing command.
6. `UP-12.S06` — Отозвать/изменить policy, проверить audit и запрет stale action.

- **Переходы / owner state:** Rate batch immutable admission; approval/revoke; candidate not price; exact AUTO activation separately.
- **Альтернативы и негативные ветви:** Missing/stale rate; currency mismatch; zero basis; stale approval; quota/budget race; seller rights revoke.
- **Результат и обратная связь:** Понятное предложение цены и причина отказа; accepted order не меняется.
- **Связи для R1.0B:** FX→ORG/Catalog/Storefront/Sales/Audit; older parked headers vs scoped CR/source changes need adjudication..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-13 — Складское поступление

**Персоны:** Warehouse operator with object grant.  
**Scope:** CORE quantity R1; valuation separately HOLD.  
**Master candidate references:** 5 primary / 2 related (см. R1.0A; не evidence).  
**Источники:** D025 [RM-COMMERCE-INVENTORY-COMPLETION-R1.md](../../docs/spec/RM-COMMERCE-INVENTORY-COMPLETION-R1.md); D054 [RM-INVENTORY-FUNCTIONAL-COMPLETION-R1.md](../../docs/spec/RM-INVENTORY-FUNCTIONAL-COMPLETION-R1.md); D055 [RM-INVENTORY-VALUATION-R1.md](../../docs/spec/RM-INVENTORY-VALUATION-R1.md); D067 [RM-ORG-FUNCTIONAL-DEPTH-R1-12-PASSES.md](../../docs/spec/RM-ORG-FUNCTIONAL-DEPTH-R1-12-PASSES.md); D091 [RM-SERVICE-FIRST-SALES-INVENTORY-R1.2.md](../../docs/spec/RM-SERVICE-FIRST-SALES-INVENTORY-R1.2.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-13.S01` — Выбрать ACTIVE WAREHOUSE и PUBLISHED PRODUCT.
2. `UP-13.S02` — Проверить единицу измерения, количество и разрешение.
3. `UP-13.S03` — Оприходовать с requestKey и reason.
4. `UP-13.S04` — Перечитать immutable movement и balance.
5. `UP-13.S05` — Выполнить допущенную коррекцию/write-off с reason и правами.
6. `UP-13.S06` — Повторить операцию после потерянного ответа и сверить историю.

- **Переходы / owner state:** on_hand≥reserved≥0; receiving/adjustment immutable posting, no balance CRUD.
- **Альтернативы и негативные ветви:** Wrong warehouse/SKU; insufficient available adjustment; same key mismatch; concurrent receives; disable location race.
- **Результат и обратная связь:** Ровно одна проводка и правильный остаток, ошибка без побочного эффекта.
- **Связи для R1.0B:** ORG/Catalog/IAM→Inventory→Canonical Fact; cost layers/FIFO not implied..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-14 — Перемещение/инвентаризация

**Персоны:** Warehouse operator/manager with both scopes; auditor.  
**Scope:** CORE quantity transfer/stocktake; valuation separate.  
**Master candidate references:** 7 primary / 7 related (см. R1.0A; не evidence).  
**Источники:** D021 [DEC-B4-GEO-NOM-MULTIDIMENSIONAL.md](../../docs/design/intelligent-commerce/DEC-B4-GEO-NOM-MULTIDIMENSIONAL.md); D025 [RM-COMMERCE-INVENTORY-COMPLETION-R1.md](../../docs/spec/RM-COMMERCE-INVENTORY-COMPLETION-R1.md); D054 [RM-INVENTORY-FUNCTIONAL-COMPLETION-R1.md](../../docs/spec/RM-INVENTORY-FUNCTIONAL-COMPLETION-R1.md); D055 [RM-INVENTORY-VALUATION-R1.md](../../docs/spec/RM-INVENTORY-VALUATION-R1.md); D067 [RM-ORG-FUNCTIONAL-DEPTH-R1-12-PASSES.md](../../docs/spec/RM-ORG-FUNCTIONAL-DEPTH-R1-12-PASSES.md); D091 [RM-SERVICE-FIRST-SALES-INVENTORY-R1.2.md](../../docs/spec/RM-SERVICE-FIRST-SALES-INVENTORY-R1.2.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-14.S01` — Выбрать исходный и целевой активные склады.
2. `UP-14.S02` — Проверить available и UOM; выполнить transfer с ключом.
3. `UP-14.S03` — Перечитать две согласованные ноги и общий итог.
4. `UP-14.S04` — Открыть stocktake, зафиксировать counted/book evidence.
5. `UP-14.S05` — Post adjustment по owner contract, не ниже резерва.
6. `UP-14.S06` — Выполнить reconciliation/as-of read, объяснить расхождение.

- **Переходы / owner state:** Transfer atomic debit+credit; stocktake DRAFT→POSTED where admitted; immutable posted evidence.
- **Альтернативы и негативные ветви:** Foreign second warehouse; reserve race; insufficient quantity; duplicate transfer; stocktake vs receipt; stale/as-of snapshot.
- **Результат и обратная связь:** Два movement receipts, conservation, корректные остатки и отдельная история discrepancy.
- **Связи для R1.0B:** Inventory→ORG/Catalog/INT/Radar; I03 not recovered simply by later adjustment..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-15 — Продажа и резерв

**Персоны:** Seller manager; CRM employee; buyer where checkout route.  
**Scope:** CORE BUS, one order engine.  
**Master candidate references:** 11 primary / 20 related (см. R1.0A; не evidence).  
**Источники:** D025 [RM-COMMERCE-INVENTORY-COMPLETION-R1.md](../../docs/spec/RM-COMMERCE-INVENTORY-COMPLETION-R1.md); D028 [RM-CORE-FUNCTIONAL-CLOSURE-R1.md](../../docs/spec/RM-CORE-FUNCTIONAL-CLOSURE-R1.md); D066 [RM-ORG-CRM-R1.md](../../docs/spec/RM-ORG-CRM-R1.md); D081 [RM-QR-R1.4-CANONICAL-FUNCTIONAL-TECHNICAL-CONTRACT.md](../../docs/spec/RM-QR-R1.4-CANONICAL-FUNCTIONAL-TECHNICAL-CONTRACT.md); D082 [RM-R2.1-COMMERCIAL-CORE-HARDENING-E2E-ADMISSION.md](../../docs/spec/RM-R2.1-COMMERCIAL-CORE-HARDENING-E2E-ADMISSION.md); D087 [RM-SALES-AUTOORDER-FUNCTIONAL-DEPTH-R1-12-PASSES.md](../../docs/spec/RM-SALES-AUTOORDER-FUNCTIONAL-DEPTH-R1-12-PASSES.md); D091 [RM-SERVICE-FIRST-SALES-INVENTORY-R1.2.md](../../docs/spec/RM-SERVICE-FIRST-SALES-INVENTORY-R1.2.md); D092 [RM-STOREFRONT-AUTOORDER-R1.md](../../docs/spec/RM-STOREFRONT-AUTOORDER-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-15.S01` — Найти клиента/offer/SKU и warehouse.
2. `UP-15.S02` — Сформировать допустимый заказ/checkout с price snapshot.
3. `UP-15.S03` — Перечитать PLACED и receipt, проверить buyer/customer link.
4. `UP-15.S04` — Seller подтверждает заказ, Inventory атомарно резервирует полные линии.
5. `UP-15.S05` — Получить статус/резервы, передать в picking или разрешённый execution channel.
6. `UP-15.S06` — Выполнить допустимую отмену/исполнение, читать историю.

- **Переходы / owner state:** PLACED→CONFIRMED→PREPARING/COMPLETED per channel; CANCELLED only legal transition.
- **Альтернативы и негативные ветви:** Price drift; insufficient stock; duplicate checkout; oversell; reverse SKU lock order; grant revoke; archived customer/offer; partial not assumed.
- **Результат и обратная связь:** Подтверждение или отказ без orphan reservation/order/fact; immutable price.
- **Связи для R1.0B:** CRM/Catalog/Storefront/FX→Sales→Inventory→Fact; separate proof-required channel..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-16 — QR checkout

**Персоны:** Anonymous visitor then verified buyer; seller.  
**Scope:** CORE QR list-price; actual mobile/browser G2 separate.  
**Master candidate references:** 11 primary / 17 related (см. R1.0A; не evidence).  
**Источники:** D069 [RM-QR-00-QR-01-CODE-TRACE-AND-GATES.md](../../docs/spec/RM-QR-00-QR-01-CODE-TRACE-AND-GATES.md); D070 [RM-QR-02A-FILES-PUBLIC-PRODUCT-MEDIA.md](../../docs/spec/RM-QR-02A-FILES-PUBLIC-PRODUCT-MEDIA.md); D071 [RM-QR-02B-LIVE-REGIONAL-AVAILABILITY.md](../../docs/spec/RM-QR-02B-LIVE-REGIONAL-AVAILABILITY.md); D072 [RM-QR-03A-SERVICE-FIRST-CHECKOUT-ADMISSION.md](../../docs/spec/RM-QR-03A-SERVICE-FIRST-CHECKOUT-ADMISSION.md); D073 [RM-QR-03B-ORDER-REFERENCE-VERIFIED-READS.md](../../docs/spec/RM-QR-03B-ORDER-REFERENCE-VERIFIED-READS.md); D079 [RM-QR-R1-ALIGNMENT-BUSINESS-FLOWS-STATE-MACHINES-DTO-QA.md](../../docs/spec/RM-QR-R1-ALIGNMENT-BUSINESS-FLOWS-STATE-MACHINES-DTO-QA.md); D080 [RM-QR-R1.3-IMPLEMENTATION-BLUEPRINT-AND-QUALIFICATION.md](../../docs/spec/RM-QR-R1.3-IMPLEMENTATION-BLUEPRINT-AND-QUALIFICATION.md); D081 [RM-QR-R1.4-CANONICAL-FUNCTIONAL-TECHNICAL-CONTRACT.md](../../docs/spec/RM-QR-R1.4-CANONICAL-FUNCTIONAL-TECHNICAL-CONTRACT.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-16.S01` — Scan stable published product QR and read safe card.
2. `UP-16.S02` — Выбрать quantity/region and review price/availability.
3. `UP-16.S03` — Пройти verified email-first identity without exposing tenant membership.
4. `UP-16.S04` — Подтвердить exact offer/price version, execute checkout.
5. `UP-16.S05` — Получить stable order reference and scoped timeline.
6. `UP-16.S06` — Открыть заказ после подтверждения идентичности, повторить receipt lookup.

- **Переходы / owner state:** Public card read→verified checkout→PLACED; stable ref not bearer permission.
- **Альтернативы и негативные ветви:** Unpublished/revoked offer, stale price, expired proof, foreign buyer, duplicate replay, seller suspend race.
- **Результат и обратная связь:** Order receipt/status/lines visible authorized buyer; no secret pickup token on public card.
- **Связи для R1.0B:** QR/Storefront/GEO/Inventory→IAM→Sales/CRM; no reservation on advisory preview..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-17 — Переговоры о цене

**Персоны:** Verified buyer and seller.  
**Scope:** CORE bounded quote; commercial counter/TTL parameters UAT candidate.  
**Master candidate references:** 3 primary / 2 related (см. R1.0A; не evidence).  
**Источники:** D074 [RM-QR-04-NEGOTIATION-AND-ACCEPTED-QUOTE-CHECKOUT.md](../../docs/spec/RM-QR-04-NEGOTIATION-AND-ACCEPTED-QUOTE-CHECKOUT.md); D079 [RM-QR-R1-ALIGNMENT-BUSINESS-FLOWS-STATE-MACHINES-DTO-QA.md](../../docs/spec/RM-QR-R1-ALIGNMENT-BUSINESS-FLOWS-STATE-MACHINES-DTO-QA.md); D080 [RM-QR-R1.3-IMPLEMENTATION-BLUEPRINT-AND-QUALIFICATION.md](../../docs/spec/RM-QR-R1.3-IMPLEMENTATION-BLUEPRINT-AND-QUALIFICATION.md); D081 [RM-QR-R1.4-CANONICAL-FUNCTIONAL-TECHNICAL-CONTRACT.md](../../docs/spec/RM-QR-R1.4-CANONICAL-FUNCTIONAL-TECHNICAL-CONTRACT.md); D087 [RM-SALES-AUTOORDER-FUNCTIONAL-DEPTH-R1-12-PASSES.md](../../docs/spec/RM-SALES-AUTOORDER-FUNCTIONAL-DEPTH-R1-12-PASSES.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-17.S01` — Buyer открывает допустимое предложение и делает proposal.
2. `UP-17.S02` — Seller принимает, отклоняет или counter по очередности.
3. `UP-17.S03` — Buyer отвечает на актуальную версию.
4. `UP-17.S04` — При соглашении создать sealed accepted quote.
5. `UP-17.S05` — Buyer подтверждает checkout по exact quote/identity.
6. `UP-17.S06` — При expiry/withdraw/reject перечитать итог, начать новый допустимый процесс.

- **Переходы / owner state:** AWAITING_SELLER↔AWAITING_BUYER→AGREED/REJECTED/WITHDRAWN/EXPIRED; quote AVAILABLE→consumed per owner.
- **Альтернативы и негативные ветви:** Wrong turn; changed quantity/currency; stale revision; double acceptance/checkout; expiry exact cutoff; no invented discount floor.
- **Результат и обратная связь:** Обе стороны видят историю предложений и один immutable priced order либо terminal outcome.
- **Связи для R1.0B:** SALES owns proposal/order; IAM/Storefront/FX gates; 3 counters/48h not approved production..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-18 — Комплектация и выдача

**Персоны:** Scoped warehouse staff, verified buyer.  
**Scope:** CORE QR pickup, optional packaging separate.  
**Master candidate references:** 12 primary / 7 related (см. R1.0A; не evidence).  
**Источники:** D012 [RM-DEC-FUL-01-EXECUTION-CHANNEL-R1.md](../../docs/architecture/RM-DEC-FUL-01-EXECUTION-CHANNEL-R1.md); D075 [RM-QR-05-06-PREPARATION-HANDOVER-QUALIFICATION.md](../../docs/spec/RM-QR-05-06-PREPARATION-HANDOVER-QUALIFICATION.md); D076 [RM-QR-06B-CONCURRENT-HANDOVER-QUALIFICATION.md](../../docs/spec/RM-QR-06B-CONCURRENT-HANDOVER-QUALIFICATION.md); D078 [RM-QR-08-PACKAGING-SERVICE-FIRST-R0-R1-2026-11-22.md](../../docs/spec/RM-QR-08-PACKAGING-SERVICE-FIRST-R0-R1-2026-11-22.md); D081 [RM-QR-R1.4-CANONICAL-FUNCTIONAL-TECHNICAL-CONTRACT.md](../../docs/spec/RM-QR-R1.4-CANONICAL-FUNCTIONAL-TECHNICAL-CONTRACT.md); D091 [RM-SERVICE-FIRST-SALES-INVENTORY-R1.2.md](../../docs/spec/RM-SERVICE-FIRST-SALES-INVENTORY-R1.2.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-18.S01` — Открыть CONFIRMED заказ с полными ACTIVE reservations.
2. `UP-18.S02` — Start preparation, сверить каждую линию физически.
3. `UP-18.S03` — Mark READY only with complete pick.
4. `UP-18.S04` — Verified buyer запрашивает одноразовый pickup proof.
5. `UP-18.S05` — Scoped staff делает restricted preview, затем явно подтверждает выдачу.
6. `UP-18.S06` — Перечитать COMPLETED receipt/history и movement; повтор после потерянного ответа.

- **Переходы / owner state:** CONFIRMED→PREPARING→READY_FOR_PICKUP→COMPLETED; proof issued/consumed/revoked/expired logical.
- **Альтернативы и негативные ветви:** Wrong warehouse, partial pick, expired/reused proof, concurrent scans, crash before/after commit, generic fulfillment denied for proof-required order.
- **Результат и обратная связь:** READY не списывает запас; один handover/debit; receipt доступен только authorized actor.
- **Связи для R1.0B:** SALES/Picking/IAM/Inventory/QR; no-show/reschedule READY decision HOLD; packaging no fake posting..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-19 — Отмена заказа

**Персоны:** Authorized seller/buyer depending owner policy.  
**Scope:** CORE legal cancellation; READY no-show separate.  
**Master candidate references:** 2 primary / 2 related (см. R1.0A; не evidence).  
**Источники:** D025 [RM-COMMERCE-INVENTORY-COMPLETION-R1.md](../../docs/spec/RM-COMMERCE-INVENTORY-COMPLETION-R1.md); D028 [RM-CORE-FUNCTIONAL-CLOSURE-R1.md](../../docs/spec/RM-CORE-FUNCTIONAL-CLOSURE-R1.md); D081 [RM-QR-R1.4-CANONICAL-FUNCTIONAL-TECHNICAL-CONTRACT.md](../../docs/spec/RM-QR-R1.4-CANONICAL-FUNCTIONAL-TECHNICAL-CONTRACT.md); D087 [RM-SALES-AUTOORDER-FUNCTIONAL-DEPTH-R1-12-PASSES.md](../../docs/spec/RM-SALES-AUTOORDER-FUNCTIONAL-DEPTH-R1-12-PASSES.md); D091 [RM-SERVICE-FIRST-SALES-INVENTORY-R1.2.md](../../docs/spec/RM-SERVICE-FIRST-SALES-INVENTORY-R1.2.md); D100 [RM-TASK-01B-R3-CANCELLATION-RECONCILIATION.md](../../docs/spec/RM-TASK-01B-R3-CANCELLATION-RECONCILIATION.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-19.S01` — Найти заказ и допустимый статус.
2. `UP-19.S02` — Запросить cancel с reason/version/key.
3. `UP-19.S03` — Проверить конфликт confirm/fulfill/pick и правила канала.
4. `UP-19.S04` — Атомарно освободить активные резервы если отмена допустима.
5. `UP-19.S05` — Прочитать cancelled outcome, history, stock.
6. `UP-19.S06` — При необходимости инициировать отдельный CRM/TASK review только в допущенном scope.

- **Переходы / owner state:** Legal states→CANCELLED; COMPLETED/READY cannot be freely cancelled; return separate.
- **Альтернативы и негативные ветви:** Cancel vs fulfill both orders; repeat release; stale status; partial failure; unauthorized actor; no auto CRM task cancellation.
- **Результат и обратная связь:** Один terminal outcome; no double release, понятный отказ при недопустимой отмене.
- **Связи для R1.0B:** SALES→Inventory→Fact; CRM/TASK review separate manual; F03..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-20 — Возврат

**Персоны:** Verified buyer, return reviewer, scoped receiving staff.  
**Scope:** CORE bounded physical RMA; financial refund not admitted.  
**Master candidate references:** 6 primary / 2 related (см. R1.0A; не evidence).  
**Источники:** D025 [RM-COMMERCE-INVENTORY-COMPLETION-R1.md](../../docs/spec/RM-COMMERCE-INVENTORY-COMPLETION-R1.md); D077 [RM-QR-07-08-RETURNS-AND-SERVICES-SERVICE-FIRST-R1.md](../../docs/spec/RM-QR-07-08-RETURNS-AND-SERVICES-SERVICE-FIRST-R1.md); D079 [RM-QR-R1-ALIGNMENT-BUSINESS-FLOWS-STATE-MACHINES-DTO-QA.md](../../docs/spec/RM-QR-R1-ALIGNMENT-BUSINESS-FLOWS-STATE-MACHINES-DTO-QA.md); D081 [RM-QR-R1.4-CANONICAL-FUNCTIONAL-TECHNICAL-CONTRACT.md](../../docs/spec/RM-QR-R1.4-CANONICAL-FUNCTIONAL-TECHNICAL-CONTRACT.md); D113 [RM-MVP-CLOSURE-FREEZE-R1.md](../../docs/strategy/RM-MVP-CLOSURE-FREEZE-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-20.S01` — Открыть completed handover and create RMA for eligible lines.
2. `UP-20.S02` — Authorized reviewer принимает решение approve/reject.
3. `UP-20.S03` — Подтвердить физический приём с proof where required.
4. `UP-20.S04` — Зафиксировать осмотр/диспозицию, количество и evidence.
5. `UP-20.S05` — Провести допустимый RESTOCK/DISPOSE/quarantine resolution.
6. `UP-20.S06` — Перечитать return history, physical ledger и допустимый outcome.

- **Переходы / owner state:** REQUESTED→review→approved/rejected→received/inspected→owner disposition; exact actual states R0–R2 review, never rewrite completed order.
- **Альтернативы и негативные ветви:** Excess quantity; foreign warehouse; duplicate posting; conflicting quarantine resolve; cancel after receipt denied; money not implied.
- **Результат и обратная связь:** Одна физическая проводка на допустимую часть; сохранён исходный handover; no fake REFUNDED.
- **Связи для R1.0B:** Returns/Sales→Inventory→Fact/INT; Finance no-fake invariant; F04..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-21 — Связь покупателя и история

**Персоны:** Verified buyer, CRM employee, seller reader.  
**Scope:** CORE explicit link; full payment status post-MVP.  
**Master candidate references:** 15 primary / 11 related (см. R1.0A; не evidence).  
**Источники:** D001 [IAM-CRM-R22E-DELETION-RETENTION-POLICY.md](../../docs/architecture/IAM-CRM-R22E-DELETION-RETENTION-POLICY.md); D002 [IAM-CRM-R22F-OIDC-REVOCATION-OUTBOX.md](../../docs/architecture/IAM-CRM-R22F-OIDC-REVOCATION-OUTBOX.md); D066 [RM-ORG-CRM-R1.md](../../docs/spec/RM-ORG-CRM-R1.md); D073 [RM-QR-03B-ORDER-REFERENCE-VERIFIED-READS.md](../../docs/spec/RM-QR-03B-ORDER-REFERENCE-VERIFIED-READS.md); D081 [RM-QR-R1.4-CANONICAL-FUNCTIONAL-TECHNICAL-CONTRACT.md](../../docs/spec/RM-QR-R1.4-CANONICAL-FUNCTIONAL-TECHNICAL-CONTRACT.md); D116 [RM-PROJECT-KNOWLEDGE-AND-CRM-SERVICE-ROADMAP-R1.md](../../docs/strategy/RM-PROJECT-KNOWLEDGE-AND-CRM-SERVICE-ROADMAP-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-21.S01` — Открыть verified identity и авторизованный CRM context.
2. `UP-21.S02` — Установить explicit buyer link с доказательством.
3. `UP-21.S03` — Найти связанные заказы/lines/history по роли.
4. `UP-21.S04` — Проверить спорную/отозванную связь и допустимую коррекцию.
5. `UP-21.S05` — Перечитать buyer/seller timeline без чужих PII.
6. `UP-21.S06` — Показать payment status только при наличии authoritative finance contract.

- **Переходы / owner state:** Link active/revoked/disputed according owner; historical order stays immutable.
- **Альтернативы и негативные ветви:** Same email/name not proof; A/B mismatch; suspend/delete/revoke × read; stale link; paid claim without ledger.
- **Результат и обратная связь:** История только разрешённого клиента; revoke hides link-derived access, сохраняет ledger.
- **Связи для R1.0B:** IAM/CRM→Sales→Audit; F04, no automatic matching..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-22 — Задачи и сроки

**Персоны:** TASK manager, assigned employee, CRM reader for linked review.  
**Scope:** CORE basic TASK + Radar R0.1; R0.2/SLA parked.  
**Master candidate references:** 19 primary / 4 related (см. R1.0A; не evidence).  
**Источники:** D056 [RM-KF-RADAR-R0.1-OVERDUE-TASK-SIGNAL-R1.md](../../docs/spec/RM-KF-RADAR-R0.1-OVERDUE-TASK-SIGNAL-R1.md); D057 [RM-KF-RADAR-R0.2-SMART-DEADLINE-REMINDER-TEXT-R1.md](../../docs/spec/RM-KF-RADAR-R0.2-SMART-DEADLINE-REMINDER-TEXT-R1.md); D058 [RM-KF-RADAR-TASK-TIMING-CONTRACT-R1.md](../../docs/spec/RM-KF-RADAR-TASK-TIMING-CONTRACT-R1.md); D098 [RM-TASK-01B-CRM-INTERACTION-FOLLOWUP-R1.md](../../docs/spec/RM-TASK-01B-CRM-INTERACTION-FOLLOWUP-R1.md); D099 [RM-TASK-01B-R2-LIFECYCLE-HARDENING.md](../../docs/spec/RM-TASK-01B-R2-LIFECYCLE-HARDENING.md); D100 [RM-TASK-01B-R3-CANCELLATION-RECONCILIATION.md](../../docs/spec/RM-TASK-01B-R3-CANCELLATION-RECONCILIATION.md); D101 [RM-TASK-01B-R3.1-QUEUE-RECONCILIATION-HARDENING.md](../../docs/spec/RM-TASK-01B-R3.1-QUEUE-RECONCILIATION-HARDENING.md); D102 [RM-TASK-01B-R3.2-OPERATIONAL-RECONCILIATION.md](../../docs/spec/RM-TASK-01B-R3.2-OPERATIONAL-RECONCILIATION.md); D103 [RM-TASK-01B-R3.2B-SLA-POLICY-DURABLE-OUTBOX-FOUNDATION.md](../../docs/spec/RM-TASK-01B-R3.2B-SLA-POLICY-DURABLE-OUTBOX-FOUNDATION.md); D104 [RM-TASK-R2-SERVICE-FOUNDATION.md](../../docs/spec/RM-TASK-R2-SERVICE-FOUNDATION.md); D113 [RM-MVP-CLOSURE-FREEZE-R1.md](../../docs/strategy/RM-MVP-CLOSURE-FREEZE-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-22.S01` — Manager creates task and assigns active employee.
2. `UP-22.S02` — Employee list/get, start, block/resume, complete.
3. `UP-22.S03` — Manager reassigns OPEN/BLOCKED, requeues or explicitly cancels unfinished task.
4. `UP-22.S04` — Manager archives COMPLETED; inspect immutable events.
5. `UP-22.S05` — Read due/completed calendar, overdue/timeliness under current scope.
6. `UP-22.S06` — Reconcile selected CRM-cancelled source task manually with dual grants.

- **Переходы / owner state:** QUEUED→OPEN→IN_PROGRESS↔BLOCKED→COMPLETED→ARCHIVED; legal unfinished→CANCELLED; requeue only OPEN/BLOCKED.
- **Альтернативы и негативные ветви:** Revoked assignee; same CAS; IN_PROGRESS must block before queue; source cancellation no automatic effect; exact replay/superseded receipt.
- **Результат и обратная связь:** Видимый список/статус/срок/история; корректный overdue; pending reconciliation; no fabricated reminder.
- **Связи для R1.0B:** TASK/CRM/IAM→Radar; R3 supersedes old cancellation-decision, SLA/EVT automation separately gated..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-23 — Достоверные метрики

**Персоны:** Authorized analyst/manager with dimension/warehouse grants.  
**Scope:** Approved bounded INT-01; runtime qualification separate.  
**Master candidate references:** 20 primary / 0 related (см. R1.0A; не evidence).  
**Источники:** D003 [RM-B4.7-SAFE-REBUILD.md](../../docs/architecture/RM-B4.7-SAFE-REBUILD.md); D004 [RM-B4.8-AUTHORIZED-ANALYTICAL-READ.md](../../docs/architecture/RM-B4.8-AUTHORIZED-ANALYTICAL-READ.md); D015 [RM-MATHEMATICAL-INTEGRITY-CONTRACT-R1.md](../../docs/architecture/RM-MATHEMATICAL-INTEGRITY-CONTRACT-R1.md); D016 [RM-MATHEMATICAL-INTEGRITY-CONTRACT-R2.md](../../docs/architecture/RM-MATHEMATICAL-INTEGRITY-CONTRACT-R2.md); D021 [DEC-B4-GEO-NOM-MULTIDIMENSIONAL.md](../../docs/design/intelligent-commerce/DEC-B4-GEO-NOM-MULTIDIMENSIONAL.md); D022 [RM-B4.5D.0-BUSINESS-SCENARIO-BANK.md](../../docs/design/intelligent-commerce/RM-B4.5D.0-BUSINESS-SCENARIO-BANK.md); D049 [RM-INSIGHT-FIN-ADAPT-R1-CRM-ANALYTICS-COMPUTATION.md](../../docs/spec/RM-INSIGHT-FIN-ADAPT-R1-CRM-ANALYTICS-COMPUTATION.md); D050 [RM-INSIGHT-R1-OPERATIONAL-ANALYTICS-PERFORMANCE.md](../../docs/spec/RM-INSIGHT-R1-OPERATIONAL-ANALYTICS-PERFORMANCE.md); D051 [RM-INTELLIGENT-COMMERCE-EXECUTION-DAG-R1.json](../../docs/spec/RM-INTELLIGENT-COMMERCE-EXECUTION-DAG-R1.json); D052 [RM-INTELLIGENT-COMMERCE-EXECUTION-DAG-R1.md](../../docs/spec/RM-INTELLIGENT-COMMERCE-EXECUTION-DAG-R1.md); D053 [RM-INTELLIGENT-COMMERCE-MASTER-R1.md](../../docs/spec/RM-INTELLIGENT-COMMERCE-MASTER-R1.md); D063 [RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md](../../docs/spec/RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-23.S01` — Выбрать tenant, metric/method, период, фильтры/dimensions.
2. `UP-23.S02` — Запросить qualified read с нужной currency/UOM.
3. `UP-23.S03` — Прочитать значение, quality, coverage, asOf/source revision.
4. `UP-23.S04` — При наличии разрешения проверить drilldown/lineage and comparable periods.
5. `UP-23.S05` — Повторить чтение после late fact, replay or controlled generation switch.
6. `UP-23.S06` — При PARTIAL/STALE/MISSING получить явное объяснение и безопасный retry path.

- **Переходы / owner state:** L0 owner fact→L1/L2/L3; generation BUILD/rebuild/prove/activate per contract; READY only qualified.
- **Альтернативы и негативные ветви:** Duplicate/out-of-order; exact distinct rollup; no mixed currencies/UOM; zero vs unknown; period DST; revoke; G1/G2 stale proof.
- **Результат и обратная связь:** Воспроизводимый результат/допустимый fallback, scope and reason; no zero fabricated.
- **Связи для R1.0B:** Owner Fact→INT→authorized read/Scheduler; no production gate inherited from history..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-24 — Customer/Warehouse 360 и ABC/XYZ

**Персоны:** Sales/CRM manager, warehouse manager, analyst.  
**Scope:** Approved INT-02/03 bounded; no forecasting/procurement automation.  
**Master candidate references:** 0 primary / 25 related (см. R1.0A; не evidence).  
**Источники:** D049 [RM-INSIGHT-FIN-ADAPT-R1-CRM-ANALYTICS-COMPUTATION.md](../../docs/spec/RM-INSIGHT-FIN-ADAPT-R1-CRM-ANALYTICS-COMPUTATION.md); D050 [RM-INSIGHT-R1-OPERATIONAL-ANALYTICS-PERFORMANCE.md](../../docs/spec/RM-INSIGHT-R1-OPERATIONAL-ANALYTICS-PERFORMANCE.md); D053 [RM-INTELLIGENT-COMMERCE-MASTER-R1.md](../../docs/spec/RM-INTELLIGENT-COMMERCE-MASTER-R1.md); D054 [RM-INVENTORY-FUNCTIONAL-COMPLETION-R1.md](../../docs/spec/RM-INVENTORY-FUNCTIONAL-COMPLETION-R1.md); D055 [RM-INVENTORY-VALUATION-R1.md](../../docs/spec/RM-INVENTORY-VALUATION-R1.md); D063 [RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md](../../docs/spec/RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md); [RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md](../../docs/spec/RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-24.S01` — Выбрать конкретного клиента или warehouse/SKU scope.
2. `UP-24.S02` — Получить разрешённую совокупность history/orders/interactions or balance/reservation/movements.
3. `UP-24.S03` — Рассчитать согласованные count/amount/recency or turnover where admitted.
4. `UP-24.S04` — Выбрать явно квалифицированный ABC basis and XYZ window; проверить unit/currency coverage.
5. `UP-24.S05` — Открыть owner evidence and interpret classification.
6. `UP-24.S06` — Сопоставить периоды, получить manual decision path или reason why unavailable.

- **Переходы / owner state:** 360 is read composition not owner store; quality READY/PARTIAL etc; no inferred COGS.
- **Альтернативы и негативные ветви:** Missing history/UOM, no sales vs out-of-stock, order count vs units, customer link revoke, aggregate category distinct.
- **Результат и обратная связь:** Единая карточка с доказуемыми данными, no unsupported debt/churn/value claims.
- **Связи для R1.0B:** CRM/Sales/Inventory/TASK→INT→read; full composite route needs R1.0B, F06..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-25 — Тренды, аномалии и заключения

**Персоны:** Analyst/manager.  
**Scope:** B5 observation/interpretation bounded; decision BLOCKED.  
**Master candidate references:** 94 primary / 19 related (см. R1.0A; не evidence).  
**Источники:** D005 [RM-B5-EXECUTION-HANDOFF-R1.md](../../docs/architecture/RM-B5-EXECUTION-HANDOFF-R1.md); D006 [RM-B5.1-BUSINESS-OBSERVATION.md](../../docs/architecture/RM-B5.1-BUSINESS-OBSERVATION.md); D007 [RM-B5.2-OBSERVED-SERIES-DYNAMICS.md](../../docs/architecture/RM-B5.2-OBSERVED-SERIES-DYNAMICS.md); D008 [RM-B5.3-PATTERN-ANOMALY.md](../../docs/architecture/RM-B5.3-PATTERN-ANOMALY.md); D009 [RM-B5.4-FACTOR-EVIDENCE.md](../../docs/architecture/RM-B5.4-FACTOR-EVIDENCE.md); D010 [RM-B5.5-DETERMINISTIC-CONCLUSION.md](../../docs/architecture/RM-B5.5-DETERMINISTIC-CONCLUSION.md); D011 [RM-B5.5R-CONCLUSION-INTEGRITY.md](../../docs/architecture/RM-B5.5R-CONCLUSION-INTEGRITY.md); D015 [RM-MATHEMATICAL-INTEGRITY-CONTRACT-R1.md](../../docs/architecture/RM-MATHEMATICAL-INTEGRITY-CONTRACT-R1.md); D016 [RM-MATHEMATICAL-INTEGRITY-CONTRACT-R2.md](../../docs/architecture/RM-MATHEMATICAL-INTEGRITY-CONTRACT-R2.md); D022 [RM-B4.5D.0-BUSINESS-SCENARIO-BANK.md](../../docs/design/intelligent-commerce/RM-B4.5D.0-BUSINESS-SCENARIO-BANK.md); D053 [RM-INTELLIGENT-COMMERCE-MASTER-R1.md](../../docs/spec/RM-INTELLIGENT-COMMERCE-MASTER-R1.md); D063 [RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md](../../docs/spec/RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-25.S01` — Выбрать сопоставимые закрытые периоды/метрики и явную materiality policy.
2. `UP-25.S02` — Получить observations with evidence and quality.
3. `UP-25.S03` — Оценить trend/rolling window/anomaly where admitted.
4. `UP-25.S04` — Сопоставить факторы без заявления недоказанной причины.
5. `UP-25.S05` — Прочитать conclusion либо abstention, hypotheses and evidence references.
6. `UP-25.S06` — Вручную проверить suggested source/check, повторить при новом доказательстве.

- **Переходы / owner state:** OBSERVATION/TREND/ANOMALY/FACTOR/CAUSE lanes; CONCLUDED/ABSTAINED; DecisionEligibility BLOCKED.
- **Альтернативы и негативные ветви:** Zero baseline; insufficient history; conflicting/ambiguous evidence; stale revision; stockout vs demand; mixed route; unsupported forecast.
- **Результат и обратная связь:** Объяснимый вывод или явное воздержание, источник и причины; no autonomous action.
- **Связи для R1.0B:** INT→authorized human read; future signal admission not implied; F07..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-26 — Radar и устранение проблемы

**Персоны:** Manager/assignee/warehouse-scoped reader.  
**Scope:** R0.1 current scope; I01 qualification candidate and R0.2+ separate admission.  
**Master candidate references:** 0 primary / 31 related (см. R1.0A; не evidence).  
**Источники:** D027 [RM-COMPETE-R1-POST-STABILIZATION-KILLER-FEATURES.md](../../docs/spec/RM-COMPETE-R1-POST-STABILIZATION-KILLER-FEATURES.md); D053 [RM-INTELLIGENT-COMMERCE-MASTER-R1.md](../../docs/spec/RM-INTELLIGENT-COMMERCE-MASTER-R1.md); D056 [RM-KF-RADAR-R0.1-OVERDUE-TASK-SIGNAL-R1.md](../../docs/spec/RM-KF-RADAR-R0.1-OVERDUE-TASK-SIGNAL-R1.md); D057 [RM-KF-RADAR-R0.2-SMART-DEADLINE-REMINDER-TEXT-R1.md](../../docs/spec/RM-KF-RADAR-R0.2-SMART-DEADLINE-REMINDER-TEXT-R1.md); D058 [RM-KF-RADAR-TASK-TIMING-CONTRACT-R1.md](../../docs/spec/RM-KF-RADAR-TASK-TIMING-CONTRACT-R1.md); D063 [RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md](../../docs/spec/RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md); D086 [RM-RADAR-VISION-R1-INTELLIGENT-BUSINESS-CONTROL-CENTER.md](../../docs/spec/RM-RADAR-VISION-R1-INTELLIGENT-BUSINESS-CONTROL-CENTER.md); [RM-RADAR-EVT-INVENTORY-R1.md](../../docs/spec/RM-RADAR-EVT-INVENTORY-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-26.S01` — Просмотреть разрешённые overdue/calendar signals.
2. `UP-26.S02` — В будущей допущенной I01 vertical настроить versioned per-position thresholds and qualified UOM.
3. `UP-26.S03` — Оценить authoritative availability/state; прочитать current severity/quality/asOf.
4. `UP-26.S04` — Открыть source detail, передать задачу ответственному вручную по действующим grants.
5. `UP-26.S05` — Выполнить owner business action вне Radar, повторно оценить.
6. `UP-26.S06` — Проверить recovery/escalation/history; отсутствие дублирующего signal/notification.

- **Переходы / owner state:** I01 NORMAL/WARNING/CRITICAL; UNKNOWN quality not recovery; C<W<R hysteresis; I03 recorded discrepancy separate.
- **Альтернативы и негативные ветви:** Reserved reduces availability without STOCK_MOVEMENT; missing zero; scope loss; generation switch; stale proof; late data; no auto release.
- **Результат и обратная связь:** Проблема видима даже без EVT; history/source evidence; recovery only owner-confirmed; no write from read.
- **Связи для R1.0B:** TASK/Inventory/INT→owner evaluation→Radar→EVT only admitted; I01 source candidate F08; performance gates..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-27 — Event Builder / Inbox

**Персоны:** EVT policy manager, preview/simulation actor, scoped recipient, worker.  
**Scope:** Approved bounded EVT-01; ACTIVE/external send and expanded sources not admitted by this review.  
**Master candidate references:** 0 primary / 11 related (см. R1.0A; не evidence).  
**Источники:** D040 [RM-EVENT-TRANSPORT-POSTGRES-OUTBOX-REDIS-READINESS-R1.md](../../docs/spec/RM-EVENT-TRANSPORT-POSTGRES-OUTBOX-REDIS-READINESS-R1.md); D053 [RM-INTELLIGENT-COMMERCE-MASTER-R1.md](../../docs/spec/RM-INTELLIGENT-COMMERCE-MASTER-R1.md); D063 [RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md](../../docs/spec/RM-MVP-INTELLIGENCE-EVT-SCOPE-R1.md); D103 [RM-TASK-01B-R3.2B-SLA-POLICY-DURABLE-OUTBOX-FOUNDATION.md](../../docs/spec/RM-TASK-01B-R3.2B-SLA-POLICY-DURABLE-OUTBOX-FOUNDATION.md); [RM-EVT-IE06-MULTI-DOMAIN-ADMISSION-R1.md](../../docs/spec/RM-EVT-IE06-MULTI-DOMAIN-ADMISSION-R1.md); [RM-EVT-UNIVERSAL-R1.0.md](../../docs/spec/RM-EVT-UNIVERSAL-R1.0.md); [RM-RADAR-EVT-INVENTORY-R1.md](../../docs/spec/RM-RADAR-EVT-INVENTORY-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-27.S01` — Создать draft с типизированным source/event schema.
2. `UP-27.S02` — Выбрать conditions, explicit recipients, template/action allowed parameters.
3. `UP-27.S03` — Сохранить immutable revision; открыть конкретную версию и проверить validation.
4. `UP-27.S04` — Выполнить preview и manual simulation с актуальными правами.
5. `UP-27.S05` — Только по admission активировать revision, process eligible trigger/receipt; повтор/lease recovery.
6. `UP-27.S06` — Получатель читает authorized Inbox и отмечает прочитанным; manager pause/reopen/archive and audit.

- **Переходы / owner state:** DRAFT↔PAUSED→ARCHIVED; ACTIVE target absent; simulation PENDING/LEASED/SIMULATED/DEAD/UNKNOWN.
- **Альтернативы и негативные ветви:** Unknown condition/currency, stale rule, non-PLACED draft != delivery, replay candidate only, revoked audience/warehouse, duplicate intent, ambiguous delivery.
- **Результат и обратная связь:** Оператор видит version/evaluation/allowed delivery status; inbox read != resolved signal; no unauthorized send.
- **Связи для R1.0B:** Owner fact→EVT→Inbox; I01/INT/Reporting require explicit adapter; F09; list/search & approval lifecycle open..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-28 — Reporting

**Персоны:** Analyst/report manager, authorized recipient.  
**Scope:** P4.1A.5-Q→P4.2, publication separate; schedule/EVT separate.  
**Master candidate references:** 0 primary / 0 related (см. R1.0A; не evidence).  
**Источники:** D020 [RM-DEV-ACCEL-R1.md](../../docs/design/RM-DEV-ACCEL-R1.md); D049 [RM-INSIGHT-FIN-ADAPT-R1-CRM-ANALYTICS-COMPUTATION.md](../../docs/spec/RM-INSIGHT-FIN-ADAPT-R1-CRM-ANALYTICS-COMPUTATION.md); D051 [RM-INTELLIGENT-COMMERCE-EXECUTION-DAG-R1.json](../../docs/spec/RM-INTELLIGENT-COMMERCE-EXECUTION-DAG-R1.json); D052 [RM-INTELLIGENT-COMMERCE-EXECUTION-DAG-R1.md](../../docs/spec/RM-INTELLIGENT-COMMERCE-EXECUTION-DAG-R1.md); D053 [RM-INTELLIGENT-COMMERCE-MASTER-R1.md](../../docs/spec/RM-INTELLIGENT-COMMERCE-MASTER-R1.md); [RM-REPORTING-RADAR-EVT-INTEGRATION-R1.md](../../docs/spec/RM-REPORTING-RADAR-EVT-INTEGRATION-R1.md); [RM-REPORTING-FC-R1.0.md](../../docs/spec/RM-REPORTING-FC-R1.0.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-28.S01` — Выбрать template/report code, period and allowed scope.
2. `UP-28.S02` — Сформировать qualified dataset and evidence, handle quality rejection.
3. `UP-28.S03` — Render staged file, verify bytes/hash/scan and tenant binding.
4. `UP-28.S04` — Выполнить authoritative publication commit только после P4.2 admission.
5. `UP-28.S05` — Прочитать catalog, открыть/скачать по fresh owner/file rights.
6. `UP-28.S06` — При schedule, replacement/revocation or failure read outcome; notify only committed publication.

- **Переходы / owner state:** Dataset READY and file AVAILABLE != PUBLISHED; logical report/version vs format; proposed failure/supersession/revoke separate.
- **Альтернативы и негативные ветви:** Missing evidence, storage failure/orphan, stale proof, unauthorized download, multi-format duplicate, replay after revoke; report generation != delivery.
- **Результат и обратная связь:** Отчёт доступен только after owner commit, explicit failure reason, no public storage link; one logical notification where admitted.
- **Связи для R1.0B:** INT/Scheduler→Reporting→Files→Catalog/EVT/Radar; F10..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-29 — Аудит, сверка, деньги

**Персоны:** Auditor, owner, authorized finance reader.  
**Scope:** CORE negative finance invariants; full invoice/payment/allocation post-MVP.  
**Master candidate references:** 19 primary / 32 related (см. R1.0A; не evidence).  
**Источники:** D001 [IAM-CRM-R22E-DELETION-RETENTION-POLICY.md](../../docs/architecture/IAM-CRM-R22E-DELETION-RETENTION-POLICY.md); D015 [RM-MATHEMATICAL-INTEGRITY-CONTRACT-R1.md](../../docs/architecture/RM-MATHEMATICAL-INTEGRITY-CONTRACT-R1.md); D016 [RM-MATHEMATICAL-INTEGRITY-CONTRACT-R2.md](../../docs/architecture/RM-MATHEMATICAL-INTEGRITY-CONTRACT-R2.md); D037 [RM-DOMAIN-FIELDS-PRIVACY-DELETE-R1.md](../../docs/spec/RM-DOMAIN-FIELDS-PRIVACY-DELETE-R1.md); D054 [RM-INVENTORY-FUNCTIONAL-COMPLETION-R1.md](../../docs/spec/RM-INVENTORY-FUNCTIONAL-COMPLETION-R1.md); D055 [RM-INVENTORY-VALUATION-R1.md](../../docs/spec/RM-INVENTORY-VALUATION-R1.md); D083 [RM-R3-FUNCTIONAL-COVERAGE-R1.md](../../docs/spec/RM-R3-FUNCTIONAL-COVERAGE-R1.md); D094 [RM-SVC-R2-CONSOLIDATED-IMPLEMENTATION-PLAN.md](../../docs/spec/RM-SVC-R2-CONSOLIDATED-IMPLEMENTATION-PLAN.md); D095 [RM-SVC-R2-SERVICE-COMPLETION-CROSS-DOMAIN-CONSISTENCY.md](../../docs/spec/RM-SVC-R2-SERVICE-COMPLETION-CROSS-DOMAIN-CONSISTENCY.md); D116 [RM-PROJECT-KNOWLEDGE-AND-CRM-SERVICE-ROADMAP-R1.md](../../docs/strategy/RM-PROJECT-KNOWLEDGE-AND-CRM-SERVICE-ROADMAP-R1.md); [RM-SFC-FINANCE-R1.md](../../docs/spec/RM-SFC-FINANCE-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-29.S01` — Выбрать authorized history/period and owner scope.
2. `UP-29.S02` — Сопоставить order/return receipts, movements, reservations and canonical facts.
3. `UP-29.S03` — Прочитать sanitized audit and immutable business history.
4. `UP-29.S04` — Проверить math totals, source coverage and historical digests.
5. `UP-29.S05` — Проверить absence of unauthorized invoice/payment/refund posting.
6. `UP-29.S06` — Зафиксировать discrepancy, owner responsible and recheck; money workflow only separate CR.

- **Переходы / owner state:** Physical and financial effects separate; booked != paid/revenue; no fake status, retention/legal hold per policy.
- **Альтернативы и негативные ветви:** Cross-tenant audit/export; archived/suspended identity; replay/migration; late data; missing cost/ledger; unapproved erasure deadlines.
- **Результат и обратная связь:** Доказуемая сверка и причины расхождения без PII leak; no fictitious financial claims.
- **Связи для R1.0B:** Audit/Finance→IAM/CRM/Sales/Inventory/INT; F04, actual legal retention approval separate..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.

## UP-30 — Marketing и Subscription

**Персоны:** Tenant owner, marketing manager, consented contact.  
**Scope:** POST_MVP unless explicit CR.  
**Master candidate references:** 10 primary / 0 related (см. R1.0A; не evidence).  
**Источники:** D014 [RM-DUAL-PRODUCT-FOUNDATION-R1.md](../../docs/architecture/RM-DUAL-PRODUCT-FOUNDATION-R1.md); D027 [RM-COMPETE-R1-POST-STABILIZATION-KILLER-FEATURES.md](../../docs/spec/RM-COMPETE-R1-POST-STABILIZATION-KILLER-FEATURES.md); D047 [RM-IDENTITY-ORG-CRM-R0.md](../../docs/spec/RM-IDENTITY-ORG-CRM-R0.md); D093 [RM-SVC-MATURITY-COMPLETION-R2.md](../../docs/spec/RM-SVC-MATURITY-COMPLETION-R2.md); D113 [RM-MVP-CLOSURE-FREEZE-R1.md](../../docs/strategy/RM-MVP-CLOSURE-FREEZE-R1.md); D114 [RM-PRODUCT-STRATEGY-R2-SMB-QR.md](../../docs/strategy/RM-PRODUCT-STRATEGY-R2-SMB-QR.md); D115 [RM-PRODUCT-TARGETS-AND-KILLER-FEATURES-R1.md](../../docs/strategy/RM-PRODUCT-TARGETS-AND-KILLER-FEATURES-R1.md); D117 [RM-STRATEGY-R4-FUNCTIONAL-GAP-PRIORITIZATION.md](../../docs/strategy/RM-STRATEGY-R4-FUNCTIONAL-GAP-PRIORITIZATION.md); [RM-SFC-MARKETING-R1.md](../../docs/spec/RM-SFC-MARKETING-R1.md); [RM-SFC-SUBSCRIPTION-R1.md](../../docs/spec/RM-SFC-SUBSCRIPTION-R1.md).

**Маршрут (локальные step keys, не BSR):**
1. `UP-30.S01` — Просмотреть текущий plan/entitlement and allowed scope.
2. `UP-30.S02` — При отдельном допуске изменить plan/renew and verify quota/receipt.
3. `UP-30.S03` — При отдельном допуске настроить campaign purpose and audience.
4. `UP-30.S04` — Проверить consent и preview; authorized dispatch only after gate.
5. `UP-30.S05` — Прочитать status/suppression, revoke consent or pause campaign.
6. `UP-30.S06` — При failed renewal/quota exhaustion verify policy, retain business history.

- **Переходы / owner state:** Entitlement/renewal/campaign exact state models DECISION_REQUIRED; no inferred active workflows.
- **Альтернативы и негативные ветви:** Revoked consent, quota race, payment failure, repeat dispatch, foreign recipient; no mass external sending.
- **Результат и обратная связь:** Понятный entitlement/suppression/renewal outcome, no destruction of owner history.
- **Связи для R1.0B:** Subscription/Marketing→IAM/CRM/EVT/Finance only after approved scope; F11..
- **Status:** DOCUMENTARY_CANDIDATE / SOURCE_BINDING_OPEN / NOT_RUN. Точные guards, enum, DTO, разрешения, side effects и tests проверяются по действующему source, не выводятся из названия шага.
