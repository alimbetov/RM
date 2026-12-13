"""Negative/positive self-tests for RM-QA-01B (no external services)."""
import io
import hashlib
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest import mock
import zipfile
import xml.etree.ElementTree as ET

import verify_rm_qa_01b as gate
from rm_mvp_service_evidence import SOURCE as MVP_SOURCE, MAPPING as MVP_MAPPING


class QualificationEvidenceVerifierTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        directory = self.root / "src/main/resources/db/changelog"
        directory.mkdir(parents=True)
        (directory / "db.changelog-master.sql").write_text("-- baseline\n")
        self.manifest_path = self.root / "manifest.json"
        # W6 assessor must see the real canonical registry in its isolated
        # synthetic workspace. Otherwise the verifier self-test fails due to
        # absent fixture files, not due to missing release evidence.
        project_root = Path(__file__).resolve().parents[2]
        for source in (MVP_SOURCE, MVP_MAPPING):
            target = self.root / source
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes((project_root / source).read_bytes())
        # Synthetic fixture: fill generic W6 gaps for execution tests, but
        # preserve the mandatory RET04-D partial-verdict guard. A fully
        # qualified W6 outcome is exercised only at the assessor boundary in
        # the positive composition test; never promote the checked-in registry.
        self.real_mvp_mapping = (self.root / MVP_MAPPING).read_bytes()
        mvp_mapping = json.loads(self.real_mvp_mapping)
        for item in (*mvp_mapping["scenarios"], *mvp_mapping["taskAddendum"]):
            if item["id"] == "CORE-RET-04":
                continue
            item["mappingVerdict"] = "EXACT"
            if not item["requiredProofs"]:
                item["requiredProofs"] = [{
                    "suite": "SyntheticW6QualificationTest",
                    "test": "synthetic_" + item["id"].replace("-", "_"),
                }]
        (self.root / MVP_MAPPING).write_text(json.dumps(mvp_mapping))
        mvp_required = {
            (p["suite"], p["test"])
            for item in (*mvp_mapping["scenarios"], *mvp_mapping["taskAddendum"])
            for p in item["requiredProofs"]
        }
        for filename in ("RM-B2-1R-POPULATED-SEAL-SEED.sql", "RM-B2-1R-POPULATED-SEAL-SNAPSHOT.sql", "RM-B2-1R-POPULATED-SEAL-VERIFY.sql"):
            source = Path("docs/operations") / filename
            target = self.root / source
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes((project_root / source).read_bytes())
        self.artifact_bytes = {}
        gates = []
        artifact_id = 100
        for workflow, artifacts in gate.REQUIRED.items():
            group = {
                "name": workflow, "sha": "f" * 40,
                "status": "completed", "conclusion": "success", "run_attempt": 1,
                "jobs": [{"name": "required-job", "conclusion": "success"}],
                "artifacts": [],
            }
            for artifact in artifacts:
                artifact_name=artifact.replace("{sha}","f"*40)
                suite_cases = {"SmokeQualificationTest": ["smokePasses"]}
                skipped = set()
                if artifact_name.startswith("rm-task-t00-postgresql-"):
                    suite_cases={"CrmInteractionQualificationTest": [
                        "t00CancellationEventHasCanonicalIdentityAndSingleRevision",
                        "t00OuterTransactionRollbackRemovesCancellationAndSourceEvent",
                        "t00CancellationIntentPortCannotRunOutsideCrmTransaction",
                        "t00PgConcurrentCancellationCreatesExactlyOneCanonicalEvent",
                        "t00PgActorSuspensionCommitsBeforeCancellationDeniesWithoutEvent",
                        "t00PgCancellationCommitsBeforeActorSuspensionPreservesOneEvent",
                        "t00PgCanonicalEventIdentityAndPrecisionAreStoredExactly",
                        "t00PgTransactionPortReceivesPersistedCanonicalEvent",
                        "t00PgPortFailureRollsBackCancellationAndEvent",
                    ]}
                elif artifact_name.startswith("rm-task-"):
                    names = [
                        "t01ManagerCreatesAssignedTaskAndEmployeeCompletesHistory",
                        "t02TenantIsolationAndEmployeeCannotManageOrArchive",
                        "t03StaleVersionAndInvalidTransitionLeaveNoEvent",
                        "t04PostgresqlConcurrentStartAllowsExactlyOneTransition",
                        "t05PostgresqlImmutableTaskHistoryRejectsTampering",
                        "t06ReassignmentHistoryCapturesBothEmployeesAndRevokesOldVisibility",
                        "t07SuspendedAssigneeCannotReceiveNewTaskOrReassignment",
                        "t08PostgresqlSuspensionWaitsUntilAdmittedCreationCommits",
                        "t09LegacyNullAssigneeCanBeAssignedWithoutLosingAudit",
                        "t10TitleVocabularyRejectsSensitiveFreeTextWithoutWrites",
                        "t11LostResponseRetryReturnsSameTaskWithoutDuplicateTransition",
                        "t12EarlierTaskPermissionRevocationDeniesExecutionWithoutWrites",
                        "t13EarlierMembershipRevocationDeniesAssigneeCreation",
                        "t14PostgresqlRoleRevocationWaitsForAdmittedExecutionCommit",
                        "t15PostgresqlMembershipRevocationWaitsForTaskAssignmentCommit",
                        "t16LostResponseAssignmentRetryUsesOneImmutableEvent",
                        "t17ArchiveRetryAndCrossTaskKeyCollisionFailClosed",
                        "t18CrmFollowupCreationRetryAndScopedLinkRead",
                        "t19CrmFollowupRejectsForeignAndClosedInteractionWithNoTasks",
                        "t20CrmFollowupCannotReuseTaskRequestForAnotherInteraction",
                        "t21PostgresqlCrmLinkIsImmutableAndCompositeTenantFkIsEnforced",
                        "t22CrmFollowupRetryAfterSourceClosureReturnsOriginalTask",
                        "t23ManagerReschedulePreservesDueEvidenceAndKeyedReplay",
                        "t24TerminalTaskCannotRescheduleAndReplayedOldDueReceiptIsSuperseded",
                        "t25ClosedCrmSourcePreservesLinkedTaskAndHistoryButRejectsNewLink",
                        "t26RollbackBeforeFollowupCommitAllowsExactRequestRetry",
                        "t27PostgresqlConcurrentRescheduleAndReassignmentHaveSingleWinner",
                        "t28PostgresqlTwoManagersConcurrentReassignmentExactlyOneWins",
                        "t29ManagerCancellationIsIdempotentAndNotArchival",
                        "t30InProgressCancellationForbidsCompletionAndPreservesEvidence",
                        "t31RequeueRemovesAssignmentAndManagerMayClaimForNewStaff",
                        "t32RequeueRequiresStoppedWorkAndCannotBeStartedUnassigned",
                        "t33CancelledCrmInteractionRequiresExplicitScopedReconciliation",
                        "t34ReconciliationAndQueueRollbackLeaveNoPartialEvents",
                        "t35PostgresqlCancelRacesWithEmployeeCompletionExactlyOneWins",
                        "t36PostgresqlRequeueRacesWithReassignmentExactlyOneWins",
                        "t37ReconciliationRejectsUnrelatedSourceAndForeignTenantWithoutTaskMutation",
                        "t38PostgresqlSourceCancellationSerializesAgainstFollowupCreation",
                        "t39ManagerQueuePaginatesAndHidesUnassignedTasksFromEmployee",
                        "t40ManagerQueueCannotExposeAnotherTenantOrUnauthorizedRole",
                        "t41CancelledCrmReconciliationPageAdvancesWithoutRepeatingTasks",
                        "t42PostgresqlQueuePageDoesNotResurrectConcurrentlyClaimedTask",
                        "t43FrozenReconciliationTraversalSurvivesConcurrentTaskCancellation",
                        "t44SnapshotTenantAndActorPrivacyRequestReplayAndInvalidSource",
                        "t45SnapshotRollbackBeforeCommitKeepsNoManifestAndRetryWorks",
                        "t46PostgresqlSnapshotManifestAndEntriesAreImmutable",
                        "t47PostgresqlConcurrentSnapshotSameRequestCommitsSingleSealedManifest",
                        "t48PostgresqlSnapshotOverCapacityRejectsWithoutPartialManifest",
                        "t49CommittedSnapshotReplaysAfterStatusChangeAndLostResponse",
                        "t50SnapshotIntegrityVerifiesPersistedRowsAndDeniesForeignActor",
                        "t51PostgresqlExactlyTenThousandTasksCaptureAndPageWithoutLoss",
                        "t52PostgresqlCrmStatusRaceSerializesWithSnapshotCapture",
                        "t53PostgresqlManagerRevocationRacesWithSnapshotCapture",
                        "xdDisabledEmployeeLosesAccessButManagerCanReviewAndTransferOpenWork",
                        "xdUnavailableRecoveryRejectsActiveAssigneeAndRollsBackAtomically",
                        "xdGlobalSuspensionAllowsRecoveryWithoutChangingMembership",
                        "xdPostgresqlUnavailableRecoverySerializesWithMembershipAndGlobalRestore",
                        "oidcReconciliationAndQueueDoNotExposeOtherManagersTasks",
                        "bsrTask01SignedRealCrmFollowupLifecycleAndDeniedSources",
                        "bsrTask02RealCancellationAndFollowupBothCommitOrdersPg",
                    ]
                    suite_cases={"TaskServiceQualificationTest":names}
                    if artifact_name.startswith("rm-task-h2-"):
                        skipped={("TaskServiceQualificationTest",n) for n in names if n.startswith(("t04","t05","t08","t14","t15","t21","t27","t28","t35","t36","t38","t42","t46","t47","t48","t51","t52","t53","xdPostgresqlUnavailableRecoverySerializesWithMembershipAndGlobalRestore","bsrTask02RealCancellationAndFollowupBothCommitOrdersPg"))}
                if artifact == "kms-postgres-surefire":
                    suite_cases = {
                        "CommercialCoreE2EQualificationTest": [
                            "postgresSec09SuspendCommitsBeforeCheckoutMustFailWithoutOrderEffects",
                            "postgresSec09CheckoutCommitsBeforeSuspendKeepsOneAcceptedSnapshot",
                        ],
                        "AutoOrderR1QualificationTest": ["retryIsIdempotentAndChangesAreRejected"],
                        "InventoryTransferStocktakeQualificationTest": [
                            "postgresInv16ConcurrentAdvanceCannotDoubleCommitCursorOrFindings",
                            "postgresInv16DurableAdvanceAndConcurrentReceivingHaveNoFalseDrift",
                            "durableReconciliationRollbackDoesNotAdvanceCursorOrPersistFindings",
                            "durableReconciliationStreamsEntireLedgerBeyondFiveHundredMovements",
                        ],
                    }
                if artifact == "kms-postgres-surefire":
                    for suite, method in mvp_required:
                        suite_cases.setdefault(suite, [])
                        if method not in suite_cases[suite]:
                            suite_cases[suite].append(method)
                elif artifact != "kms-postgres-surefire":
                    for suite in gate.SUITES.get(workflow, ()):
                        suite_cases.setdefault(suite, ["qualified"])
                for suite in gate.SUITES.get(workflow, ()):
                    suite_cases.setdefault(suite, ["qualified"])
                # Positive fixtures must include every named mandatory case.
                # Negative tests below can deliberately skip one to prove HOLD.
                for required_suite, required_method in gate.REQUIRED_CASES.get(artifact, set()):
                    suite_cases.setdefault(required_suite, [])
                    if required_method not in suite_cases[required_suite]:
                        suite_cases[required_suite].append(required_method)
                # R2C artifacts have distinct strict per-suite contracts.
                # Replace generic smoke fixtures rather than appending suites.
                r2c_counts = {
                    "cur-r2c-policy-pg-": {
                        "FxAutoPolicySchemaPgTest": 8,
                        "FxAutoRollingLimitEvaluatorTest": 8,
                        "FxAutoDryRunTest": 6,
                        "FxAutoOwnerAdmissionQualificationTest": 35,
                        "TenantCurrencyPolicyQualificationTest": 14,
                        "SkuFxSellerApprovalQualificationTest": 35,
                    },
                    "cur-r2c-populated-pg-": {"FxAutoPolicySchemaPgTest": 8},
                    "cur-r2c-revoke-populated-pg-": {"FxAutoOwnerAdmissionQualificationTest": 35},
                    "cur-r2c-anchor-populated-pg-": {
                        "TenantCurrencyPolicyQualificationTest": 14,
                        "SkuFxSellerApprovalQualificationTest": 35,
                    },
                }
                for prefix, expected in r2c_counts.items():
                    if artifact_name.startswith(prefix):
                        suite_cases = {suite: [f"syntheticCase{i}" for i in range(count)]
                                       for suite, count in expected.items()}
                self.artifact_bytes[artifact_id] = self.make_zip(suite_cases, skipped)
                if artifact_name.startswith("rm-intelligence-populated-seal-"):
                    memory = io.BytesIO(self.artifact_bytes[artifact_id])
                    with zipfile.ZipFile(memory, "a") as archive:
                        baseline = self.make_zip({"BusMvpServiceJourneyQualificationTest": ["busMvpJ1OrganizationEmployeeCustomerTaskSkuOrderStockHistoryPg"]})
                        with zipfile.ZipFile(io.BytesIO(baseline)) as old:
                            archive.writestr("baseline.xml", old.read(old.namelist()[0]))
                        archive.writestr("before.txt", "fixture\n")
                        archive.writestr("after.txt", "fixture\n")
                        for filename in ("RM-B2-1R-POPULATED-SEAL-SEED.sql", "RM-B2-1R-POPULATED-SEAL-SNAPSHOT.sql", "RM-B2-1R-POPULATED-SEAL-VERIFY.sql"):
                            archive.writestr(filename, (self.root / "docs/operations" / filename).read_bytes())
                    self.artifact_bytes[artifact_id] = memory.getvalue()
                group["artifacts"].append({"name": artifact_name, "publishedName": artifact_name, "id": artifact_id})
                artifact_id += 1
            gates.append(group)
        self.manifest = {
            "repository": "alimbetov/RM", "sha": "f" * 40, "required": gates,
        }
        self.save()
        self.patches = [
            mock.patch.object(gate, "ROOT", self.root),
            mock.patch.object(gate, "MANIFEST", self.manifest_path),
            mock.patch.object(gate, "assess", return_value={
                "catalogueSha256": "self-test", "summary": {"domains": 16}}),
            mock.patch.object(gate, "assess_role_cases", return_value={
                "catalogueSha256": "synthetic-role-proof",
                "gate": "USER_ROLE_SERVICE_QUALIFIED",
                "mandatory": 6,
                "executedPostgresql": 6,
                "verifiedInternal": 6}),
            # Synthetic composition fixtures do not contain genuine SQL
            # evidence. Mock only the dedicated archive verification boundary;
            # its path, manifest and raw SQL rejection tests live separately.
            mock.patch.object(gate, "verify_target_archive", return_value={
                "status":"PASS","sha":"f"*40,"cases":56,"javaTests":81}),
            mock.patch.object(gate, "verify_full_archive", return_value={
                "status":"PASS","sha":"f"*40,"coreCases":56,"suiteTests":81}),
            mock.patch.object(gate, "verify_upgrade_archive", return_value={
                "status":"PASS","sha":"f"*40}),
            mock.patch.object(gate, "api", side_effect=self.fake_api),
            mock.patch.dict(os.environ, {
                "GITHUB_SHA": "f" * 40, "GITHUB_REPOSITORY": "alimbetov/RM",
                "GH_TOKEN": "self-test-only",
            }),
        ]
        for patch in self.patches:
            patch.start()
            self.addCleanup(patch.stop)

    @staticmethod
    def make_zip(suites, skipped=None):
        memory = io.BytesIO()
        with zipfile.ZipFile(memory, "w") as archive:
            for suite, cases in suites.items():
                root = ET.Element("testsuite", {
                    "name": next((cls for cls, _ in gate.SELLER_EDIT_FULL
                                  if cls.rsplit(".", 1)[-1] == suite), "kz.rm." + suite), "tests": str(len(cases)),
                    "failures": "0", "errors": "0",
                    "skipped": str(sum((suite, case) in (skipped or set()) for case in cases)),
                })
                for case in cases:
                    child = ET.SubElement(root, "testcase", {"name": case})
                    if (suite, case) in (skipped or set()):
                        ET.SubElement(child, "skipped", {"message": "required test skipped"})
                archive.writestr("TEST-" + suite + ".xml", ET.tostring(root))
        return memory.getvalue()

    def fake_api(self, url, token):
        artifact_id = int(url.split("/artifacts/")[1].split("/")[0])
        return self.artifact_bytes[artifact_id]

    def save(self):
        for group in self.manifest["required"]:
            for artifact in group["artifacts"]:
                artifact["digest"] = "sha256:" + hashlib.sha256(self.artifact_bytes[artifact["id"]]).hexdigest()
        self.manifest_path.write_text(json.dumps(self.manifest))

    def verify_fixture(self):
        # XML mutation tests model newly published archives, not transport corruption.
        self.save()
        return gate.verify()

    def test_single_pg_composition_counts_only_physical_reports(self):
        self.check_single_pg_composition()

    def test_sharded_composition_counts_only_union(self):
        self.check_single_pg_composition(sharded=True)

    def test_sharded_composition_rejects_source_alias(self):
        self.check_single_pg_composition(sharded=True, alias=True)

    def test_sharded_composition_rejects_invalid_source_provenance(self):
        self.check_single_pg_composition(sharded=True, bad_source=True)

    def check_single_pg_composition(self, sharded=False, alias=False, bad_source=False):
        # Historical fixture uses two physical archives. Merge their cases
        # into one fixture; raw seal validation has separate contract tests.
        self.assertEqual(self.verify_fixture(), 0)
        old_manifest = json.loads(self.manifest_path.read_text())
        sha = self.manifest["sha"]
        domain = next(g for g in self.manifest["required"] if g["name"].startswith("RM Domain Security"))
        qr = next(g for g in self.manifest["required"] if g["name"] == gate.RET04_WORKFLOW)
        da = next(a for a in domain["artifacts"] if a["name"] == "kms-postgres-surefire")
        qa = next(a for a in qr["artifacts"] if a["name"] == "qr07-full-pg-" + sha)
        def roots(artifact):
            with zipfile.ZipFile(io.BytesIO(self.artifact_bytes[artifact["id"]])) as z:
                return {ET.fromstring(z.read(n)).get("name"): ET.fromstring(z.read(n))
                        for n in z.namelist() if n.endswith(".xml")}
        dr, qr_roots = roots(da), roots(qa)
        added = added_skips = 0
        for name, root in qr_roots.items():
            if name not in dr:
                dr[name] = root
                added += int(root.get("tests"))
                added_skips += int(root.get("skipped"))
                continue
            d = dr[name]
            seen = {c.get("name") for c in d.findall("testcase")}
            for c in root.findall("testcase"):
                if c.get("name") not in seen:
                    d.append(c)
                    added += 1
                    added_skips += int(c.find("skipped") is not None)
            d.set("tests", str(len(d.findall("testcase"))))
            d.set("skipped", str(sum(c.find("skipped") is not None for c in d.findall("testcase"))))
        output = io.BytesIO()
        with zipfile.ZipFile(output, "w") as z:
            for name, root in dr.items():
                z.writestr("surefire-reports/TEST-" + name + ".xml", ET.tostring(root))
        self.artifact_bytes[da["id"]] = output.getvalue()
        old_qr = sum(int(r.get("tests")) for r in qr_roots.values())
        old_qr_skips = sum(int(r.get("skipped")) for r in qr_roots.values())
        qr["artifacts"].remove(qa)
        self.manifest["evidenceProtocol"] = gate.SHARDED_PG_PROTOCOL if sharded else gate.SINGLE_PG_PROTOCOL
        proof = {"sha": sha, "artifactId": da["id"], "countedFullExecutions": 1,
                 "logicalConsumers": {"DOMAIN_FULL_PG": da["id"], "QR_FULL_PG": da["id"]}}
        if sharded:
            proof["sourceArtifactIds"] = [da["id"] if alias else 10001, 10002, 10003]
            proof["sourceArtifactCount"] = 3
            check_patch = mock.patch("rm_ci_pg_canonical_shards.verify", return_value=proof,
                                     side_effect=ValueError("Invalid source provenance") if bad_source else None)
        else:
            check_patch = mock.patch.object(gate, "verify_canonical_archive", return_value=proof)
        with check_patch as check:
            self.assertEqual(self.verify_fixture(), int(alias or bad_source))
            check.assert_called_once()
        result = json.loads(self.manifest_path.read_text())
        if bad_source:
            self.assertTrue(any("Invalid source provenance" in e for e in result["evidenceErrors"]))
            self.assertEqual(result["qa01bGate"], "FAIL")
            return
        if alias:
            self.assertTrue(any("shard source artifact alias" in e for e in result["evidenceErrors"]))
            self.assertEqual(result["qa01bGate"], "FAIL")
            return
        self.assertEqual(result["singlePgEvidence"]["physicalArtifactCount"], 20)
        if sharded:
            self.assertEqual(result["singlePgEvidence"]["totalSourceAndMandatoryArtifacts"], 23)
        self.assertEqual(result["testCounts"]["tests"], old_manifest["testCounts"]["tests"] - old_qr + added)
        self.assertEqual(result["testCounts"]["skipped"], old_manifest["testCounts"]["skipped"] - old_qr_skips + added_skips)
        self.assertEqual(result["ret04DurableQualification"]["fullRegression"]["artifactId"], da["id"])
        self.assertEqual(result["admission"], "HOLD")

    def test_archive_digest_mismatch_blocks_admission(self):
        artifact = self.manifest["required"][0]["artifacts"][0]
        self.artifact_bytes[artifact["id"]] += b"tamper"
        self.assertEqual(gate.verify(), 1)
        result = json.loads(self.manifest_path.read_text())
        self.assertTrue(any("Artifact archive digest mismatch" in e for e in result["evidenceErrors"]))

    def test_rerun_archive_name_binding(self):
        group = self.manifest["required"][0]
        group["run_attempt"] = 2
        for artifact in group["artifacts"]:
            artifact["publishedName"] = artifact["name"] + "-attempt-2"
        self.assertEqual(self.verify_fixture(), 0)
        group["artifacts"][0]["publishedName"] = group["artifacts"][0]["name"]
        self.assertEqual(self.verify_fixture(), 1)
        result = json.loads(self.manifest_path.read_text())
        self.assertTrue(any("Artifact attempt binding mismatch" in e for e in result["evidenceErrors"]))

    def test_all_required_evidence_passes_without_granting_production_admission(self):
        # This is a composition test, not proof that W6 is complete. The
        # real assessor must still report RET04-D as HOLD. Simulate a future
        # admitted W6 outcome at this boundary only, after checking all
        # synthetic mapped PostgreSQL executions and other prerequisite gates.
        real_assessor = gate.assess_mvp_service

        def qualified_fixture(root, passed_cases, sha, admission_pass):
            self.assertTrue(admission_pass)
            report = real_assessor(root, passed_cases, sha, admission_pass)
            self.assertEqual(report["missingExecution"], [])
            self.assertEqual(report["gate"], "HOLD")
            self.assertEqual(
                [(x["id"], x["verdict"]) for x in report["semanticGaps"]],
                [("CORE-RET-04", "SUPPORTING_PARTIAL")],
            )
            return dict(report, gate="CORE_SERVICE_EVIDENCE_QUALIFIED",
                        verifiedCoreP0=report["totalCoreP0"],
                        verifiedTaskAddenda=report["taskAddendumTotal"],
                        semanticGaps=[])

        with mock.patch.object(gate, "assess_mvp_service",
                               side_effect=qualified_fixture) as assessor:
            self.assertEqual(self.verify_fixture(), 0)
            assessor.assert_called_once()
        result = json.loads(self.manifest_path.read_text())
        self.assertEqual(result["qa01bGate"], "PASS")
        self.assertEqual(result["admission"], "HOLD")
        self.assertEqual(result["businessQualificationGate"], "PASS")
        self.assertEqual(result["productionReleaseGate"], "HOLD")
        self.assertTrue(result["migrationFingerprint"]["sha256"])
        self.assertGreater(result["testCounts"]["tests"], 0)

    def test_real_semantic_gaps_hold_even_with_all_mapped_pg_methods(self):
        # Restore the real, unmodified registry in the temporary workspace.
        # The generated artifacts already contain all its mapped methods.
        (self.root / MVP_MAPPING).write_bytes(self.real_mvp_mapping)
        real = json.loads(self.real_mvp_mapping)
        incomplete = [row for row in (*real["scenarios"], *real["taskAddendum"])
                      if row["mappingVerdict"] != "EXACT"]
        if not incomplete:
            # Keep a permanent negative control after real release closure.
            real["scenarios"][0]["mappingVerdict"] = "SUPPORTING_PARTIAL"
            real["scenarios"][0]["openRequirement"] = "Synthetic missing business variant"
            (self.root / MVP_MAPPING).write_text(json.dumps(real))
        self.assertEqual(self.verify_fixture(), 0)
        result = json.loads(self.manifest_path.read_text())
        self.assertEqual(result["qa01bGate"], "PASS")
        self.assertEqual(result["mvpServiceQualification"]["gate"], "HOLD")
        self.assertEqual(result["admission"], "HOLD")
        self.assertEqual(result["evidenceErrors"], [])
        self.assertEqual(result["businessQualificationGate"], "HOLD")
        self.assertEqual(result["productionReleaseGate"], "HOLD")
        self.assertTrue(result["mvpServiceQualification"]["semanticGaps"])
        report = json.loads((self.root / "rm-mvp-service-coverage.json").read_text())
        self.assertEqual(report["missingExecution"], [])
        self.assertTrue(report["semanticGaps"])

    def test_ret04_partial_verdict_is_not_promoted_by_synthetic_execution(self):
        # All fixture methods execute, but the explicit RET04-D guard remains.
        self.assertEqual(self.verify_fixture(), 0)
        result = json.loads(self.manifest_path.read_text())
        self.assertEqual(result["qa01bGate"], "PASS")
        self.assertEqual(result["mvpServiceQualification"]["gate"], "HOLD")
        self.assertEqual(result["admission"], "HOLD")
        report = json.loads((self.root / "rm-mvp-service-coverage.json").read_text())
        self.assertEqual(report["missingExecution"], [])
        self.assertEqual(
            [(x["id"], x["verdict"]) for x in report["semanticGaps"]],
            [("CORE-RET-04", "SUPPORTING_PARTIAL")],
        )

    def test_missing_mapped_execution_still_blocks_development_ci(self):
        real_assessor = gate.assess_mvp_service

        def missing_fixture(root, passed_cases, sha, admission_pass):
            report = real_assessor(root, passed_cases, sha, admission_pass)
            return dict(report, gate="HOLD", missingExecution=[{"id": "missing-probe"}])

        with mock.patch.object(gate, "assess_mvp_service", side_effect=missing_fixture):
            self.assertEqual(self.verify_fixture(), 1)
        result = json.loads(self.manifest_path.read_text())
        self.assertEqual(result["developmentCiGate"], "FAIL")
        self.assertEqual(result["businessQualificationGate"], "HOLD")
        self.assertTrue(any("missing exact-SHA" in e for e in result["evidenceErrors"]))

    def test_ret04_missing_raw_evidence_blocks_global_gate(self):
        with mock.patch.object(gate,"verify_target_archive",side_effect=ValueError("missing RET04 snapshots")):
            self.assertEqual(self.verify_fixture(),1)
        result=json.loads(self.manifest_path.read_text())
        self.assertEqual(result["ret04DurableQualification"]["status"],"HOLD")
        self.assertTrue(any("missing RET04 snapshots" in e for e in result["evidenceErrors"]))

    def test_returns_0300_missing_or_invalid_evidence_blocks_global_gate(self):
        with mock.patch.object(gate,"verify_upgrade_archive",side_effect=ValueError("invalid 0300 evidence")):
            self.assertEqual(self.verify_fixture(),1)
        result=json.loads(self.manifest_path.read_text())
        self.assertEqual(result["returns0300PopulatedUpgrade"]["status"],"HOLD")
        self.assertEqual(result["qa01bGate"],"FAIL")
        self.assertTrue(any("invalid 0300 evidence" in error for error in result["evidenceErrors"]))

    def test_ret04_reverified_evidence_does_not_promote_semantic_verdict(self):
        self.assertEqual(self.verify_fixture(), 0)
        result=json.loads(self.manifest_path.read_text())
        self.assertEqual(result["ret04DurableQualification"]["status"],"PG_EVIDENCE_REVERIFIED")
        self.assertEqual(result["ret04DurableQualification"]["cases"],56)
        self.assertEqual(result["ret04DurableQualification"]["mappingVerdict"],"SUPPORTING_PARTIAL")
        self.assertEqual(result["admission"],"HOLD")

    def test_surefire_malformed_case_evidence_fails_closed(self):
        artifact_id = next(a["id"] for a in self.manifest["required"][0]["artifacts"]
                           if a["name"] == "kms-postgres-surefire")
        original = self.artifact_bytes[artifact_id]
        for mutation, expected in (
                ("counter", "Surefire testcase counters mismatch"),
                ("hidden_failure", "Surefire testcase counters mismatch"),
                ("hidden_error", "Surefire testcase counters mismatch"),
                ("duplicate", "Unnamed or duplicate testcase"),
                ("unnamed", "Unnamed or duplicate testcase"),
                ("conflicting", "Conflicting testcase outcomes")):
            with self.subTest(mutation=mutation):
                output = io.BytesIO()
                with zipfile.ZipFile(io.BytesIO(original)) as source, zipfile.ZipFile(output, "w") as target:
                    for index, member in enumerate(source.namelist()):
                        data = source.read(member)
                        if index == 0:
                            root = ET.fromstring(data)
                            case = root.find("testcase")
                            if mutation == "counter":
                                root.set("tests", str(int(root.get("tests")) + 1))
                            elif mutation in ("hidden_failure", "hidden_error"):
                                ET.SubElement(case, mutation.removeprefix("hidden_"))
                            elif mutation == "duplicate":
                                root.append(ET.fromstring(ET.tostring(case)))
                            elif mutation == "unnamed":
                                case.attrib.pop("name")
                            else:
                                ET.SubElement(case, "failure")
                                ET.SubElement(case, "skipped")
                            data = ET.tostring(root)
                        target.writestr(member, data)
                self.artifact_bytes[artifact_id] = output.getvalue()
                self.assertEqual(self.verify_fixture(), 1)
                result = json.loads(self.manifest_path.read_text())
                self.assertTrue(any(expected in error for error in result["evidenceErrors"]),
                                result["evidenceErrors"])
        self.artifact_bytes[artifact_id] = original

    def test_skip_audit_uses_full_identity_and_separates_environments(self):
        group = self.manifest["required"][0]
        h2 = next(a["id"] for a in group["artifacts"] if a["name"] == "kms-h2-surefire")
        pg = next(a["id"] for a in group["artifacts"] if a["name"] == "kms-postgres-surefire")
        self.artifact_bytes[h2] = self.make_zip({"AuditProbeTest": ["probe"]},
                                               {("AuditProbeTest", "probe")})
        original = self.artifact_bytes[pg]
        output = io.BytesIO()
        with zipfile.ZipFile(io.BytesIO(original)) as source, zipfile.ZipFile(output, "w") as target:
            for member in source.namelist():
                target.writestr(member, source.read(member))
            root = ET.Element("testsuite", {"name": "kz.rm.AuditProbeTest", "tests": "1",
                                            "failures": "0", "errors": "0", "skipped": "0"})
            ET.SubElement(root, "testcase", {"name": "probe"})
            target.writestr("TEST-AuditProbeTest.xml", ET.tostring(root))
        self.artifact_bytes[pg] = output.getvalue()
        self.assertEqual(self.verify_fixture(), 0)  # semantic HOLD does not fail development CI
        audit = json.loads(self.manifest_path.read_text())["skipAudit"]
        row = next(x for x in audit["executions"] if x["class"] == "kz.rm.AuditProbeTest")
        self.assertEqual(row["status"], "PASS_ELSEWHERE_OTHER_ENV")
        self.assertEqual(row["alternativePasses"], ["kms-postgres-surefire"])
        self.assertEqual(row["policyVerdict"], "REVIEW_REQUIRED")
        self.assertTrue(audit["inventoryComplete"])

    def test_short_suite_collision_blocks_admission(self):
        artifact_id = next(a["id"] for a in self.manifest["required"][0]["artifacts"]
                           if a["name"] == "kms-postgres-surefire")
        original = self.artifact_bytes[artifact_id]
        output = io.BytesIO()
        with zipfile.ZipFile(io.BytesIO(original)) as source, zipfile.ZipFile(output, "w") as target:
            for member in source.namelist():
                target.writestr(member, source.read(member))
            root = ET.Element("testsuite", {"name": "other.CommercialCoreE2EQualificationTest",
                                            "tests": "1", "failures": "0", "errors": "0", "skipped": "0"})
            ET.SubElement(root, "testcase", {"name": "collisionProbe"})
            target.writestr("TEST-other.CommercialCoreE2EQualificationTest.xml", ET.tostring(root))
        self.artifact_bytes[artifact_id] = output.getvalue()
        self.assertEqual(self.verify_fixture(), 1)
        result = json.loads(self.manifest_path.read_text())
        self.assertTrue(any("Ambiguous short suite identifiers" in e for e in result["evidenceErrors"]))
        self.assertIn("CommercialCoreE2EQualificationTest", result["skipAudit"]["classIdentityCollisions"])

    def test_populated_seal_missing_raw_evidence_fails_closed(self):
        artifact = next(a for g in self.manifest["required"] for a in g["artifacts"]
                        if a["name"].startswith("rm-intelligence-populated-seal-"))
        original = self.artifact_bytes[artifact["id"]]
        for missing in ("before.txt", "baseline.xml"):
            output = io.BytesIO()
            with zipfile.ZipFile(io.BytesIO(original)) as source, zipfile.ZipFile(output, "w") as target:
                for member in source.namelist():
                    if member != missing:
                        target.writestr(member, source.read(member))
            self.artifact_bytes[artifact["id"]] = output.getvalue()
            self.assertEqual(self.verify_fixture(), 1)
        self.artifact_bytes[artifact["id"]] = original

    def test_wrong_commit_sha_fails_closed(self):
        self.manifest["sha"] = "bad"
        self.save()
        self.assertEqual(self.verify_fixture(), 1)
        self.assertEqual(json.loads(self.manifest_path.read_text())["qa01bGate"], "FAIL")

    def test_missing_h2_artifact_fails_closed(self):
        self.manifest["required"][0]["artifacts"] = self.manifest["required"][0]["artifacts"][1:]
        self.save()
        self.assertEqual(self.verify_fixture(), 1)

    def test_kms_paired_lifecycle_required_evidence_contract(self):
        required = gate.REQUIRED_CASES["kms-postgres-surefire"]
        self.assertIn(("KmsDeploymentGuardTest", "urR34DeploymentConfigurationAcceptsPairedLifecycleFlags"), required)
        self.assertNotIn(("KmsDeploymentGuardTest", "urR34DeploymentConfigurationAcceptsOnlySafeImmutableKeyModes"), required)
        for case in (
            ("KmsFencedJobQualificationTest", "expiredOldWorkerCannotCommitAfterSuccessorAcquiresLease"),
            ("KmsFencedJobQualificationTest", "concurrentAcquireElectsOnlyOneWinner"),
            ("KmsFencedJobQualificationTest", "callbackThatOutlivesItsLeaseMustRollbackBeforeCommit"),
            ("KmsKeyPromotionQualificationTest", "twoContendersCommitExactlyOnePromotion"),
            ("KmsKeyPromotionQualificationTest", "promotionWaitsForAdmittedWriterCommit"),
            ("KmsKeyPromotionQualificationTest", "promotionAndAuditAreOneAtomicCommit"),
            ("KmsRelationalReencryptionQualificationTest", "boundedRestartReplayAndTenantIsolationPg"),
            ("KmsRelationalReencryptionQualificationTest", "corruptCiphertextRollsBackEntireBatchPg"),
            ("KmsRelationalReencryptionQualificationTest", "lockedBusinessRowAbortsBatchWithoutOverwritingPg"),
            ("KmsRelationalReencryptionQualificationTest", "completeMaintenanceResumesFromDatabasePg"),
            ("KmsRelationalReencryptionQualificationTest", "archiveOnlyAfterMigrationAndReuseSlotPg"),
        ):
            self.assertIn(case, required)

    def test_required_postgresql_case_skipped_fails_closed(self):
        artifact_id = next(a["id"] for a in self.manifest["required"][0]["artifacts"]
                           if a["name"] == "kms-postgres-surefire")
        suite = "InventoryTransferStocktakeQualificationTest"
        method = "postgresInv16ConcurrentAdvanceCannotDoubleCommitCursorOrFindings"
        self.assertIn((suite, method), gate.REQUIRED_CASES["kms-postgres-surefire"])
        original = self.artifact_bytes[artifact_id]
        output = io.BytesIO()
        changed = 0
        # Mutate just the required case in the complete positive fixture.
        # Rebuilding a partial archive loses unrelated mandatory seller evidence.
        with zipfile.ZipFile(io.BytesIO(original)) as source, zipfile.ZipFile(output, "w") as target:
            for member in source.namelist():
                data = source.read(member)
                if member == "TEST-" + suite + ".xml":
                    root = ET.fromstring(data)
                    matches = [case for case in root.findall("testcase")
                               if case.get("name") == method]
                    self.assertEqual(len(matches), 1)
                    case = matches[0]
                    self.assertIsNone(case.find("skipped"))
                    self.assertIsNone(case.find("failure"))
                    self.assertIsNone(case.find("error"))
                    ET.SubElement(case, "skipped", {"message": "required test skipped"})
                    root.set("skipped", str(int(root.get("skipped", "0")) + 1))
                    data = ET.tostring(root)
                    changed += 1
                target.writestr(member, data)
        self.assertEqual(changed, 1)
        self.artifact_bytes[artifact_id] = output.getvalue()
        self.assertEqual(self.verify_fixture(), 1)
        result = json.loads(self.manifest_path.read_text())
        self.assertEqual(result["qa01bGate"], "FAIL")
        self.assertEqual(result["developmentCiGate"], "FAIL")
        self.assertEqual(result["businessQualificationGate"], "HOLD")
        self.assertEqual(result["productionReleaseGate"], "HOLD")
        errors = result["evidenceErrors"]
        self.assertTrue(any("required PostgreSQL tests missing/skipped" in error
                            and method in error for error in errors), errors)
        self.assertFalse(any("seller full-class evidence missing" in error
                             for error in errors), errors)

    def test_task_evidence_requires_exact_methods_and_exact_h2_skips(self):
        suite = "TaskServiceQualificationTest"
        for prefix in ("rm-task-h2-", "rm-task-postgresql-", "rm-task-r32a-populated-pg-"):
            artifact_id = next(a["id"] for g in self.manifest["required"]
                               for a in g["artifacts"] if a["name"].startswith(prefix))
            original = self.artifact_bytes[artifact_id]
            with zipfile.ZipFile(io.BytesIO(original)) as archive:
                root = ET.fromstring(archive.read(archive.namelist()[0]))
                names = [c.get("name") for c in root.findall("testcase")]
                skips = {(suite, c.get("name")) for c in root.findall("testcase")
                         if c.find("skipped") is not None}
            with self.subTest(artifact=prefix):
                try:
                    self.assertEqual(len(names), 60)
                    self.assertEqual(len(skips), 20 if prefix == "rm-task-h2-" else 0)
                    self.assertIn("bsrTask01SignedRealCrmFollowupLifecycleAndDeniedSources", names)
                    self.assertIn("bsrTask02RealCancellationAndFollowupBothCommitOrdersPg", names)
                    self.assertNotIn((suite, "bsrTask01SignedRealCrmFollowupLifecycleAndDeniedSources"), skips)
                    self.assertEqual((suite, "bsrTask02RealCancellationAndFollowupBothCommitOrdersPg") in skips, prefix == "rm-task-h2-")
                    self.assertIn("oidcReconciliationAndQueueDoNotExposeOtherManagersTasks", names)
                    self.assertNotIn((suite, "oidcReconciliationAndQueueDoNotExposeOtherManagersTasks"), skips)
                    # Preserve the count but substitute a fake successful case.
                    altered = ["unrelatedReplacement" if n == "xdGlobalSuspensionAllowsRecoveryWithoutChangingMembership"
                               else n for n in names]
                    self.artifact_bytes[artifact_id] = self.make_zip({suite: altered}, skips)
                    self.assertEqual(self.verify_fixture(), 1)
                    self.assertTrue(any("TASK exact method mismatch" in e and e.startswith(prefix)
                                        for e in json.loads(self.manifest_path.read_text())["evidenceErrors"]))
                    altered = ["unrelatedReplacement" if n == "oidcReconciliationAndQueueDoNotExposeOtherManagersTasks" else n for n in names]
                    self.artifact_bytes[artifact_id] = self.make_zip({suite: altered}, skips)
                    self.assertEqual(self.verify_fixture(), 1)
                    self.assertTrue(any("TASK exact method mismatch" in e and "oidcReconciliationAndQueueDoNotExposeOtherManagersTasks" in e and e.startswith(prefix)
                                        for e in json.loads(self.manifest_path.read_text())["evidenceErrors"]))
                    # The new portable signed-CRM case cannot be replaced by an unrelated pass.
                    altered = ["unrelatedReplacement" if n == "bsrTask01SignedRealCrmFollowupLifecycleAndDeniedSources" else n for n in names]
                    self.artifact_bytes[artifact_id] = self.make_zip({suite: altered}, skips)
                    self.assertEqual(self.verify_fixture(), 1)
                    self.assertTrue(any("TASK exact method mismatch" in e and "bsrTask01SignedRealCrmFollowupLifecycleAndDeniedSources" in e and e.startswith(prefix)
                                        for e in json.loads(self.manifest_path.read_text())["evidenceErrors"]))
                    if prefix == "rm-task-h2-":
                        # The new PG-only case cannot be replaced by skipping the portable one.
                        swapped_new = (skips - {(suite, "bsrTask02RealCancellationAndFollowupBothCommitOrdersPg")}) | {(suite, "bsrTask01SignedRealCrmFollowupLifecycleAndDeniedSources")}
                        self.artifact_bytes[artifact_id] = self.make_zip({suite: names}, swapped_new)
                        self.assertEqual(self.verify_fixture(), 1)
                        self.assertTrue(any("TASK exact skip mismatch" in e and "bsrTask02RealCancellationAndFollowupBothCommitOrdersPg" in e and e.startswith(prefix)
                                            for e in json.loads(self.manifest_path.read_text())["evidenceErrors"]))
                        # Same counts, wrong skip identities: a portable case must not disappear.
                    else:
                        # A new mandatory PostgreSQL interleaving must not be silently skipped.
                        self.artifact_bytes[artifact_id] = self.make_zip({suite: names}, {(suite, "bsrTask02RealCancellationAndFollowupBothCommitOrdersPg")})
                        self.assertEqual(self.verify_fixture(), 1)
                        self.assertTrue(any("TASK exact" in e and e.startswith(prefix)
                                            for e in json.loads(self.manifest_path.read_text())["evidenceErrors"]))
                    if prefix == "rm-task-h2-":
                        swapped = (skips - {(suite, "xdPostgresqlUnavailableRecoverySerializesWithMembershipAndGlobalRestore")}) | {
                            (suite, "xdGlobalSuspensionAllowsRecoveryWithoutChangingMembership")}
                        self.artifact_bytes[artifact_id] = self.make_zip({suite: names}, swapped)
                        self.assertEqual(self.verify_fixture(), 1)
                        self.assertTrue(any("TASK exact skip mismatch" in e and e.startswith(prefix)
                                            for e in json.loads(self.manifest_path.read_text())["evidenceErrors"]))
                finally:
                    self.artifact_bytes[artifact_id] = original

    def test_r2c_missing_artifact_fails_closed(self):
        group = next(g for g in self.manifest["required"] if g["name"] ==
                     "RM CUR-R2C Policy Schema PostgreSQL Qualification")
        group["artifacts"] = group["artifacts"][:-1]
        self.save()
        self.assertEqual(self.verify_fixture(), 1)
        self.assertTrue(any("missing/duplicate artifact declarations" in e for e in
                            json.loads(self.manifest_path.read_text())["evidenceErrors"]))

    def test_r2c_incomplete_or_skipped_evidence_fails_closed(self):
        group = next(g for g in self.manifest["required"] if g["name"] ==
                     "RM CUR-R2C Policy Schema PostgreSQL Qualification")
        for prefix in ("cur-r2c-policy-pg-", "cur-r2c-populated-pg-", "cur-r2c-anchor-populated-pg-"):
            artifact_id = next(a["id"] for a in group["artifacts"] if a["name"].startswith(prefix))
            original = self.artifact_bytes[artifact_id]
            with self.subTest(artifact=prefix):
                try:
                    self.artifact_bytes[artifact_id] = self.make_zip(
                        {"FxAutoPolicySchemaPgTest": ["onlyOne"]})
                    self.save()
                    self.assertEqual(self.verify_fixture(), 1)
                    self.assertTrue(any(e.startswith(prefix) for e in
                                        json.loads(self.manifest_path.read_text())["evidenceErrors"]))
                    with zipfile.ZipFile(io.BytesIO(original)) as archive:
                        suites = {}
                        for member in archive.namelist():
                            root = ET.fromstring(archive.read(member))
                            suites[root.attrib["name"].split(".")[-1]] = [
                                case.attrib["name"] for case in root.findall("testcase")]
                    suite = next(iter(suites))
                    self.artifact_bytes[artifact_id] = self.make_zip(
                        suites, {(suite, suites[suite][0])})
                    self.save()
                    self.assertEqual(self.verify_fixture(), 1)
                    self.assertTrue(any(e.startswith(prefix) for e in
                                        json.loads(self.manifest_path.read_text())["evidenceErrors"]))
                finally:
                    self.artifact_bytes[artifact_id] = original


if __name__ == "__main__":
    unittest.main()
