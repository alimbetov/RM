import hashlib
import json
from pathlib import Path
import tempfile
import unittest
import zipfile

from rm_ci_perf_profile import profile


class ProfileTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.path = Path(self.tmp.name) / 'sample.zip'

    def archive(self, seconds='3.5', tamper=False, count=1):
        name = 'surefire-reports/TEST-example.xml'
        raw = f'<testsuite name="example" time="{seconds}"/>'.encode()
        seal = {'sha': 'a' * 40, 'testCounts': {'suites': count},
                'files': {name: hashlib.sha256(raw).hexdigest()}}
        with zipfile.ZipFile(self.path, 'w') as z:
            z.writestr(name, raw + (b' ' if tamper else b''))
            z.writestr('rm-unified-pg-shadow-manifest.json', json.dumps(seal))
        return hashlib.sha256(self.path.read_bytes()).hexdigest()

    def test_valid_advisory(self):
        result = profile(self.path, self.archive())
        self.assertEqual(result['suiteCount'], 1)
        self.assertEqual(result['largestWholeSuiteSeconds'], 3.5)
        self.assertEqual(result['admission'], 'NOT_ADMITTED')

    def test_wrong_archive_digest(self):
        self.archive()
        with self.assertRaisesRegex(ValueError, 'archive digest'):
            profile(self.path, '0' * 64)

    def test_tampered_sealed_member(self):
        with self.assertRaisesRegex(ValueError, 'sealed file digest'):
            profile(self.path, self.archive(tamper=True))

    def test_nonfinite_timing(self):
        with self.assertRaisesRegex(ValueError, 'invalid suite timing'):
            profile(self.path, self.archive(seconds='NaN'))

    def test_missing_suite(self):
        with self.assertRaisesRegex(ValueError, 'suite inventory'):
            profile(self.path, self.archive(count=2))


if __name__ == '__main__':
    unittest.main()
