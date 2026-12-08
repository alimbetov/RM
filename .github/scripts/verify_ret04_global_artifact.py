#!/usr/bin/env python3
"""Reverify raw QR-07 artifacts inside the global exact-SHA gate (no extractall)."""
import hashlib
from collections import Counter
import json
from pathlib import Path, PurePosixPath
import re
import stat
import tempfile
import xml.etree.ElementTree as ET
import verify_ret04_evidence as d
import verify_ret04_identity_e3a as a
import verify_ret04_revocation_e3b as b
import verify_ret04_checkout_e6c as c
import verify_returns_r19 as r19

WORKFLOW = "RM QR-07 R0-R2 Physical Return PostgreSQL Qualification"
SUITE = d.SUITE
CORE = frozenset((*d.METHODS,*a.METHODS,*b.METHODS))
MANIFESTS = (("ret04-d-manifest.json", d.verify, 24, "RET04-D/v1"),
             ("ret04-e3a-manifest.json", a.verify, 24, "RET04-E3A/v1"),
             ("ret04-e3b-manifest.json", b.verify, 8, "RET04-E3B/v1"))
XML = "surefire-reports/TEST-" + SUITE + ".xml"
TARGET = "qr07-r0-evidence/"
FULL = "qr07-full-pg/"
MAX_FILE = 64*1024*1024
MAX_ARCHIVE = 256*1024*1024
BAD = {"failure","error","skipped","flakyFailure","flakyError","rerunFailure","rerunError"}

def require(ok, message):
    if not ok:
        raise ValueError(message)

def safe_members(archive):
    seen=set()
    total=0
    for info in archive.infolist():
        name=info.filename
        parts=name.rstrip("/").split("/")
        require(name and not name.startswith("/") and "\\" not in name and
                all(p not in ("", ".", "..") and ":" not in p for p in parts),
                "unsafe ZIP path")
        require(name.rstrip("/") not in seen, "duplicate ZIP entry")
        seen.add(name.rstrip("/"))
        require(not stat.S_ISLNK(info.external_attr >> 16), "ZIP symlink")
        require(0<=info.file_size<=MAX_FILE, "oversized ZIP member")
        total+=info.file_size
        require(total<=MAX_ARCHIVE, "oversized ZIP contents")
    # No file may shadow an ancestor directory (order independent).
    files={i.filename for i in archive.infolist() if not i.is_dir()}
    require(all(not any(str(parent) in files for parent in PurePosixPath(p).parents)
                for p in files), "ZIP file/directory collision")
    return files

def read_sha(archive, files, path, sha):
    require(bool(re.fullmatch(r"[0-9a-f]{40}",sha)) and path in files and
            archive.read(path).decode("ascii").strip()==sha,"RET04 artifact SHA mismatch")

def verify_suite(raw, exact):
    root=ET.fromstring(raw)
    cases=root.findall("testcase")
    require(root.tag=="testsuite" and root.get("name")==SUITE and
            root.get("tests")==str(len(cases)) and
            root.get("failures")==root.get("errors")=="0","RET04 invalid Surefire suite")
    names=[c.get("name") for c in cases]
    require(len(names)==len(set(names)) and all(names),"RET04 duplicate/unnamed testcase")
    selected=[c for c in cases if c.get("name") in CORE]
    require(len(CORE)==56 and len(selected)==56 and
            all(c.get("classname")==SUITE and not any(x.tag in BAD for x in c) for c in selected),
            "RET04 missing or nonclean core testcase")
    require(root.get("skipped")==str(sum(c.find("skipped") is not None for c in cases)),
            "RET04 invalid skipped count")
    d.verify_target_methods(root, exact=exact)
    return len(cases)

