# 59 mandatory BSR — author design review
Baseline f963386b844001debaf8d124b52090601e524c24. {"selectorTotal":44,"sourcePathMatches":42,"discoveryGaps":2,"ownerAccepted":0,"bsrReviewed":59,"bsrAccepted":0,"technicalOnly":1,"uiActionsAccepted":0}.

## CORE-IAM-01
Создать предприятие один раз и увидеть его после повторного входа.

Views: IAM-P01 → IAM-P06 → IAM-P05.

Gap: Не считать tenant созданным по одному ответу; повторное чтение; signed resolver/restart не UI proof.

Canonical source open requirement: Signed access token → resolver → onboarding; restart/replay и независимый подсчёт org/member/orphan.

Candidate operations outside proposed view set: rmRequestRegistration, rmVerifyRegistration.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-IAM-02
Отклонить невалидное создание без появления предприятия.

Views: IAM-P01 → IAM-P06 → IAM-P05.

Gap: Сохранить безопасный ввод, не раскрывать чужой tenant; независимые owner-дельты.

Canonical source open requirement: Отказы onboarding и JWT пока в разных тестах; проверить все owner-дельты.

Candidate operations outside proposed view set: none.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-IAM-03
Владелец приглашает, сотрудник принимает, затем получает разрешенную команду.

Views: ORG-P08 → IAM-P11 → ORG-P11 → ORG-P12.

Gap: Два actor, новая сессия/гранты; бизнес-действие после acceptance отдельно.

Canonical source open requirement: Связать invite/accept/grants и бизнес-команду с signed identity и AB-grants в одном варианте.

Candidate operations outside proposed view set: none.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-IAM-04
Отозванное право не позволяет подтвердить заказ.

Views: ORG-P11 → ORG-P16 → SAL-P04 → SAL-P02.

Gap: Оба порядка revoke/confirm; не optimistic revoke и не повтор команды.

Canonical source open requirement: Текущая привязка проверяет STOREFRONT после SQL suspension, а не оба порядка revoke × confirm; дополнить verified SALES маршрут.

Candidate operations outside proposed view set: rmIamMemberDetail.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-IAM-05
Заблокированный покупатель не продолжает checkout или доступ через связь.

Views: BUY-P03 → BUY-P07 → CRM-P14.

Gap: Buyer actor не seller; retention отдельно; не infer по email.

Canonical source open requirement: Старая привязка к складу не относится к блокировке покупателя; раздельно checkout/link/read и retention.

Candidate operations outside proposed view set: crmBuyerOrders, crmrevokeLink.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-IAM-06
Складское назначение ограничивает picking/выдачу.

Views: ORG-P14 → PCK-P04 → HND-P03.

Gap: Два порядка revoke/pick, скрытие stale data и fresh owner check.

Canonical source open requirement: Старая привязка к общим grants не доказывает warehouse scope; отдельно оба порядка pick × revoke.

Candidate operations outside proposed view set: pickingQueue.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-ORG-01
Различить деактивацию склада и закрытие.

Views: ORG-P05 → INV-P01 → INV-P16.

Gap: INACTIVE с остатком не CLOSED; отказ без stock effect.

Canonical source open requirement: Разделить INACTIVE с остатком и CLOSED без остатка; нормативное расхождение §12.3.

Candidate operations outside proposed view set: none.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-ORG-02
Складские операции конкурируют с закрытием.

Views: ORG-P05 → INV-P07 → SAL-P04.

Gap: Проверить обе очередности и сохранность остатков.

Canonical source open requirement: Дополнить остальные пары transfer/confirm/close из того же класса; сохранить остаток при законной деактивации.

Candidate operations outside proposed view set: receiveInventoryStock.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-CRM-01
Создать PERSON/COMPANY, контакт и договор без слияния по имени.

Views: CRM-P02 → CRM-P03 → CRM-P04 → CRM-P05 → CRM-P07.

Gap: Скрыть PII вне scope; независимые ID и encrypted row oracle.

Canonical source open requirement: Нужны PERSON и COMPANY, same-name без merge, независимые encrypted/foreign-row oracles.

Candidate operations outside proposed view set: crmCustomerList, crmInteractionCreate.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-CRM-02
Редактировать карточку и контакт с актуальной версией.

