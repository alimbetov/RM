#!/usr/bin/env python3
"""Independent diagnostic reconstruction. Never replaces uncapped R6 gates."""
import csv
import json
import math
from pathlib import Path
import xml.etree.ElementTree as ET

root = Path("target/radar-r6-controlled")
def rows(name):
    with (root / name).open(newline="") as f:
        return list(csv.DictReader(f))
def pct(ns):
    return sorted(ns)[math.ceil(.95*len(ns))-1]/1e6
def spans(data, kind):
    selected = [r for r in data if r["kind"] == kind]
    assert [int(r["sample"]) for r in selected] == list(range(1,len(selected)+1))
    result = [(int(r["startNanos"]),int(r["endNanos"])) for r in selected]
    assert all(a<b for a,b in result)
    assert all(a[1]<=b[0] for a,b in zip(result,result[1:]))
    return result
def overlap(c,r):
    i = n = 0
    for a,b in r:
        while i<len(c) and c[i][1]<=a:
            i+=1
        if i<len(c) and c[i][0]<b:
            n+=1
    return n
def samples(name):
    data=rows(name+"-samples.csv")
    assert [int(r["sample"]) for r in data]==list(range(1,len(data)+1))
    return [int(r["nanos"]) for r in data]

cases=list(ET.parse(root/"TEST-kz.rm.tasks.TaskCalendarPgPerformanceQualificationTest.xml").getroot().iter("testcase"))
assert len(cases)==1 and cases[0].attrib["name"]=="f213HundredThousandTasksWithHistoryAndMixedCommands"
assert not any(cases[0].find(k) is not None for k in ("failure","error","skipped"))
assert "tasks=100000;" in (root/"fixture-100000.txt").read_text()
assert (root/"controlled-parity.txt").read_text()=="complete=true\npageEqual=true\n"
assert "pg_stat_statements" in (root/"profile-config.txt").read_text()
order=("baseline","canonical","indexed","indexed","canonical","baseline")
summary=rows("controlled-blocks.csv")
assert len(summary)==6
commands={k:[] for k in set(order)}
reads={k:[] for k in set(order)}
rate={k:[] for k in ("canonical","indexed")}
overlaps={k:0 for k in rate}
for i,arm in enumerate(order,1):
    row=summary[i-1]
    assert int(row["block"])==i and row["arm"]==arm
    data=rows(f"100000-block{i}-intervals.csv")
    c,r=spans(data,"command"),spans(data,"read")
    assert len(c)==int(row["commands"])==3000
    assert len(r)==int(row["reads"])
    ns=[b-a for a,b in c]
    assert ns==samples(f"controlled-command-block{i}")
    commands[arm].extend(ns)
    assert abs(pct(ns)-float(row["commandP95Ms"]))<1e-7
    profile=json.loads((root/f"block{i}-statements.json").read_text())
    assert isinstance(profile,list) and profile and all(int(x["calls"])>0 for x in profile)
    for suffix in ("before","after"):
        assert (root/f"block{i}-{suffix}.txt").is_file()
    if arm=="baseline":
        assert not r and int(row["overlap"])==0
        continue
    assert len(r)>1
    assert all(b[0]-a[0]>=25_000_000 for a,b in zip(r,r[1:]))
    actual=(len(r)-1)*1e9/(r[-1][0]-r[0][0])
    assert abs(actual-float(row["readStartRate"]))<1e-7
    rate[arm].append(actual)
    n=overlap(c,r)
    assert n==int(row["overlap"]) and n>0
    overlaps[arm]+=n
    ns=[b-a for a,b in r]
    assert ns==samples(f"controlled-read-block{i}")
    reads[arm].extend(ns)
    assert abs(pct(ns)-float(row["readerP95Ms"]))<1e-7
print("RADAR_CONTROLLED baseline p95",pct(commands["baseline"]))
for arm in ("canonical","indexed"):
    assert len(commands[arm])==6000 and overlaps[arm]>=100
    degradation=100*(pct(commands[arm])/pct(commands["baseline"])-1)
    print(f"RADAR_CONTROLLED {arm}: read_rates={rate[arm]}, overlap={overlaps[arm]}, reader_p95_ms={pct(reads[arm]):.6f}, command_p95_ms={pct(commands[arm]):.6f}, degradation={degradation:.6f}%, SLA_10={'PASS' if degradation<=10 else 'FAIL'}")
# Diagnostic comparison is admitted only if the actual rates are comparable.
# Uncapped SLA stays the release gate, not this additional experiment.
assert all(36<=v<=40.001 for rates in rate.values() for v in rates), rate
assert max(v for rates in rate.values() for v in rates)/min(v for rates in rate.values() for v in rates)<=1.05, rate
assert all(pct(reads[k])<=200 for k in rate)
print("RADAR_CONTROLLED comparable read-rate evidence PASS; not uncapped SLA admission")