def verify_target_archive(archive, sha):
    files=safe_members(archive)
    read_sha(archive,files,TARGET+"exact-sha.txt",sha)
    require(XML in files,"RET04 target Surefire XML missing")
    require({p for p in files if PurePosixPath(p).name.startswith("TEST-") and p.endswith(".xml")}=={XML},
            "RET04 unexpected target Surefire suites")
    raw=archive.read(XML)
    verify_suite(raw,True)
    # Copy only the canonical evidence subtree, never arbitrary archive paths.
    with tempfile.TemporaryDirectory(prefix="ret04-global-") as directory:
        root=Path(directory)
        xml=root/"suite.xml"
        xml.write_bytes(raw)
        evidence=root/"evidence"
        evidence.mkdir()
        allowed={"exact-sha.txt","console.log","ret04-e6c-manifest.json","returns-r19-service.json",*(x[0] for x in MANIFESTS)}
        folders={"sql","identity-e3","revocation-e3b","revocation-iam","checkout-e6c","registration-e6c"}
        for path in sorted(files):
            if not path.startswith(TARGET):
                continue
            rel=PurePosixPath(path[len(TARGET):])
            require((len(rel.parts)==1 and rel.name in allowed) or
                    (len(rel.parts)==3 and rel.parts[0] in folders and rel.suffix==".tsv"),
                    "unexpected RET04 evidence file")
            if rel.name=="console.log":
                continue
            dest=evidence.joinpath(*rel.parts)
            dest.parent.mkdir(parents=True,exist_ok=True)
            dest.write_bytes(archive.read(path))
        # The workflow now publishes a named R1.9 service result. Recompute
        # its method evidence from the same exact-SHA XML, not the PASS label.
        service_path=evidence/"returns-r19-service.json"
        require(service_path.is_file(),"missing Returns R1.9 service report")
        service_root=ET.fromstring(raw)
        for method in r19.SERVICE:
            selected=[case for case in service_root.findall("testcase") if case.get("name")==method]
            require(len(selected)==1 and selected[0].get("classname")==SUITE and
                    not any(child.tag in BAD for child in selected[0]),
                    "Returns R1.9 service testcase not clean: "+method)
        service_expected={"scope":"service","required":len(r19.SERVICE),
                          "passed":[SUITE+"#"+method for method in r19.SERVICE]}
        require(json.loads(service_path.read_text(encoding="utf-8"))==service_expected,
                "Returns R1.9 service report differs from XML")
        results=[]
        # D, A then B: B consumes prior manifests only after independent
        # recomputation and deep equality against their published contents.
        for name, verifier, count, schema in MANIFESTS:
            path=evidence/name
            require(path.is_file(),"missing RET04 manifest "+name)
            published=json.loads(path.read_text(encoding="utf-8"))
            actual=verifier(xml,evidence,sha)
            require(published==actual,"RET04 manifest differs from recomputed evidence: "+name)
            require(actual.get("schema")==schema and actual.get("status")=="PASS" and
                    actual.get("sha")==sha and actual.get("cases")==count and
                    actual.get("surefireSha256")==hashlib.sha256(raw).hexdigest(),
                    "RET04 manifest provenance mismatch")
            results.append({"name":name,"schema":schema,"cases":count,
                            "sha256":hashlib.sha256(path.read_bytes()).hexdigest(),
                            "methods":[x["method"] for x in actual["evidence"]]})
        method_list=[x for item in results for x in item["methods"]]
        require(len(method_list)==56 and set(method_list)==CORE,"RET04 combined method coverage mismatch")
        lineage_path=evidence/"ret04-e6c-manifest.json"
        require(lineage_path.is_file(),"missing RET04 checkout lineage manifest")
        lineage=c.verify(xml,evidence,sha)
        require(json.loads(lineage_path.read_text(encoding="utf-8"))==lineage,
                "RET04 checkout lineage manifest differs")
        require(lineage.get("schema")==c.SCHEMA and lineage.get("status")=="PASS" and
                lineage.get("sha")==sha and lineage.get("cases")==56 and
                lineage.get("surefireSha256")==hashlib.sha256(raw).hexdigest() and
                {x["method"] for x in lineage["evidence"]}==CORE,"RET04 checkout lineage provenance mismatch")
        return {"status":"PASS","sha":sha,"cases":56,"javaTests":len(d.TARGET_METHODS),
                "surefireSha256":hashlib.sha256(raw).hexdigest(),"manifests":results,
                "checkoutLineage":{"schema":c.SCHEMA,"cases":56,
                    "sha256":hashlib.sha256(lineage_path.read_bytes()).hexdigest()}}

def verify_full_archive(archive, sha):
    files=safe_members(archive)
    read_sha(archive,files,FULL+"exact-sha.txt",sha)
    require(XML in files,"RET04 full regression suite missing")
    raw=archive.read(XML)
    count=verify_suite(raw,False)
    require(count>=len(d.TARGET_METHODS),"RET04 full regression suite incomplete")
    return {"status":"PASS","sha":sha,"coreCases":56,"suiteTests":count,
            "surefireSha256":hashlib.sha256(raw).hexdigest()}

HISTORICAL_0300_SHA = "676ce9c6a5818733cc1dd0a0a9e5eda1c52491fb"
SEED_METHOD = "qr07R25ProofRejectsForgeryAndRotationAndConsumesOnce"
UPGRADE_METHOD = "qr07R25HistoricalProofKeyCannotRotateOrMoveToAnotherReturn"

def verify_upgrade_archive(archive, sha):
    """Recheck the separate migration artifact without counting historical XML
    as current-SHA business execution."""
    files=safe_members(archive)
    read_sha(archive,files,"exact-sha.txt",sha)
    read_sha(archive,files,"seed/historical-sha.txt",HISTORICAL_0300_SHA)
    require("seed/historical-test-compile.patch" in files and
            bool(archive.read("seed/historical-test-compile.patch").strip()),
            "Returns 0300 historical compile patch missing")
    for path, report, scope, method in (
            ("seed/TEST-"+SUITE+".xml","seed-result.json","upgrade-seed",SEED_METHOD),
            ("upgrade.xml","upgrade-result.json","upgrade",UPGRADE_METHOD)):
        require(path in files and report in files,"Returns 0300 XML/report missing")
        root=ET.fromstring(archive.read(path))
        cases=root.findall("testcase")
        require(root.tag=="testsuite" and root.get("name")==SUITE and
                root.get("tests")=="1" and len(cases)==1 and
                all(root.get(k)=="0" for k in ("errors","failures","skipped")) and
                cases[0].get("classname")==SUITE and cases[0].get("name")==method and
                not any(child.tag in BAD for child in cases[0]),
                "Returns 0300 required testcase not clean: "+method)
        require(json.loads(archive.read(report))=={"scope":scope,"required":1,
                "passed":[SUITE+"#"+method]},"Returns 0300 report differs from XML")
    for name in ("proofs","returns","reception","keys"):
        paths=[name+suffix+".txt" for suffix in ("-before","-after","-missing")]
        require(all(path in files for path in paths),"Returns 0300 snapshots missing: "+name)
        before,after,missing=(archive.read(path).decode("ascii").splitlines() for path in paths)
        require(bool(before) and all(re.fullmatch(r"[0-9a-f]{32}",row) for row in before+after)
                and not (Counter(before)-Counter(after)) and not missing,
                "Returns 0300 preserved rows mismatch: "+name)
    require("sql-result.txt" in files and
            archive.read("sql-result.txt").decode("ascii").strip()=="POPULATED_UPGRADE_0300_PASS",
            "Returns 0300 SQL result missing")
    return {"status":"PASS","sha":sha,"historicalSha":HISTORICAL_0300_SHA,
            "seedMethod":SEED_METHOD,"upgradeMethod":UPGRADE_METHOD}