Views: CRM-P04 → CRM-P05 → CRM-P01.

Gap: CAS конфликт → перечитать; distinct actor race.

Canonical source open requirement: Customer PERSON/COMPANY CAS, contact CAS and bounded/filtered tenant search now have reviewed required proofs; independent customer/contact ID and count oracle added. Strict signed actor variant, deterministic distinct-actor contact race and persisted per-variant evidence/independent review remain open.

Candidate operations outside proposed view set: none.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-CRM-03
Архивировать клиента без изменения истории заказа.

Views: CRM-P04 → CRM-P08 → SAL-P02 → SAL-P07.

Gap: Снимок заказа immutable; не обещать связь по одному email.

Canonical source open requirement: Старая привязка к consent ошибочна; заказ связан с IAM buyer, не прямо с CRM customer/contract; нужен контракт архивации и hash заказа.

Candidate operations outside proposed view set: createSellerManualOrder.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-CRM-04
Создать и завершить взаимодействие, изменить ответственного.

Views: CRM-P09 → CRM-P10.

Gap: Replay и terminal race, ordered event/actor evidence.

Canonical source open requirement: Lifecycle, request replay/conflict, inactive/foreign assignee and terminal races bound. Added independent persisted row and ordered event version/actor oracle. Strict signed actor variant, observed PostgreSQL lock edge and durable per-variant evidence/independent review remain open.

Candidate operations outside proposed view set: none.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-CAT-01
Создать товар, цену, перевод и публикацию.

Views: CAT-P03 → CAT-P06 → CAT-P07 → CAT-P10.

Gap: Границы цены/количества, валюта, нулевой эффект отказа.

Canonical source open requirement: Дополнить точные price/quantity bounds, invalid currency и negative zero-effect oracles.

Candidate operations outside proposed view set: getCatalogItem, searchCatalogItems.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-CAT-02
Изменить цену без переписывания ранее оформленного заказа.

Views: CAT-P07 → STO-P07 → STO-P08 → SAL-P02.

Gap: Две истории цен, immutable booked snapshot.

Canonical source open requirement: Catalog CAS сам по себе не доказывает коммерческую цену; проверить обе истории и old-order hash при drift.

Candidate operations outside proposed view set: checkoutQr, getCatalogHistory, updateCatalogModel.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-CAT-03
Архивирование не разрушает складскую операцию.

Views: CAT-P10 → INV-P04 → INV-P13 → STO-P10.

Gap: Оба порядка конфликтов; не auto-close related objects.

Canonical source open requirement: В том же классе есть receipt-first; stocktake race и обе стороны всех конфликтов требуют отдельной привязки.

Candidate operations outside proposed view set: none.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-STO-01
Создать, опубликовать и приостановить витрину.

Views: STO-P02 → STO-P03 → STO-P01.

Gap: Resume через publish и fresh version; tenant/role checks.

Canonical source open requirement: Resume выполняется publish с актуальной версией; отдельно revoked role, inactive workspace и tenant.

Candidate operations outside proposed view set: none.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-STO-02
Управлять предложением и его ценой.

Views: STO-P05 → STO-P06 → STO-P07 → STO-P10.

Gap: CAS/no-op, не универсальная идемпотентность requestKey.

Canonical source open requirement: У price update CAS/no-op, а не универсальный request-key receipt; привязать hide и invalid product.

Candidate operations outside proposed view set: readTenantStorefrontPriceHistory, searchTenantStorefrontOffers.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-STO-03
Пауза витрины и checkout не обходят visibility.

Views: STO-P03 → BUY-P01 → BUY-P03.

Gap: Два порядка pause/checkout и revoke.

Canonical source open requirement: Оба теста кандидаты; доказать именно publication и оба управляемых порядка pause × checkout.

Candidate operations outside proposed view set: publishTenantStorefrontOffer, rmIamRevokePermission.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-SAL-01
Оформить покупку и восстановить заказ после неизвестного ответа.

Views: BUY-P03 → BUY-P07 → SAL-P01 → SAL-P02.

Gap: Ключ конфликта, lost response/restart; не новый заказ.

Canonical source open requirement: Сквозной happy path из старой карты не доказывает конфликт ключа; отдельно lost response и process restart.

Candidate operations outside proposed view set: readBuyerOrderByQr.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-SAL-02
Отклонить покупку по устаревшей цене.

