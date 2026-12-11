import copy
import unittest
from rm_ci_runner_profile import profile

SHA='a'*40

class RunnerTests(unittest.TestCase):
    def setUp(self):
        self.job=dict(id=11,name='pg-1',head_sha=SHA,run_id=2,run_attempt=1,status='completed',conclusion='success',created_at='2026-12-10T10:00:00Z',started_at='2026-12-10T10:02:00Z',completed_at='2026-12-10T10:12:00Z')
        self.payload=dict(total_count=1,jobs=[self.job])
    def run_profile(self):
        return profile(self.payload,SHA,2,1)
    def test_completed(self):
        p=self.run_profile();self.assertEqual(p['jobs'][0]['creationToStartSeconds'],120);self.assertEqual(p['jobs'][0]['executionSeconds'],600);self.assertTrue(p['allObservedSuccessful']);self.assertEqual(p['admission'],'NOT_ADMITTED')
    def test_in_progress(self):
        self.job.update(status='in_progress',conclusion=None,completed_at=None);p=self.run_profile();self.assertIsNone(p['jobs'][0]['executionSeconds']);self.assertFalse(p['allObservedCompleted'])
    def test_queued(self):
        self.job.update(status='queued',conclusion=None,completed_at=None,started_at=None);self.assertIsNone(self.run_profile()['jobs'][0]['creationToStartSeconds'])
    def test_failed(self):
        self.job['conclusion']='failure';self.assertFalse(self.run_profile()['allObservedSuccessful'])
    def test_wrong_sha(self):
        self.job['head_sha']='b'*40
        with self.assertRaisesRegex(ValueError,'identity mismatch'):self.run_profile()
    def test_wrong_attempt(self):
        self.job['run_attempt']=2
        with self.assertRaisesRegex(ValueError,'identity mismatch'):self.run_profile()
    def test_wrong_run(self):
        self.job['run_id']=3
        with self.assertRaisesRegex(ValueError,'identity mismatch'):self.run_profile()
    def test_duplicate_job(self):
        self.payload['jobs'].append(copy.copy(self.job));self.payload['total_count']=2
        with self.assertRaisesRegex(ValueError,'duplicate'):self.run_profile()
    def test_incomplete_page(self):
        self.payload['total_count']=2
        with self.assertRaisesRegex(ValueError,'incomplete'):self.run_profile()
    def test_reverse_time(self):
        self.job['started_at']='2026-12-10T09:59:59Z'
        with self.assertRaisesRegex(ValueError,'timestamp order'):self.run_profile()
    def test_missing_completion(self):
        self.job['completed_at']=None
        with self.assertRaisesRegex(ValueError,'completion state'):self.run_profile()
    def test_naive_timestamp(self):
        self.job['created_at']='2026-12-10T10:00:00'
        with self.assertRaisesRegex(ValueError,'timezone'):self.run_profile()

if __name__=='__main__':unittest.main()
