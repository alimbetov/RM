#!/usr/bin/env python3
"""Advisory timings from a locally verified canonical PG archive; never admits evidence."""
import argparse
import hashlib
import json
import math
from pathlib import Path
import xml.etree.ElementTree as ET
import zipfile


def profile(archive, digest):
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
        for name in names:
            if not (name.startswith('surefire-reports/TEST-') and name.endswith('.xml')):
                continue
            suite = ET.fromstring(z.read(name))
            seconds = float(suite.attrib['time'])
            if suite.tag != 'testsuite' or not math.isfinite(seconds) or seconds < 0:
                raise ValueError('invalid suite timing')
            rows.append({'suite': suite.attrib['name'], 'seconds': seconds})
        if (not rows or len({r['suite'] for r in rows}) != len(rows)
                or len(rows) != seal['testCounts']['suites']):
            raise ValueError('suite inventory mismatch')
        rows.sort(key=lambda r: (-r['seconds'], r['suite']))
        return {'schema': 'RM-CI-PERF-ADVISORY/v1', 'sha': seal['sha'],
                'archiveSha256': digest, 'admission': 'NOT_ADMITTED',
                'reuse': 'FORBIDDEN', 'suiteCount': len(rows),
                'suiteSecondsSum': round(sum(r['seconds'] for r in rows), 3),
                'largestWholeSuiteSeconds': rows[0]['seconds'], 'suites': rows}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('archive', type=Path)
    parser.add_argument('--sha256', required=True)
    args = parser.parse_args()
    print(json.dumps(profile(args.archive, args.sha256), indent=2))


if __name__ == '__main__':
    main()