Views: BUY-P03 → STO-P07 → STO-P03.

Gap: Показать актуальную цену только после чтения; повторное согласие.

Canonical source open requirement: Старая привязка к duplicate checkout не покрывает stale price/pause; отдельно verified QR и обычный route.

Candidate operations outside proposed view set: getSellerOrder.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-SAL-03
Подтвердить многопозиционный заказ на одном складе.

Views: SAL-P02 → SAL-P04 → INV-P16.

Gap: Атомарный резерв, strict verified facade.

Canonical source open requirement: Кандидаты вызывают внутренние методы; нужен verified facade, multi-line snapshot и один склад в strict mode.

Candidate operations outside proposed view set: none.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-SAL-04
Отказ при недостатке последней позиции.

Views: SAL-P04 → INV-P01 → INV-P16.

Gap: Нет частичного резерва; crash отдельный proof.

Canonical source open requirement: Shortage/outer rollback не равны hard crash; подтвердить last-line failure и отсутствие всех success-эффектов.

Candidate operations outside proposed view set: getSellerOrder.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-SAL-05
Два заказа конкурируют за один SKU.

Views: SAL-P04 → INV-P01 → INV-P03.

Gap: Не вычислять доступность локально; оба schedules.

Canonical source open requirement: Старая проверка fulfillment не является hot-SKU race; нужны управляемые schedules и отрицательные ledger oracles.

Candidate operations outside proposed view set: getSellerOrder.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-SAL-06
Отмена конкурирует с подтверждением и исполнением.

Views: SAL-P04 → SAL-P05 → SAL-P06 → SAL-P07.

Gap: Один допустимый outcome, события и ledger.

Canonical source open requirement: Старая привязка к permission deny ошибочна; random race не заменяет оба заданных порядка cancel × confirm/fulfill.

Candidate operations outside proposed view set: getInventoryReservationEvents.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-SAL-07
Комплектация конкурирует с отменой.

Views: PCK-P04 → SAL-P05 → PCK-P06 → HND-P06.

Gap: Оба порядка pick/cancel; физический recovery, не blind cancel.

Canonical source open requirement: Есть последовательный picked-deny; не найден самостоятельный детерминированный pick × cancel в обоих порядках.

Candidate operations outside proposed view set: getSellerOrder.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-SAL-08
Выдача защищена proof mode.

Views: HND-P02 → HND-P03 → SAL-P06.

Gap: Generic fulfill не обход secure pickup; verified QR mode.

Canonical source open requirement: SQL fixture proof-mode допустим для локального fence; полный путь должен создавать mode через verified QR checkout.

Candidate operations outside proposed view set: getSellerOrder.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-SAL-09
Generic fulfill и secure pickup на одном заказе.

Views: SAL-P06 → HND-P03 → INV-P03.

Gap: Ровно одно списание; независимый ledger.

Canonical source open requirement: Старая привязка к BUS happy path неверна; double-scan не заменяет generic fulfill × secure pickup на одном заказе.

Candidate operations outside proposed view set: getSellerOrderEvents.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-SAL-10
Отзыв складского доступа блокирует все критические команды.

Views: ORG-P14 → SAL-P04 → PCK-P04 → HND-P03.

Gap: Strict mode, оба порядка для каждой операции.

Canonical source open requirement: Старая привязка к picked cancel неверна; квалифицировать strict flag и оба revoke orders для каждой операции.

Candidate operations outside proposed view set: fulfillSellerOrder.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-INV-01
Приход, перемещение, корректировка и инвентаризация отражаются один раз.

Views: INV-P04 → INV-P07 → INV-P10 → INV-P15 → INV-P03.

Gap: Отдельные документы и ledger; replay по каждому owner.

Canonical source open requirement: Один same-key movement не покрывает transfer/stocktake; расширить реальные команды и ledger baseline.

Candidate operations outside proposed view set: getInventoryReceipt, getInventoryTransfer, listInventoryReceipts, listInventoryTransfers, startInventoryStocktake.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-INV-02
Сверка показывает расхождения без изменения stock.

Views: INV-P17 → INV-P18 → INV-P01.

Gap: Cursor/end/foreign; не обещать общий immutable snapshot.

