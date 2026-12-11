#!/usr/bin/env python3
"""Supplemental management admission. Contract coverage is not runtime admission."""
import hashlib
import io
import json
import os
import re
import subprocess
import time
import zipfile
from pathlib import Path
from urllib.parse import urlsplit
import xml.etree.ElementTree as ET
from verify_rm_development_admission import api, evaluate, retryable, require
from verify_rm_qa_01b import api as download
from verify_rm_management_http_evidence import collect, DOMAINS, FAILURES

ROOT = Path(__file__).resolve().parents[2]
METHODS = {"get", "post", "put", "patch", "delete", "head", "options", "trace"}
ROWS = (
    {"path": ".github/workflows/rm-evt-ie06-preview.yml",
     "name": "RM EVT IE-06 PostgreSQL Preview Qualification",
     "artifacts": ["evt-ie06-preview-{sha}-attempt-{attempt}",
                   "evt-recipient-populated-upgrade-{sha}-attempt-{attempt}"]},
    {"path": ".github/workflows/rustfs-real-infra-e2e.yml",
     "name": "RustFS Real Infrastructure E2E",
     "artifacts": ["rm-url-migration-{sha}-{attempt}"]},
)

def sha256(data):
    return hashlib.sha256(data).hexdigest()

def read_json(path):
    return json.loads(path.read_text(encoding="utf-8"))

def load_operations(files, staged=False):
    routes, ids = {}, set()
    for path in files:
        doc = read_json(path)
        require(doc.get("x-rm-admission") == "HOLD" if staged else ".staged." not in path.name,
                "CONTRACT_SCOPE")
        for route, methods in doc["paths"].items():
            require(route.startswith("/api/v1/") and "servers" not in methods, "ROUTE_SCOPE")
            for verb, operation in methods.items():
                if verb not in METHODS:
                    continue
                key, op = verb.upper()+" "+route, operation["operationId"]
                require(key not in routes and op not in ids and isinstance(op,str) and bool(op), "DUPLICATE_CONTRACT")
                require("servers" not in operation and any(str(x).startswith("2") for x in operation["responses"]),
                        "OPERATION_CONTRACT")
                ids.add(op)
                routes[key] = {"operationId": op, "contract": path.name}
    return routes

def crosswalk(root, sha):
    contracts = root/"src/test/resources/contracts"
    native = [x.rsplit(" ",1)[0] for x in (contracts/"native-v1.routes").read_text().splitlines()]
    other = (contracts/"non-native-v1.routes").read_text().splitlines()
    universe = set(native+other)
    require(len(universe) == len(native)+len(other), "DUPLICATE_FROZEN_ROUTE")
    active = load_operations(sorted((root/"docs/api").glob("*.openapi.json")))
    staged = load_operations([root/"docs/spec"/x[0] for x in DOMAINS], staged=True)
    require(set(active) == universe and not (contracts/"openapi-v1.pending.routes").read_text().splitlines(),
            "ACTIVE_OPENAPI_DRIFT")
    require(len(staged) == 13 and not (set(active)&set(staged)), "STAGED_ADMISSION_DRIFT")
    require(not ({v["operationId"] for v in active.values()} & {v["operationId"] for v in staged.values()}),
            "CROSS_SCOPE_OPERATION_ID")
    register = (root/"docs/reviews/RM-FAS-AUDIT-REGISTER.md").read_text()
    accepted = register.split("\n## 2. Module progress index",1)[0]
    evidence = {}
    for line in accepted.splitlines():
        fields = [v.strip() for v in line.split("|")]
        if len(fields) < 10 or fields[3] != "operation" or not fields[8].startswith("AUDITED"):
            continue
        route, source = fields[2].strip(chr(96)), fields[4].strip(chr(96))
        require(route in active or route in staged, "UNMAPPED_FAS_ROUTE")
        require(re.fullmatch("[0-9a-f]{40}",source) is not None, "FAS_SHA")
        require(route not in evidence, "DUPLICATE_FAS_ROUTE")
        evidence[route] = source
    require(set(staged) <= set(evidence), "MISSING_MANAGEMENT_FAS")
    result = []
    for scope, ops in (("ACTIVE_CONTRACT",active),("STAGED_HOLD",staged)):
        for route, info in sorted(ops.items()):
            result.append(dict(info, route=route, scope=scope,
                               fasAcceptedSha=evidence.get(route),
                               fasDisposition="HISTORICAL_REGISTERED" if route in evidence else "NOT_REGISTERED",
                               currentRuntime="NOT_ASSERTED"))
    return {"schema":"RM-FRONTEND-READINESS/v1","sha":sha,"active":len(active),"staged":len(staged),
            "activeFasRegistered":len(set(active)&set(evidence)),"stagedFasRegistered":len(set(staged)&set(evidence)),
            "activeFasNotRegistered":len(set(active)-set(evidence)),"productionAdmission":"HOLD",
            "operations":result}

def archive(data, digest):
    require(digest=="sha256:"+sha256(data),"ARCHIVE_DIGEST")
    z=zipfile.ZipFile(io.BytesIO(data))
    names=z.namelist()
    require(len(names)==len(set(names)) and z.testzip() is None,"ARCHIVE_INTEGRITY")
    return z

