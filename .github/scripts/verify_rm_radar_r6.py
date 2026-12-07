#!/usr/bin/env python3
"""R6 evidence shape, measured overlap and SLA. Does not authorize read activation."""
import argparse
import csv
import math
from pathlib import Path
import xml.etree.ElementTree as E

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--operational-only", action="store_true", help="Verify push scope; never certify indexed saturation")
args = parser.parse_args()
root = Path("target/radar-r6-performance")
expected_mode = "operational-only" if args.operational_only else "full"
assert (root / "r6-mode.txt").read_text().strip() == expected_mode
# Owner-approved 2026-12-07: indexed R6 only; independently verify raw samples.
R6_INDEXED_MAX_WRITER_DEGRADATION_PERCENT = 15.0

def rows(name):
    with (root / name).open(newline="") as f:
        return list(csv.DictReader(f))

def pct(values, q):
    return sorted(values)[math.ceil(q * len(values)) - 1] / 1e6

def samples(name):
    data = rows(name + "-samples.csv")
    assert [int(r["sample"]) for r in data] == list(range(1, len(data) + 1))
    ns = [int(r["nanos"]) for r in data]
    assert ns and min(ns) > 0
    return ns

def props(name):
    return dict(line.split("=", 1) for line in (root / name).read_text().splitlines())

def intervals(block, kind, directory=""):
    data = [r for r in rows(f"{directory}100000-block{block}-intervals.csv") if r["kind"] == kind]
    assert [int(r["sample"]) for r in data] == list(range(1, len(data) + 1))
    spans = [(int(r["startNanos"]), int(r["endNanos"])) for r in data]
    assert all(b > a for a,b in spans)
    assert all(a[1] <= b[0] for a,b in zip(spans,spans[1:]))
    return spans

def overlap(a,b):
    i = count = 0
    for start,end in b:
        while i < len(a) and a[i][1] <= start:
            i += 1
        if i < len(a) and a[i][0] < end:
            count += 1
    return count

cases = list(E.parse("target/radar-r6-surefire/TEST-kz.rm.tasks.TaskCalendarPgPerformanceQualificationTest.xml").getroot().iter("testcase"))
assert len(cases) == 1 and cases[0].attrib["name"] == "f213HundredThousandTasksWithHistoryAndMixedCommands"
assert not any(cases[0].find(x) is not None for x in ("failure", "error", "skipped"))
assert "tasks=100000;" in (root / "fixture-100000.txt").read_text()
pairs = rows("paired-read.csv")
assert len(pairs) == 320
for density in ("dense", "sparse"):
    for limit in (20,100):
        for page in ("first","next"):
            cell = [r for r in pairs if (r["density"],int(r["limit"]),r["page"]) == (density,limit,page)]
            assert sorted(int(r["pair"]) for r in cell) == list(range(40))
            assert sum(r["order"] == "indexed-first" for r in cell) == 20
            assert sum(r["order"] == "canonical-first" for r in cell) == 20
            assert all(r["semantic_equal"] == "true" for r in cell)
            for arm in ("canonical","indexed"):
                ns = [int(r[arm+"_ns"]) for r in cell]
                assert min(ns) > 0
                assert (root / f"{density}-{limit}-{page}-{arm}-plan.json").is_file()
                print(f"RADAR_R6_READ {density} limit={limit} page={page} arm={arm} n=40 p50={pct(ns,.5):.3f} p95={pct(ns,.95):.3f} p99={pct(ns,.99):.3f} ms")
base = samples("100000-command-baseline")
mixed = samples("100000-command-mixed")
reader = samples("100000-mixed-reader")
assert len(base) == len(mixed) == 9000 and len(reader) >= 100
assert pct(reader,.95) <= 200
degradation = (pct(mixed,.95)/pct(base,.95)-1)*100
assert degradation <= 10
all_base, all_mixed, all_reads = [], [], []
total_overlap = 0
for i, is_mixed in enumerate((False,True,True,False,False,True),1):
    c,r = intervals(i,"command"),intervals(i,"read")
    assert len(c) == 3000
    block = [b-a for a,b in c]
    assert block == samples(f"100000-command-block{i}")
    (all_mixed if is_mixed else all_base).extend(block)
    if is_mixed:
        n = overlap(c,r)
        assert n > 0
        total_overlap += n
        all_reads.extend(b-a for a,b in r)
    else:
        assert not r