Canonical source open requirement: Отличать per-page REPEATABLE_READ и durable cursor от tenant-wide immutable snapshot; foreign/empty/end cases.

Candidate operations outside proposed view set: listInventoryReservations.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-QR-01
QR выпускается и перевыпускается без обхода revoke.

Views: STO-P11 → BUY-P01 → BUY-P03.

Gap: Старый QR и committed replay, два schedules.

Canonical source open requirement: Стабильный reprint недостаточен; два revoke × checkout schedules и exact committed replay.

Candidate operations outside proposed view set: none.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-QR-02
Публичное изображение отделено от private original.

Views: CAT-P09 → STO-P12 → BUY-P01.

Gap: Denied storage invocation и bytes proof.

Canonical source open requirement: Старая привязка проверяет visibility без bytes; negative storage invocation и public derivative отделить от original.

Candidate operations outside proposed view set: hideTenantStorefrontOffer, revokeStorefrontQr.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-QR-03
Публичная карточка показывает только advisory availability.

Views: BUY-P01.

Gap: Без reservation/warehouse leakage.

Canonical source open requirement: Старая привязка к private order read не относится к regional advisory; проверить zero reservation и отсутствие warehouse leakage.

Candidate operations outside proposed view set: none.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-QR-04
Verified покупатель оформляет QR-заказ.

Views: BUY-P02 → BUY-P03 → BUY-P07.

Gap: Email-first закрыт по умолчанию; stale price отдельно.

Canonical source open requirement: Основной entrypoint checkoutVerified; email-first checkout по умолчанию закрыт; price race отдельно.

Candidate operations outside proposed view set: readBuyerOrderByQr, readPublicOffer.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-QR-05
Переговоры между покупателем и продавцом.

Views: BUY-P04 → BUY-P05 → SAL-P10 → SAL-P11.

Gap: Reject, self-accept, request conflict и revision CAS.

Canonical source open requirement: Добавить точную привязку reject, self-accept, request conflict и конкурентный revision CAS.

Candidate operations outside proposed view set: listBuyerPriceProposals, listSellerPriceProposals.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-QR-06
Accepted quote потребляется один раз.

Views: BUY-P05 → BUY-P03 → BUY-P07.

Gap: Checkout accepted quote нужен отдельно; namespace и uniqueness.

Canonical source open requirement: Accepted happy path не доказывает разные ключи/namespace/restart; scope receipt tenant+key, quote uniqueness отдельно.

Candidate operations outside proposed view set: getSellerOrder.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-QR-07
Истечение/отзыв предложения блокирует checkout.

Views: BUY-P05 → SAL-P11 → STO-P11 → BUY-P03.

Gap: Разные причины, оба порядка; no optimistic accept.

Canonical source open requirement: Старая привязка к double consumption ошибочна; для expire/withdraw/QR revoke/suspend нужны свои состояния и оба порядка.

Candidate operations outside proposed view set: none.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-PICK-01
Комплектовщик назначен, собирает, завершает готовность.

Views: PCK-P01 → PCK-P02 → PCK-P03 → PCK-P04.

Gap: До выдачи нет списания; incomplete deny.

Canonical source open requirement: Полный pick/ready/no early debit есть как кандидат; сохранить отдельный incomplete-pick отрицательный oracle.

Candidate operations outside proposed view set: searchInventoryStockPositions.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-PICK-02
Покупатель выпускает proof, выдача проверяет его.

Views: BUY-P10 → HND-P02.

Gap: Чужой склад/tenant, expiry, strict evidence.

Canonical source open requirement: Existing credential lifecycle cases plus new signed verified checkout, preview, tenant/warehouse/permission/expiry denials and REPEATABLE READ full-row zero-effect oracle. New exact-SHA execution, strict configuration and persisted per-variant evidence/independent review remain pending.

Candidate operations outside proposed view set: readBuyerOrderQr.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-PICK-03
Новый proof инвалидирует старый, выдача однократна.

Views: BUY-P10 → HND-P02 → HND-P03.

Gap: Повтор/старый proof; unique receipt.

Canonical source open requirement: Issue-only не доказывает debit; reissue через issue с новым ключом; старый proof, replay и unique receipt.

Candidate operations outside proposed view set: none.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-PICK-04
Одновременная выдача и отзыв прав.

Views: ORG-P14 → HND-P03 → SAL-P07.

