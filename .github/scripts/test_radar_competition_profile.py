import csv
import json
import tempfile
import unittest
from pathlib import Path
from radar_competition_profile import percentile,plan_summary,competition,read_samples,analyze,analyze_r6_competition


class ProfileTest(unittest.TestCase):
    def test_nearest_rank(self):
        self.assertEqual(percentile([i*1000000 for i in range(1,101)]),95)
        with self.assertRaises(ValueError):
            percentile([])
    def test_plan_loop_metrics_without_summing(self):
        child={"Node Type":"Index Scan","Actual Rows":3,"Plan Rows":2,
               "Actual Loops":10,"Actual Total Time":.4,"Shared Hit Blocks":17}
        plan={"Node Type":"Nested Loop","Actual Rows":30,"Plan Rows":20,
              "Actual Loops":1,"Actual Total Time":8,"Shared Hit Blocks":21,"Plans":[child]}
        result=plan_summary([{"Plan":plan,"Execution Time":9}])
        self.assertEqual(result["executionMs"],9)
        self.assertEqual(result["root"]["sharedHitBlocks"],21)
        self.assertEqual(result["nodes"][1]["rowsAcrossLoops"],30)
        self.assertEqual(result["nodes"][1]["inclusiveMsAcrossLoops"],4)
    def test_missing_analyze_rejected(self):
        with self.assertRaises(ValueError):
            plan_summary([{"Plan":{"Node Type":"Seq Scan"}}])
    def test_competition_recomputes_gate_and_checks_raw_arms(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp)
            samples={}
            base=[];mixed=[]
            (root/"competition-contract.txt").write_text("commandsPerBlock=1000\nminOverlappingReads=100\n")
            with (root/"100000-lock-sampling.csv").open("w",newline="") as f:
                writer=csv.writer(f)
                writer.writerow(["block","mixed","samples","positive","reads"])
                for i,m in enumerate([False,True,True,False,False,True],1):
                    values=[1200000 if m else 1000000]*1000
                    samples[f"100000-command-block{i}"]=values
                    (mixed if m else base).extend(values)
                    writer.writerow([i,str(m).lower(),1,0,2 if m else 0])
                    with (root/f"100000-block{i}-intervals.csv").open("w",newline="") as intervals:
                        w=csv.writer(intervals);w.writerow(["kind","sample","startNanos","endNanos"])
                        end=0
                        for j,value in enumerate(values,1):
                            w.writerow(["command",j,end,end+value]);end+=value
                        if m:
                            w.writerow(["read",1,0,10000000]);w.writerow(["read",2,10000000,20000000])
            samples.update({"100000-command-baseline":base,"100000-command-mixed":mixed,
                            "100000-mixed-reader":[10000000]*6})
            result=competition(root,samples)
            self.assertAlmostEqual(result["commandDegradationPercent"],20)
            self.assertFalse(result["commandWithinBudget"])
            self.assertTrue(result["readerTailSampleWarning"])
            self.assertEqual(result["overlappingReads"],6)
            self.assertFalse(result["overlapQualified"])
            sha="a"*40
            (root/"runner.txt").write_text("sha="+sha+"\n")
            for name,values in samples.items():
                with (root/(name+"-samples.csv")).open("w",newline="") as out:
                    w=csv.writer(out);w.writerow(["sample","nanos"])
                    w.writerows(enumerate(values,1))
            r6=analyze_r6_competition(root,sha)
            self.assertEqual(r6["diagnosticStatus"],"COMPLETE")
            self.assertAlmostEqual(r6["competition"]["commandDegradationPercent"],20)
            self.assertFalse(r6["competition"]["commandWithinBudget"])
            with self.assertRaisesRegex(ValueError,"SHA mismatch"):
                analyze_r6_competition(root,"b"*40)
            (root/"100000-command-mixed-samples.csv").unlink()
            self.assertEqual(analyze_r6_competition(root,sha)["diagnosticStatus"],"INCOMPLETE")
            samples["100000-command-mixed"]=[1]*3000
            with self.assertRaisesRegex(ValueError,"raw blocks"):
                competition(root,samples)
    def test_nonsequential_sample_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            p=Path(tmp)/"sample.csv"
            p.write_text("sample,nanos\n2,5000\n")
            with self.assertRaises(ValueError):
                read_samples(p)
    def test_incomplete_run_never_becomes_complete(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp)
            (root/"runner.txt").write_text("sha="+"a"*40+"\n")
            result=analyze(root,"a"*40)
            self.assertEqual(result["diagnosticStatus"],"INCOMPLETE")
            self.assertIsNone(result["competition"])
            with self.assertRaisesRegex(ValueError,"SHA mismatch"):
                analyze(root,"b"*40)
    def test_reference_plan_is_paired_without_fabricated_service_samples(self):
        with tempfile.TemporaryDirectory() as tmp:
            root=Path(tmp)
            sha="a"*40
            (root/"runner.txt").write_text("sha="+sha+"\n")
            key="1000-dense-completed-early-limit100-first"
            (root/(key+"-samples.csv")).write_text("sample,nanos\n1,5000000\n")
            def write_plan(name,ms):
                (root/name).write_text(json.dumps([{"Plan":{
                    "Node Type":"Seq Scan","Actual Rows":1,"Plan Rows":1,
                    "Actual Loops":1,"Actual Total Time":ms},"Execution Time":ms}]))
            write_plan(key+"-plan.json",2)
            write_plan(key+"-reference-plan.json",4)
            result=analyze(root,sha)
            self.assertEqual(result["readPlans"][key]["service"]["p95Ms"],5)
            self.assertNotIn("service",result["referencePlans"][key])
            self.assertEqual(result["planComparisons"][key],
                {"primaryExecutionMs":2,"referenceExecutionMs":4})
            self.assertEqual(result["diagnosticStatus"],"INCOMPLETE")
            (root/(key+"-plan.json")).unlink()
            with self.assertRaisesRegex(ValueError,"reference plan without primary evidence"):
                analyze(root,sha)
            (root/(key+"-reference-plan.json")).unlink()
            write_plan("orphan-plan.json",1)
            with self.assertRaisesRegex(ValueError,"plan without samples"):
                analyze(root,sha)
if __name__=="__main__":
    unittest.main()
