#!/usr/bin/env bash
# Raw report postchecks on the independently merged shard XML.
set -euo pipefail
# Existing Domain consumers, unchanged.
test "$(git rev-parse HEAD)" = "$GITHUB_SHA"
python3 -m unittest discover -s .github/scripts -p 'test_rm_seller_edit_evidence.py'
python3 .github/scripts/rm_seller_edit_evidence.py --reports target/surefire-reports
python3 - <<'PY'
from pathlib import Path
import xml.etree.ElementTree as ET
required = {
    'InventorySignalEvaluatorTest': {
        'exactIntervalsAndInitialObservation', 'exhaustiveTenthsAcrossAllPriorStates',
        'absentStaleAndUnconfiguredDoNotRecover', 'missingOrDifferentBasisIsUnknown',
        'foreignScopeRejected', 'invalidQuantityOrVersionCannotProduceTransition',
        'thresholdPrecisionAndOrderValidated', 'reservationOnlyChangesAndHysteresis',
    },
    'InventorySignalStateQualificationTest': {
        'ownerBasisPolicyAndRealMovementsPg', 'existingQuantityAndForeignWarehouseDeniedPg',
        'concurrentEvaluationRollbackAndDisablePg', 'reservationWithoutMovementTriggersAndRecoversPg',
        'directSqlCannotForgeTransitionOrBindPopulatedSkuPg',
    },
}
for name, methods in required.items():
    root = ET.parse(Path('target/surefire-reports') / ('TEST-kz.rm.inventory.' + name + '.xml')).getroot()
    cases = root.findall('testcase')
    assert methods <= {case.attrib['name'] for case in cases}, 'Missing mandatory I01 test: ' + name
    assert all(case.find(tag) is None for case in cases for tag in ('skipped', 'error', 'failure'))
    assert all(int(root.attrib.get(tag, '0')) == 0 for tag in ('skipped', 'errors', 'failures'))
    print(name, 'qualified methods:', len(cases))
PY
python3 - <<'PY'
from pathlib import Path
import xml.etree.ElementTree as ET
required = {
    'kz.rm.evt.AuthorizedPlacedPreviewQualificationTest': {
        'simulationOffboardingBeforeClaimAndCompletionPg',
        'simulationRecipientGrantRevocationBeforeCompletionPg',
        'simulationOffboardHoldsFenceBeforeClaimPg',
        'simulationOffboardHoldsFenceBeforeCompletePg',
        'simulationCompletionCommittedBeforeOffboardPg',
        'simulationRealRehireDoesNotRevivePendingOrLeasedIntentPg',
        'simulationClaimOwnsFenceBeforeConcurrentOffboardPg',
        'simulationCompleteOwnsFenceBeforeConcurrentOffboardPg',
    },
    'kz.rm.iam.VirtualEnterpriseWorkforceSimulationTest': {
        'enterpriseContinuesThroughHiringSuspensionHandoffAndOwnerTransfer',
    },
    'kz.rm.autoorder.PublishedQrCheckoutQualificationTest': {
        'xdPublishedQrPriceVsCheckoutBothCommitOrdersPg',
        'xdPublishedQrHideVsCheckoutBothCommitOrdersPg',
        'xdPublishedQrRevokeVsCheckoutBothCommitOrdersPg',
    },
    'kz.rm.iam.IamNativeHttpQualificationTest': {
        'suspendedEmployeeTaskRecoveryRequiresDomainGrantsAndFreshVersions',
        'readyPickerOffboardingAndRehireUseNativeHttp',
        'reversePickerOffboardingAndRehireUseNativeHttp',
        'xdTaskOffboardIndependentCommitOrdersPg',
        'xdCrmOffboardIndependentCommitOrdersAndKmsContinuityPg',
        'xdCommittedPickingDriftBlocksActivationPg',
        'reportDispatchRecoveryAndNativeBinaryPg',
    },
}
for suite, names in required.items():
    root = ET.parse(Path('target/surefire-reports') / ('TEST-' + suite + '.xml')).getroot()
    for name in names:
        cases = [c for c in root.findall('testcase') if c.get('name') == name and c.get('classname') == suite]
        assert len(cases) == 1, 'Missing or duplicate lifecycle case: ' + suite + '#' + name
        assert not any(cases[0].find(tag) is not None for tag in ('skipped', 'error', 'failure')), 'Lifecycle case not passed: ' + name
print('Integrated employee lifecycle mandatory cases:', sum(map(len, required.values())))
PY
# Existing QR Returns native consumer; exported contract is produced by the same test run.
python3 .github/scripts/verify_returns_r19.py --scope native --reports target/surefire-reports --openapi target/qr07-full-pg/native-openapi/rm-native-v1.openapi.json | tee target/qr07-full-pg/returns-r19-native.json
