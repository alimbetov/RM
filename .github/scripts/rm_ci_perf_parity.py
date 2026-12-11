#!/usr/bin/env python3
"""Offline comparison of sealed canonical PG archives. Not an admission gate."""
import argparse
from collections import Counter
import json
from pathlib import Path
import zipfile

from rm_ci_perf_profile import profile

NATIVE = (
    'qr07-full-pg/native-openapi/rm-native-v1-reconciliation.json',
    'qr07-full-pg/native-openapi/rm-native-v1-review.json',
    'qr07-full-pg/native-openapi/rm-native-v1-source-candidates.json',
    'qr07-full-pg/native-openapi/rm-native-v1.openapi.json',
    'qr07-full-pg/returns-r19-native.json',
)


def identities(report):
    return Counter((x['suite'], x['class'], x['method'], x['outcome'])
                   for x in report['methods'])


def compare(base, base_digest, candidate, candidate_digest, *, base_sha, candidate_sha):
    a = profile(base, base_digest, methods=True)
    b = profile(candidate, candidate_digest, methods=True)
    if a['sha'] != base_sha or b['sha'] != candidate_sha:
        raise ValueError('declared SHA mismatch')
    if base_sha == candidate_sha:
        raise ValueError('successor comparison requires distinct SHA')
    ai, bi = identities(a), identities(b)
    removed, added = ai - bi, bi - ai
    with zipfile.ZipFile(base) as za, zipfile.ZipFile(candidate) as zb:
        native = {}
        for name in NATIVE:
            try:
                native[name] = json.loads(za.read(name)) == json.loads(zb.read(name))
            except (KeyError, ValueError):
                native[name] = False
    ok = not removed and not added and all(native.values())
    return {'schema': 'RM-CI-PERF-PARITY-ADVISORY/v1', 'admission': 'NOT_ADMITTED',
            'reuse': 'FORBIDDEN', 'baselineSha': a['sha'], 'candidateSha': b['sha'],
            'baselineArchiveSha256': base_digest, 'candidateArchiveSha256': candidate_digest,
            'baselineMethodCount': a['methodCount'], 'candidateMethodCount': b['methodCount'],
            'matchedIdentitiesAndOutcomes': sum((ai & bi).values()),
            'removed': [list(k) + [v] for k, v in sorted(removed.items())],
            'added': [list(k) + [v] for k, v in sorted(added.items())],
            'nativeJsonParity': native, 'parity': 'PASS' if ok else 'FAIL'}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('baseline', type=Path)
    p.add_argument('candidate', type=Path)
    p.add_argument('--baseline-digest', required=True)
    p.add_argument('--candidate-digest', required=True)
    p.add_argument('--baseline-sha', required=True)
    p.add_argument('--candidate-sha', required=True)
    a = p.parse_args()
    result = compare(a.baseline, a.baseline_digest, a.candidate, a.candidate_digest,
                     base_sha=a.baseline_sha, candidate_sha=a.candidate_sha)
    print(json.dumps(result, indent=2))
    return 0 if result['parity'] == 'PASS' else 1


if __name__ == '__main__':
    raise SystemExit(main())