Gap: Two-JVM и два порядка revoke/handover.

Canonical source open requirement: Двухпоточный scan не равен two-JVM; добавить revoke-first и handover-first, account и permission variants.

Candidate operations outside proposed view set: searchInventoryStockMovements.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-PICK-05
Потеря процесса при выдаче не приводит к повторному списанию.

Views: HND-P03 → HND-P04 → SAL-P02.

Gap: Crash/SQL fault, durable receipt and logs.

Canonical source open requirement: Реальные Runtime.halt workers существуют; отдельно SQL fault при receipt/credential и run logs с кодами выхода.

Candidate operations outside proposed view set: readBuyerOrderByQr, searchInventoryStockMovements.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-RET-01
Покупатель выбирает строку и допустимое количество.

Views: BUY-P08 → BUY-P12 → BUY-P13.

Gap: Capacity по всем claims, не только текущему возврату.

Canonical source open requirement: Capacity учитывает все незакрытые claims кроме REJECTED/CANCELLED_BY_BUYER; проверить состояния и independent sum.

Candidate operations outside proposed view set: readBuyerReturn.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-RET-02
Продавец рассматривает, склад физически принимает.

Views: RET-P03 → RET-P04 → BUY-P15 → RET-P06.

Gap: Review не прием; proof и wrong warehouse deny.

Canonical source open requirement: Review не равен physical reception; proof issue/consume, wrong warehouse, replay и no early stock.

Candidate operations outside proposed view set: listSellerReturns, readSellerReturn.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-RET-03
Инспекция и posting по выбранной классификации.

Views: RET-P07 → RET-P08 → INV-P03.

Gap: RESTOCK movement, separate quarantine, WRITE_OFF no credit.

Canonical source open requirement: Связать RESTOCK movement по posting.movement_id; QUARANTINE отдельный ledger, WRITE_OFF без sellable credit.

Candidate operations outside proposed view set: listWarehouseReturns, readWarehouseReturn, receiveReturn.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-RET-04
Карантин разрешается ровно один раз.

Views: RET-P09 → RET-P10.

Gap: RESTOCK/DISPOSE race, immutable original.

Canonical source open requirement: Старая проверка disposition не доказывает resolution race; проверить два заданных порядка RESTOCK/DISPOSE и immutable original.

Candidate operations outside proposed view set: listWarehouseReturns, readWarehouseReturn, searchInventoryStockMovements.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-RET-05
Восстановление после сбоя reception/post.

Views: RET-P06 → RET-P08 → RET-P11 → SAL-P02.

Gap: Duplicate vs crash, immutable COMPLETED hash.

Canonical source open requirement: Two-JVM duplicate не заменяет crash; добавить reception duplicate и исходный COMPLETED hash.

Candidate operations outside proposed view set: searchInventoryStockMovements.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-CRM-05
Связать buyer и CRM с согласия сторон.

Views: CRM-P14 → BUY-P16 → CRM-P12.

Gap: CRM_READ и SALES_ORDER_READ независимо; no infer email.

Canonical source open requirement: Проверить оба независимых CRM_READ/SALES_ORDER_READ и отсутствие infer-by-email; source test body не заменяет run.

Candidate operations outside proposed view set: none.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-CRM-06
Спор/отзыв связи прекращает доступ к истории.

Views: CRM-P15 → CRM-P12 → BUY-P16.

Gap: Read linearization vs revoke, no leaked cached data.

Canonical source open requirement: Последовательный dispute supporting; confirm × revoke не равен orderHistory × revoke; read linearization отдельно.

Candidate operations outside proposed view set: crmLinkHistory.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## BSR-TASK-01
Создать followup и выполнить задачу.

Views: CRM-P09 → TSK-P11 → TSK-P04 → TSK-P05 → TSK-P09.

Gap: История и связь, BUS-J1 signed actor proof.

Canonical source open requirement: BUS-TASK-01 сохраняется как alias-support, не новый CORE; связать followup и весь lifecycle в BUS-J1.

Candidate operations outside proposed view set: radarTaskDueAt, taskNativeAssign, taskNativeCreate.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## BSR-TASK-02
Отмена взаимодействия и завершение задачи конкурируют.

Views: CRM-P09 → TSK-P05 → TSK-P12.

