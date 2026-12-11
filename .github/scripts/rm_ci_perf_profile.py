#!/usr/bin/env python3
"""Advisory timings from a locally verified canonical PG archive; never admits evidence."""
import argparse
from collections import Counter
import hashlib
import json
import math
from pathlib import Path
import xml.etree.ElementTree as ET
import zipfile


def profile(archive, digest, *, methods=False):
    data = Path(archive).read_bytes()
    if hashlib.sha256(data).hexdigest() != digest:
        raise ValueError('archive digest mismatch')
    with zipfile.ZipFile(archive) as z:
        names = z.namelist()
        if len(names) != len(set(names)) or z.testzip() is not None:
            raise ValueError('invalid archive inventory or CRC')
        seal_name = 'rm-unified-pg-shadow-manifest.json'
        seal = json.loads(z.read(seal_name))
        files = seal['files']
        if set(names) != set(files) | {seal_name} or seal_name in files:
            raise ValueError('sealed inventory mismatch')
        if any(hashlib.sha256(z.read(n)).hexdigest() != v for n, v in files.items()):
            raise ValueError('sealed file digest mismatch')
        rows = []
        cases = []
        outcomes = Counter()
        for name in names:
            if not (name.startswith('surefire-reports/TEST-') and name.endswith('.xml')):
                continue
            suite = ET.fromstring(z.read(name))
            seconds = float(suite.attrib['time'])
            if suite.tag != 'testsuite' or not math.isfinite(seconds) or seconds < 0:
                raise ValueError('invalid suite timing')
            rows.append({'suite': suite.attrib['name'], 'seconds': seconds})
            if methods:
                for case in suite.findall('testcase'):
                    elapsed = float(case.attrib['time'])
                    if not math.isfinite(elapsed) or elapsed < 0:
                        raise ValueError('invalid method timing')
                    markers = [kind for kind in ('failure', 'error', 'skipped')
                               if case.find(kind) is not None]
                    if len(markers) > 1:
                        raise ValueError('ambiguous method outcome')
                    outcome = markers[0] if markers else 'passed'
                    outcomes[outcome] += 1
                    cases.append({'suite': suite.attrib['name'],
                                  'class': case.attrib['classname'],
                                  'method': case.attrib['name'],
                                  'seconds': elapsed, 'outcome': outcome})
        if (not rows or len({r['suite'] for r in rows}) != len(rows)
                or len(rows) != seal['testCounts']['suites']):
            raise ValueError('suite inventory mismatch')
        rows.sort(key=lambda r: (-r['seconds'], r['suite']))
        result = {'schema': 'RM-CI-PERF-ADVISORY/v1', 'sha': seal['sha'],
                'archiveSha256': digest, 'admission': 'NOT_ADMITTED',
                'reuse': 'FORBIDDEN', 'suiteCount': len(rows),
                'suiteSecondsSum': round(sum(r['seconds'] for r in rows), 3),
                'largestWholeSuiteSeconds': rows[0]['seconds'], 'suites': rows}
        if methods:
            counts = seal['testCounts']
            if (len(cases) != counts['executions'] or outcomes['passed'] != counts['passed']
                    or outcomes['skipped'] != counts['skipped']
                    or outcomes['failure'] or outcomes['error']):
                raise ValueError('method outcome inventory mismatch')
            identities = [(r['class'], r['method']) for r in cases]
            if len(set(identities)) != len(identities):
                raise ValueError('duplicate method identity')
            cases.sort(key=lambda r: (-r['seconds'], r['class'], r['method']))
            result.update(methodCount=len(cases), methodOutcomes=dict(outcomes),
                          methodSecondsSum=round(sum(r['seconds'] for r in cases), 3),
                          methods=cases)
        return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('archive', type=Path)
    parser.add_argument('--sha256', required=True)
    parser.add_argument('--methods', action='store_true', help='include method-level timings')
    args = parser.parse_args()
    print(json.dumps(profile(args.archive, args.sha256, methods=args.methods), indent=2))


if __name__ == '__main__':
    main()
