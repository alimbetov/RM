# RM Frontend — техническое ревью и исправления R1

Проверенная база: `be3a33a506144657b80a4720989f902561692221`, ветка `base_dev`. Вход: roadmap frontend от 11 декабря 2026. Пакет ограничен существующими offline-прототипами и их квалификацией. Это не аудит всех backend owner services и не production-приёмка.

## Заключение

Проектная инвентаризация воспроизводима: 223 досье, 934 выбранные привязки, 236 групп; все 21 OpenAPI blob совпадают с индексом, 391 пара method/path с operationId повторно сверена с authored OpenAPI. Это подтверждает согласованность проектных источников, но не Java/Jackson/runtime parity. Прототипы действительно исполняются: исходные 70 сценариев прошли в native Node.js. При этом они пропускали дефекты на границе команд; семь из восьми новых регрессий воспроизводимо падали до исправления.

Приоритет — исправить реальные дефекты и получить исполняемые доказательства. Наращивание количества макетов само по себе не приближает live frontend к приёмке.

## Подтверждённые findings

Приоритет относится к указанной области. Дефекты синтетической модели не являются доказательством аналогичной уязвимости Java backend.

| ID | Приоритет / область | Воспроизведение и последствие | Исправление / статус |
|---|---|---|---|
| FE-REV-01 | P1 / offline stock integrity | `transfer` принимал `key='__proto__'`. Запись в обычный объект receipts не создавала собственный ключ; повтор возвращал POSTED и повторно списывал единицу: X/A 10 → 9 → 8. Объекты и числа также принимались как ключи через приведение типов. | Строковый ограниченный namespace `transfer-[a-z0-9-]{1,80}`; prototype names и пересечение с order/physical receipt keys отклоняются до движения. Native regression PASS. |
| FE-REV-02 | P2 / offline command boundary | `granted='false'` воспринимался как разрешение во всех трёх семействах команд; `scopes='AB'` принимался transfer, `scopes=null` вызывал исключение. Null command envelope также приводил к исключению. | Общая fail-closed проверка: объект команды, literal `true`, массив scope; fresh authorization до replay. Количество transfer ограничено 1–1000, как в UI. Native regression PASS. |
| FE-REV-03 | P1 / browser qualification | Реальный [run 48820000509 / job 150105954880](https://github.com/alimbetov/RM/actions/runs/48820000509/job/150105954880), attempt 1, SHA `0cce51aac591aa8479c861c35fedd629aaaf42ef`: Install browser FAILURE, UI step SKIPPED. Лог: `Playwright does not support chromium on ubuntu26.04-x64`. | `ubuntu-latest` заменён на `ubuntu-24.04`, совместимый с сохранённым Playwright 1.51.0. Требуется фактический successor run; исправление конфигурации не считается browser PASS. |
| FE-REV-04 | P1 / CI inventory | Проверка исходной базы возвращала `Workflow inventory mismatch or duplicates`: в реестре 45 workflow вместо 47; отсутствовали UX Offline Browser и Technical Inventory Evidence. | Оба существующих workflow явно рассмотрены и внесены с фактическими Git blob SHA. Inventory PASS, 13/13 тестов. Все 12 mandatory release workflow и политики допуска сохранены. |
| FE-REV-05 | P2 / browser coverage | CI вызывал Workspace/Workflow и Physical harness, но не открывал Multi-warehouse Lab. Native-тест engine не проверяет подключение UI, reset или mobile layout. Physical harness не проверял external/API requests. | В существующий harness добавлен Multi-warehouse при 1440/390px: движение, replay, оба отзыва scope, foreign tenant, reset, защита резервов, запрет суммирования складов, границы количества и isolation. Physical harness проверяет external/API requests. Код проверен синтаксически; execution OPEN. |
| FE-REV-06 | P2 / evidence applicability | Provenance перечислял только часть файлов; shared tokens не участвовали в push paths. Изменение используемого CSS могло не вызвать браузерную проверку. | Git blob manifest охватывает UX-дерево, tokens и workflow; tokens включены в trigger. Новые восемь boundary cases исполняются отдельным CI-шагом без изменения frozen denominator 70. |

Совместимость runner проверена по [исходнику Playwright v1.51.0](https://github.com/microsoft/playwright/blob/v1.51.0/packages/playwright-core/src/server/utils/hostPlatform.ts): Ubuntu 24.04 — явно поддерживаемая платформа. Подмена platform detection и пропуск установки зависимостей не применялись.

## Фактическая проверка

Локальный runtime: Node.js `v24.24.0`, Linux x86_64. CI сохраняет Node.js 22; локальный PASS не выдаётся за CI Node 22 или exact-SHA acceptance.

| Проверка | Результат |
|---|---|
| Legacy Workflow | 33/33 native PASS |
| Multi-warehouse | 7/7 native PASS |
| Multi-item order | 10/10 native PASS |
| Physical multi-item | 20/20 native PASS |
| Отдельные command boundary regressions | До исправления: 1 PASS / 7 FAIL; после: 8/8 PASS |
| Workflow inventory | 47/47, PASS; 13/13 тестов; 12 mandatory release identities сохранены |
| Python browser harnesses | `py_compile` PASS; браузерные assertions не исполнились |
| Authored contract reconciliation | 21/21 Git blob, 391/391 method/path/operationId |
| Public URL source audit | 0 REJECT, 30 существующих REVIEW; не является полной frontend/AST-проверкой |
| Browser / PostgreSQL / exact-SHA CI | Нового acceptance нет |

[Машиночитаемые native evidence и Git blob SHA](../frontend/r4-design/ux/TECH-REVIEW-R1-NATIVE-EVIDENCE.json) фиксируют исполненные случаи и проверенные исходники рабочего дерева. `reviewBaseSha` — родитель проверяемых исправлений, а не SHA их CI-приёмки. Исторические JSON evidence не перезаписаны.

Локальный браузерный блокер: `/usr/bin/chromium` ссылается на отсутствующий `/usr/lib/chromium/chromium` и завершается с кодом 127. Попытка установки браузера Playwright получила HTTP 403. Это отдельное ограничение локальной среды, не та же причина, что в историческом GitHub job. DOM-stub или isolate не использовались как замена actual browser.

## Что остаётся открытым

| Область | Текущая граница | Следующее проверяемое условие |
|---|---|---|
| 44 selector controls | 0 owner accepted. 42 source-path matches + 1 transformation candidate; это не 43 принятых selector. В реестре остаются discovery gap и 3 task permission-gap controls. | Для каждого selector первого slice: разрешённый query, tenant/recipient scope, value/label, empty/denied/revoked поведение. Не заменять отсутствующий discovery вводом произвольного UUID. |
| Effective permissions / lifecycle | 45 и 135 записей — пересекающиеся статические реестры. Synthetic grant не заменяет текущую серверную авторизацию. | Позитивный и negative/no-effect HTTP путь с реальным owner service; актуальное состояние после отзыва доступа и конфликта. |
| 59 mandatory BSR | Авторский обзор завершён; независимая приёмка остаётся открытой. | Применимые семантические сценарии с фактическими evidence. Для CRM–Tasks существующий candidate выделяет 8 BSR; admission определяется действующим per-slice gate. |
| PostgreSQL races | В этом ревью не исполнялись. Последовательные перестановки JS не доказывают concurrency. | Реальные сессии, оба порядка commit, независимый SQL oracle и evidence по целевому SHA. Не переносить предыдущие результаты автоматически. |
| UI / accessibility | 223 проектных представления не равны 223 принятым страницам. Проверка ширины не доказывает keyboard/focus/contrast. | Actual desktop/mobile browser, клавиатура и focus для выбранного slice; затем live HTTP recovery. |
| React | HOLD по существующему readiness gate. | Сначала applicable runtime/selector/owner/BSR evidence; отдельный approved implementation scope. Реализовывать завершённый CRM → Tasks slice, затем использовать его как эталон. |

Последовательность доработок: принять восстановленный браузерный CI → закрыть применимые PostgreSQL/runtime evidence → завершить selector/permission/BSR условия CRM–Tasks → перейти к разрешённому React slice. Глобальный объём 223 досье повторно не расширять ради счётчика.

## Security, URL и FAS impact

HTTP controllers, method/path, DTO, Spring Security, frozen Native route inventory и OpenAPI не изменены: повторная конфигурация API admission N/A для этого offline-пакета. Новых public URL producers нет; URL в harness — loopback test fixtures. Production resolvers, cookies, CSRF и серверный RBAC не меняются. Существующие 30 REVIEW в Java URL scanner не закрываются этим frontend-ревью; изменённых Java producers нет.

Canonical FAS и его исторический baseline 106 сохранены без новых AUDITED строк. Исправления offline engine не переоткрывают непричастные backend операции. Feature Freeze, live actions, React admission и Production остаются HOLD. Workflow inventory сохраняет ADVISORY_ONLY, UNCHANGED, FORBIDDEN, UNQUALIFIED и EXECUTE_REQUIRED; состав 12 release gates не расширен и не сокращён.

## Воспроизведение

Из корня репозитория:

```bash
node docs/frontend/r4-design/ux/workflow-simulator/engine.test.cjs
node docs/frontend/r4-design/ux/workflow-simulator/multi-warehouse.test.cjs
node docs/frontend/r4-design/ux/workflow-simulator/multi-item-order.test.cjs
node docs/frontend/r4-design/ux/workflow-simulator/physical-multi-item.test.cjs
node --test --test-reporter=tap docs/frontend/r4-design/ux/workflow-simulator/command-boundary.test.cjs
python3 .github/scripts/verify_rm_ci_workflow_inventory.py
python3 -m unittest discover -s .github/scripts -p 'test_verify_rm_ci_workflow_inventory.py' -v
```

Для браузера нужен работоспособный Chromium. CI устанавливает Playwright 1.51.0 и Chromium на Ubuntu 24.04. При локальном запуске сначала запустить repository-root HTTP server на 127.0.0.1:8090, затем оба harness:

```bash
python3 docs/frontend/r4-design/ux/browser_qualification.py
python3 docs/frontend/r4-design/ux/workflow-simulator/physical-browser-test.py
```

Оба поддерживают `RM_CHROMIUM_EXECUTABLE` для совместимого установленного Chromium. Факт наличия команды или сохранённого harness не означает успешного выполнения.