Gap: T00 snapshot, явный reconcile, no auto-cancel.

Canonical source open requirement: BUS-TASK-02 про revoked execute не эквивалентен CRM cancellation × TASK complete; T00 snapshot и явный reconcile без auto-cancel.

Candidate operations outside proposed view set: taskNativeAssign.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## BSR-FILES-01
Загрузить и опубликовать фото, private attachment отдельно.

Views: FIL-P03 → CAT-P09 → BUY-P01 → CRM-P13.

Gap: Scan и public derivative; storage/bytes and grants.

Canonical source open requirement: REQUIRED_IF_EXPOSED разрешён как REQUIRED_FOR_MVP для public photos; private CRM attachments — regression в имеющемся scope.

Candidate operations outside proposed view set: getStagedFile, rmBinaryDownloadAttachment.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## BSR-FX-01
Утвердить цену в KZT до публичной покупки.

Views: FX-P01 → FX-P02 → STO-P07 → BUY-P03.

Gap: Service mode, currency preflight; media visibility.

Canonical source open requirement: G1 профиль обязан включать service-mode и currency admission; populated preflight, public media-before-currency deny.

Candidate operations outside proposed view set: getSellerOrder, readPublicOffer.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## BSR-FIN-01
Выдача и возврат не создают неподтвержденные финансовые записи.

Views: HND-P03 → RET-P08 → SAL-P02.

Gap: Negative finance oracle backend only.

Canonical source open requirement: crm.fin_invoice уже есть, но negative finance oracle в handover/return ещё надо привязать; packaging test только supporting.

Candidate operations outside proposed view set: fulfillSellerOrder, readSellerReturn.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-XD-01
Сквозное рабочее место: организация, CRM, задача, товар, заказ и выдача.

Views: IAM-P06 → ORG-P08 → CRM-P02 → TSK-P11 → CAT-P03 → STO-P05 → SAL-P03 → SAL-P04 → PCK-P04 → HND-P03.

Gap: Signed multi-actor chain and durable owner effects; all intermediate gates.

Canonical source open requirement: BUS использует new VerifiedActor, обычную TASK и email-first checkout; CRM buyer link, cancellation и signed chain не доказаны одним journey.

Candidate operations outside proposed view set: acceptVersioned, crmBuyerOrders, crmInteractionCreate, publishTenantStorefrontOffer, receiveInventoryStock.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-XD-02
QR и accepted quote до возврата.

Views: BUY-P01 → BUY-P03 → BUY-P05 → PCK-P04 → HND-P03 → BUY-P12 → RET-P06 → RET-P07 → RET-P08.

Gap: Два маршрута и WRITE_OFF; actual setup, no stub.

Canonical source open requirement: Два маршрута существуют, decoder stub; tenant/email/warehouse setup через SQL/repos; нет WRITE_OFF полного J1.

Candidate operations outside proposed view set: confirmSellerOrder, issuePickupProof, submitProposal.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-XD-03
Изоляция A/B/AB по всем владельцам данных.

Views: CRM-P04 → INV-P02 → SAL-P02 → BUY-P08 → CRM-P13 → STO-P06.

Gap: Read/list/count/history/bytes separately; cache purge.

Canonical source open requirement: Старая привязка к negotiated happy path неверна; собрать A/B/AB по всем owner reads/list/count/history/bytes.

Candidate operations outside proposed view set: readPublicImage.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-XD-04
Обновление и restore сохраняют исторические записи.

Views: SAL-P07 → INV-P06 → INV-P09 → CRM-P17.

Gap: UI reopen supporting only; upgrade/restore hashes in CI.

Canonical source open requirement: Старая привязка к oversell не относится к upgrade; использовать populated workflows, baseline schema/fixtures, restore и hash исторических rows.

Candidate operations outside proposed view set: getSellerOrder, searchInventoryStockMovements.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.

## CORE-XD-05
Канонический admission через workflow/verifier/artifacts.

Views: technical admission only.

Gap: Technical gate, no UI or artificial endpoint.

Canonical source open requirement: Старая привязка к seller suspend × checkout неверна; gate является workflow+verifier+artifact set, не одним JUnit методом.

Candidate operations outside proposed view set: none.

Status: AUTHOR REVIEW DRAFT / HOLD. No semantic or runtime acceptance.
