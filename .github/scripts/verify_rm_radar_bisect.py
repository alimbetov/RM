#!/usr/bin/env python3
"""Recompute diagnostic pacing, overlap and latency; never admits R6 or activation."""
import csv
import math
import json
from pathlib import Path
import xml.etree.ElementTree as E

root = Path("target/radar-bisect")

def rows(path):
    with path.open(newline="") as f:
        return list(csv.DictReader(f))

def p95(spans):
    ns = sorted(b-a for a,b in spans)
    return ns[math.ceil(.95*len(ns))-1]/1e6 if ns else 0.0

def overlap(commands, reads):
    i = n = 0
    for start,end in reads:
        while i < len(commands) and commands[i][1] <= start:
            i += 1
        if i < len(commands) and commands[i][0] < end:
            n += 1
    return n

cases = list(E.parse("target/radar-bisect-surefire/TEST-kz.rm.tasks.TaskCalendarPgPerformanceQualificationTest.xml").getroot().iter("testcase"))
assert len(cases) == 1 and cases[0].attrib["name"] == "f213HundredThousandTasksWithHistoryAndMixedCommands"
assert not any(cases[0].find(x) is not None for x in ("failure","error","skipped"))
assert "tasks=100000;" in (root/"fixture-100000.txt").read_text()
assert (root/"parity.txt").read_text().strip() == "canonical/indexed=exact; version/event/projection=exact; reconciliation=complete"
summary = rows(root/"blocks.csv")
assert len(summary)==16
expected = [(rate,repeat,arm) for rate in (50,100) for repeat in (1,2)
            for arm in (("baseline","canonical","indexed","iam-only") if repeat==1 else ("iam-only","indexed","canonical","baseline"))]
for i, (row, (rate,repeat,arm)) in enumerate(zip(summary,expected),1):
    assert (int(row["block"]),int(row["rate"]),int(row["repeat"]),row["arm"])==(i,rate,repeat,arm)
    data=rows(root/f"100000-block{i}-intervals.csv")
    spans={}
    for kind in ("command","read"):
        rs=[r for r in data if r["kind"]==kind]
        assert [int(r["sample"]) for r in rs]==list(range(1,len(rs)+1))
        ss=[(int(r["startNanos"]),int(r["endNanos"])) for r in rs]
        assert all(b>a for a,b in ss)
        assert all(a[1]<=b[0] for a,b in zip(ss,ss[1:]))
        spans[kind]=ss
    c,r=spans["command"],spans["read"]
    assert len(c)==int(row["commands"])==1500 and len(r)==int(row["reads"])
    ov=overlap(c,r)
    assert ov==int(row["overlap"])
    assert (not r and ov==0) if arm=="baseline" else ov>=20
    if r:
        assert all(b[0]-a[0]>=1_000_000_000//rate for a,b in zip(r,r[1:]))
    elapsed=c[-1][1]-c[0][0]
    assert elapsed==int(row["elapsed_ns"])
    assert abs(p95(c)-float(row["writer_p95_ms"]))<1e-8
    assert abs(p95(r)-float(row["reader_p95_ms"]))<1e-8
    stats=json.loads((root/f"bisect-block{i}-statements.json").read_text())
    assert stats and all(int(s["calls"])>0 for s in stats)
    wal=sum(float(s["wal_bytes"]) for s in stats)
    assert (root/f"bisect-block{i}-thread-waits.txt").is_file()
    print(f"RADAR_BISECT rate={rate} repeat={repeat} arm={arm} overlap={ov} achieved_overlap_rps={ov*1e9/elapsed:.2f} writer_p95_ms={p95(c):.3f} reader_p95_ms={p95(r):.3f} statement_wal_bytes={wal:.0f}")
print("RADAR_BISECT diagnostic evidence PASS; original R6 SLA remains independent")
