"""Fail closed when either explicit foundation invocation lacks complete evidence."""
import json
import os
from pathlib import Path
import xml.etree.ElementTree as ET

EXPECTED = {
    "clockAdvancesAndSharesZoneView", "ordersByTimeThenInsertion",
    "sameSeedProducesSameReplay", "rejectsPastEvents",
    "boundedRunPreservesPendingWork", "recordsFailureAndStops",
    "futureEventsRemainPending", "replayDetectsMismatch",
    "rejectsNegativeDurationAndInvalidBudget", "nestedEventsRetainStableOrdering",
    "failureTraceIsReproducible", "replayAcrossMultipleSeeds",
}
CLASS = "kz.rm.simulation.qualification.SimulationFoundationTest"

def main():
    passes = []
    for number in (1, 2):
        path = Path(f"rm-sim-evidence/pass-{number}/TEST-{CLASS}.xml")
        root = ET.parse(path).getroot()
        cases = root.findall("testcase")
        names = [case.get("name") for case in cases]
        if (root.tag != "testsuite" or root.get("name") != CLASS
                or int(root.attrib["tests"]) != len(EXPECTED)
                or any(int(root.attrib[key]) != 0 for key in ("failures", "errors", "skipped"))
                or len(names) != len(EXPECTED) or set(names) != EXPECTED
                or any(case.get("classname") != CLASS or any(case.find(tag) is not None
                       for tag in ("failure", "error", "skipped")) for case in cases)):
            raise SystemExit(f"Incomplete or unsuccessful simulation evidence: {path}")
        passes.append({"pass": number, "tests": len(names), "methods": sorted(names)})
    result = {"sha": os.environ["GITHUB_SHA"], "run_id": os.environ["GITHUB_RUN_ID"],
              "run_attempt": os.environ["GITHUB_RUN_ATTEMPT"], "passes": passes, "status": "PASS"}
    Path("rm-sim-evidence/qualification.json").write_text(json.dumps(result, indent=2) + "\n")
    print(json.dumps(result))

if __name__ == "__main__":
    main()