def member(z,name):
    matches=[n for n in z.namelist() if Path(n).name==name]
    require(len(matches)==1,"MISSING_OR_DUPLICATE_MEMBER: "+name)
    return z.read(matches[0])

def bound(doc,sha,run,attempt,run_key="run_id"):
    require(doc["sha"]==sha and str(doc[run_key])==str(run) and str(doc["attempt"])==str(attempt),
            "EXACT_EVIDENCE_IDENTITY")

def xml_cases(data):
    suite=ET.fromstring(data)
    cases=suite.findall("testcase")
    require(suite.tag=="testsuite" and int(suite.get("tests","-1"))==len(cases) and bool(cases),
            "XML_COUNT")
    require(all(suite.get(k,"0")=="0" for k in ("failures","errors","skipped")) and
            all(not any(c.find(t) is not None for t in FAILURES) for c in cases),"XML_NONPASS")
    keys=[(c.get("classname"),c.get("name")) for c in cases]
    require(len(keys)==len(set(keys)) and all(c and n for c,n in keys),"XML_DUPLICATE_CASE")
    return cases

def verify_pg(z,root,sha,run,attempt):
    doc=json.loads(member(z,"evt-preview-evidence.json"))
    bound(doc,sha,run,attempt)
    suites={
        "TEST-kz.rm.evt.AuthorizedPlacedPreviewQualificationTest.xml":doc["mandatory_cases"],
        "TEST-kz.rm.evt.PlacedNotificationPolicyTest.xml":None,
        "TEST-kz.rm.evt.PlacedNotificationRuleTest.xml":None,
        "TEST-kz.rm.evt.PlacedNotificationTemplateTest.xml":None,
        "TEST-kz.rm.iam.IamNativeHttpQualificationTest.xml":1,
        "TEST-kz.rm.iam.NativeReportManagementHttpQualificationTest.xml":1,
    }
    require(set(doc["xml_sha256"])==set(suites) and doc["mandatory_cases"]>=72 and
            doc["pure_cases"]>=30 and doc["report_http_cases"]==doc["candidate_report_http_cases"]==1,
            "PG_SUITE_INVENTORY")
    all_cases=[];pure=0
    for name,count in suites.items():
        data=member(z,name)
        require(sha256(data)==doc["xml_sha256"][name],"PG_XML_DIGEST")
        cases=xml_cases(data)
        require(count is None or len(cases)==count,"PG_CASE_COUNT")
        if count is None:
            pure+=len(cases)
        all_cases.extend(cases)
    require(pure==doc["pure_cases"],"PG_PURE_COUNT")
    actual=collect(root/"docs/spec",all_cases)
    require(actual==doc["management_operations"],"PG_OPERATION_MANIFEST")
    return {"operations":sorted(actual),"testcases":len(all_cases)}

def verify_upgrade(z,sha,run,attempt):
    doc=json.loads(member(z,"evidence.json"))
    bound(doc,sha,run,attempt)
    require(member(z,"sha.txt").decode().strip()==sha and set(doc["xml_sha256"])=={"seed.xml","upgrade.xml"},
            "UPGRADE_IDENTITY")
    for name,case in (("seed.xml","seedBefore0294Pg"),("upgrade.xml","historicalIntentsFailClosedAfter0294Pg")):
        data=member(z,name)
        require(sha256(data)==doc["xml_sha256"][name] and [c.get("name") for c in xml_cases(data)]==[case],
                "UPGRADE_CASE")
    return {"testcases":2}

