# RM-FAS-RISK-R03-A/B — Buyer checkout and Order QR

Issue #20; source review pinned to d8f2528ea7dd8401a36c8e659b15575f388c8c84. Approved MVP only; production HOLD.

## Scope and finding

BuyerCheckoutController (6 mappings), BuyerOrderQrController (3), SellerOrderQrController (2): 0/11 accepted. Source review of checkout adapter, relevant owner transaction and QR reference service confirms buyer admission, fingerprint, locked active offer and price checks, and QR reference/version fencing. Full route and contract reconciliation pending. FE-QR-001: stale rotation was an expected IllegalStateException mapped to 500 by RmHttpErrorHandler. Candidate uses existing CommercialConflictException to return stable 409 ORDER_QR_VERSION_CONFLICT; generic invariant failures retain 500. No routes, schema, permissions or gates changed.

Test source: PublishedQrCheckoutQualificationTest.qr03bRotationInvalidatesOldRefButDoesNotTouchOrderOrStock now requires typed conflict; existing IamNativeHttpQualificationTest readyPickerOffboardingAndRehireUseNativeHttp and reversePickerOffboardingAndRehireUseNativeHttp exercise stale-version HTTP conflict, no-store and independent persisted invariant check. Existing generic handler enum coverage applies. Candidate tests NOT RUN by author.

## Historical evidence (not candidate admission)

At source SHA above, W2-W5 strict PG run 47291987974 job 144902338737 succeeded, including exact SHA and no skipped cases gate. Artifact 15820640558 digest sha256:cc952478b4dcd96a1effffe84f08822df0bdaea5698bc1d4fa6e527a5e9d6df2. Workflow requires qrMvpJ1VerifiedListPriceToHandoverAndRestockPg, qrMvpJ1NegotiatedPriceToHandoverAndQuarantinePg and r1bcFxRepriceQrCheckoutHandoverReturnAndCrmHistoryPg. Archive content not independently inspected; run attempt not verified. This is service evidence only, not HTTP admission. At inspection QR07 run 47291988121 and exact-SHA admission 47291988102 were in progress.

## Remaining

Verify candidate exact-SHA test execution and artifacts, complete real MVC/OpenAPI and independent SQL reconciliation for all 11 operations, proof issuance/replay (including return proof), picking/handover/returns and applicable concurrency/crash evidence. No AUDITED promotion. Buyer QUALIFICATION_PENDING, QR NEEDS_REWORK pending proof. Issue remains open. No new MVP functionality.
