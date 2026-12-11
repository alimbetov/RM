import hashlib
import json
from pathlib import Path
import tempfile
import unittest
import zipfile
from xml.sax.saxutils import quoteattr

from rm_ci_perf_parity import compare, NATIVE


class ParityTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.a, self.b = Path(tmp.name) / 'a.zip', Path(tmp.name) / 'b.zip'
        self.sa, self.sb = 'a' * 40, 'b' * 40
        self.da = self.archive(self.a, self.sa)

    def archive(self, path, sha, name='scenario', outcome='passed', seconds='1', native=1, missing=False):
        marker = '' if outcome == 'passed' else '<skipped/>'
        xml = f'<testsuite name="Suite" time="{seconds}"><testcase classname="Suite" name={quoteattr(name)} time="{seconds}">{marker}</testcase></testsuite>'
        files = {'surefire-reports/TEST-Suite.xml': xml.encode()}
        files.update({n: json.dumps({'value': native}).encode() for n in NATIVE})
        if missing:
            del files[NATIVE[0]]
        seal = {'sha': sha, 'testCounts': {'suites': 1, 'executions': 1, 'passed': int(outcome == 'passed'), 'skipped': int(outcome == 'skipped')}, 'files': {n: hashlib.sha256(v).hexdigest() for n, v in files.items()}}
        with zipfile.ZipFile(path, 'w') as z:
            for n, v in files.items(): z.writestr(n, v)
            z.writestr('rm-unified-pg-shadow-manifest.json', json.dumps(seal))
        return hashlib.sha256(path.read_bytes()).hexdigest()

    def check(self, **kw):
        db = self.archive(self.b, self.sb, **kw)
        return compare(self.a, self.da, self.b, db, base_sha=self.sa, candidate_sha=self.sb)

    def test_timing_change_allowed(self):
        r = self.check(seconds='2')
        self.assertEqual(r['parity'], 'PASS')
        self.assertEqual(r['matchedIdentitiesAndOutcomes'], 1)
        self.assertEqual(r['admission'], 'NOT_ADMITTED')

    def test_rename_fails_even_with_same_count(self):
        r = self.check(name='replacement')
        self.assertEqual(r['parity'], 'FAIL')
        self.assertEqual((len(r['removed']), len(r['added'])), (1, 1))

    def test_pass_to_skip_fails(self):
        self.assertEqual(self.check(outcome='skipped')['parity'], 'FAIL')

    def test_native_drift_fails(self):
        self.assertEqual(self.check(native=2)['parity'], 'FAIL')

    def test_missing_native_fails(self):
        self.assertEqual(self.check(missing=True)['parity'], 'FAIL')

    def test_wrong_sha_fails(self):
        db = self.archive(self.b, self.sb)
        with self.assertRaisesRegex(ValueError, 'declared SHA'):
            compare(self.a, self.da, self.b, db, base_sha=self.sa, candidate_sha='c'*40)

    def test_same_sha_fails(self):
        db = self.archive(self.b, self.sa)
        with self.assertRaisesRegex(ValueError, 'distinct SHA'):
            compare(self.a, self.da, self.b, db, base_sha=self.sa, candidate_sha=self.sa)

    def test_wrong_digest_fails(self):
        self.archive(self.b, self.sb)
        with self.assertRaisesRegex(ValueError, 'archive digest'):
            compare(self.a, self.da, self.b, '0'*64, base_sha=self.sa, candidate_sha=self.sb)


if __name__ == '__main__': unittest.main()