assert all_base == base and all_mixed == mixed and all_reads == reader
assert total_overlap >= 100
c,r = intervals(7,"command"),intervals(7,"read")
assert len(c) == 3000
assert [b-a for a,b in c] == samples("backfill-mixed-commands")
assert [b-a for a,b in r] == samples("backfill-mixed-reads")
assert pct(samples("backfill-mixed-reads"),.95) <= 200
b = rows("backfill-batches.csv")
assert [int(x["batch"]) for x in b] == [1,2,3,4]
assert all(int(x["rows"]) == 100 for x in b)
repair = [(int(x["start_ns"]),int(x["end_ns"])) for x in b]
assert all(end > start for start,end in repair)
assert all(a[1] <= z[0] for a,z in zip(repair,repair[1:]))
w,reads = overlap(repair,c),overlap(repair,r)
assert w > 0 and reads > 0
assert props("backfill-overlap.txt") == {"commandOverlap":str(w),"readerOverlap":str(reads)}
assert props("backfill-coverage.txt") == {"missingBefore":"300","completeAfter":"true"}
if args.operational_only:
    # Missing stress evidence is an explicit scope exclusion, never a PASS.
    assert not (root / "indexed-command-baseline-samples.csv").exists()
    assert not (root / "indexed-command-mixed-samples.csv").exists()
    assert not (root / "indexed-mixed-intervals").exists()
    print("RADAR_R6_INDEXED_SATURATION NOT_EXECUTED; manual full qualification required")
else:
    # Independently verify indexed competition too; it is not enough for
    # the Java assertion alone to pass. Preserve the original canonical gate.
    ib, im, ir = (samples(name) for name in ("indexed-command-baseline","indexed-command-mixed","indexed-mixed-reader"))
    assert len(ib) == len(im) == 9000 and len(ir) >= 100
    assert pct(ir,.95) <= 200
    indexed_degradation = (pct(im,.95)/pct(ib,.95)-1)*100
    assert indexed_degradation <= R6_INDEXED_MAX_WRITER_DEGRADATION_PERCENT
    iblocks, imblocks, ireads = [], [], []
    ioverlap = 0
    for i, is_mixed in enumerate((False,True,True,False,False,True),1):
        c = intervals(i,"command","indexed-mixed-intervals/")
        r = intervals(i,"read","indexed-mixed-intervals/")
        assert len(c) == 3000
        block = [b-a for a,b in c]
        assert block == samples(f"indexed-command-block{i}")
        (imblocks if is_mixed else iblocks).extend(block)
        if is_mixed:
            n = overlap(c,r)
            assert n > 0
            ioverlap += n
            ireads.extend(b-a for a,b in r)
        else:
            assert not r
    assert iblocks == ib and imblocks == im and ireads == ir
    assert ioverlap >= 100
    print(f"RADAR_R6_INDEXED_MIXED commands=18000 reader_n={len(ir)} degradation={indexed_degradation:.3f}% reader_p95_ms={pct(ir,.95):.3f}")
for file in ("diagnostics-before.txt","diagnostics-after.txt"):
    assert (root/file).is_file()
print(f"RADAR_R6_MIXED commands=18000 reader_n={len(reader)} degradation={degradation:.3f}% reader_p95_ms={pct(reader,.95):.3f}")
print(f"RADAR_R6 {expected_mode} evidence PASS: 320 paired reads; 18000 canonical sustained commands; 3000 backfill commands" + ("; 18000 indexed sustained commands" if not args.operational_only else "; indexed saturation NOT_EXECUTED"))