def verify_tls(z,sha,run,attempt,operations,active_contract_count):
    doc=json.loads(member(z,"management-runtime-evidence.json"))
    bound(doc,sha,run,attempt,"runId")
    require(member(z,"exact-sha.txt").decode().strip()==sha,"TLS_SHA")
    console=member(z,"console.log")
    require(sha256(console)==doc["consoleSha256"],"TLS_CONSOLE_DIGEST")
    jar=member(z,"jar.sha256").decode().split()
    require(len(jar)==2 and re.fullmatch("[0-9a-f]{64}",jar[0]) and jar[0]==doc["jarSha256"],"TLS_JAR_MANIFEST")
    lines=console.decode().splitlines()
    phases=[json.loads(x) for x in lines if x.startswith("{")]
    require(len(phases)==2 and phases==doc["phases"],"TLS_PHASE_MANIFEST")
    require(doc["positive"]==doc["negative"]==sorted(operations),"TLS_OPERATION_INVENTORY")
    for p,host,path,previous in zip(phases,("rm-old.example.test","rm-new.example.test"),("","/rm"),
                                    ("rm-new.example.test","rm-old.example.test")):
        url=urlsplit(p["publicBase"])
        require((url.scheme,url.hostname,url.path)==("https",host,path) and url.port and
                not url.username and not url.password and not url.query and not url.fragment and
                p["previousOrigin"]==f"https://{previous}:{url.port}","TLS_HOST_SCOPE")
        require(p["openapiContracts"]==active_contract_count and
                p["managementTlsPositiveOperations"]==p["managementTlsDeniedOperations"]==sorted(operations),
                "TLS_PHASE_OPERATION_INVENTORY")
        for key in ("qualification","health","nativeCurrentOrigin","nativePreviousOriginDenied","csrfCookieScope",
                    "persistedOffer","persistedImageDigest","revokedPublicationDenied","privateFileDenied",
                    "nativeTlsLogin","nativePrivateDownload","nativeForeignDenied","nativeLogoutDenied",
                    "nativeRustFsMetadata","managementTlsDiscovery","managementTlsSecurity","managementTlsRevocation"):
            require(p.get(key)=="PASS","TLS_PHASE_NONPASS: "+key)
    require(urlsplit(phases[0]["publicBase"]).port==urlsplit(phases[1]["publicBase"]).port and
            phases[0]["managementTlsPersistedPolicy"]=="SEEDED" and phases[1]["managementTlsPersistedPolicy"]=="PASS" and
            phases[0]["nativeUploadReplay"]=="PASS" and phases[1]["nativeReadRevocation"]=="PASS" and
            phases[0]["managementTlsReportPublication"]=="PENDING_WORKER" and phases[1]["managementTlsReportPublication"]=="PASS" and
            phases[1]["managementTlsPersistedJobs"]=="PASS" and
            lines.count("RM_MANAGEMENT_RUNTIME_REAL_REPORT_PUBLICATION_PASS")==1 and
            lines.count("RM_HOSTNAME_MIGRATION_INGRESS_PASS mode=ci-postgres-rustfs")==1,"TLS_PERSISTENCE")
    return {"positive":sorted(operations),"negative":sorted(operations),"phases":2,
            "publication":"PASS","jarDigestScope":"MANIFEST_ONLY"}

def main():
    sha=os.environ["GITHUB_SHA"];repo=os.environ["GITHUB_REPOSITORY"];token=os.environ["GH_TOKEN"]
    result={"sha":sha,"managementEvidenceGate":"FAIL","productionAdmission":"HOLD"}
    try:
        require(subprocess.check_output(["git","rev-parse","HEAD"],cwd=ROOT,text=True).strip()==sha,"CHECKOUT_MISMATCH")
        readiness=crosswalk(ROOT,sha)
        Path("rm-frontend-readiness.json").write_text(json.dumps(readiness,indent=2)+"\n")
        get=lambda path:api(path,token)
        for attempt in range(30):
            try:
                proofs=evaluate(get,list(ROWS),sha,repo)
                break
            except Exception as exc:
                if attempt==29 or not retryable(exc):
                    raise
                time.sleep(30)
        results={}
        for proof in proofs:
            for art in proof["artifactEvidence"]:
                data=download(f"https://api.github.com/repos/{repo}/actions/artifacts/{art['id']}/zip",token)
                with archive(data,art["digest"]) as z:
                    name=art["name"];run=proof["runId"];attempt=proof["attempt"]
                    if name.startswith("evt-ie06-preview-"):
                        key="postgresql";check=verify_pg(z,ROOT,sha,run,attempt)
                    elif name.startswith("evt-recipient-populated-upgrade-"):
                        key="upgrade";check=verify_upgrade(z,sha,run,attempt)
                    elif name.startswith("rm-url-migration-"):
                        key="tls";check=verify_tls(z,sha,run,attempt,
                           [x["operationId"] for x in readiness["operations"] if x["scope"]=="STAGED_HOLD"],
                           len(list((ROOT/"docs/api").glob("*.openapi.json"))))
                    else:
                        raise ValueError("UNKNOWN_ARTIFACT")
                    require(key not in results,"DUPLICATE_EVIDENCE")
                    results[key]=dict(check,runId=run,attempt=attempt,artifactId=art["id"],digest=art["digest"])
        require(set(results)=={"postgresql","upgrade","tls"},"INCOMPLETE_EVIDENCE")
        require(evaluate(get,list(ROWS),sha,repo)==proofs,"EVIDENCE_CHANGED")
        result.update(managementEvidenceGate="PASS",evidence=results)
    except Exception as exc:
        result["reason"]=type(exc).__name__+": "+str(exc)
    Path("rm-management-admission.json").write_text(json.dumps(result,indent=2)+"\n")
    manifest_path=Path("rm-exact-sha-manifest.json")
    if manifest_path.exists():
        manifest=read_json(manifest_path)
        require(manifest.get("sha")==sha,"MANIFEST_SHA")
        manifest["managementEvidenceGate"]=result["managementEvidenceGate"]
        manifest["consolidatedQualificationGate"]=("PASS" if result["managementEvidenceGate"]=="PASS"
            and manifest.get("developmentCiGate")==manifest.get("businessQualificationGate")=="PASS" else "HOLD")
        if result["managementEvidenceGate"]!="PASS":
            manifest["businessQualificationGate"]="HOLD"
        manifest_path.write_text(json.dumps(manifest,indent=2)+"\n")
    print(json.dumps(result,indent=2))
    return int(result["managementEvidenceGate"]!="PASS")

if __name__=="__main__":
    raise SystemExit(main())
