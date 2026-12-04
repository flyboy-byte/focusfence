import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
import zipfile

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "tools" / "analyze_logs.py"


class DetectionScorecardTest(unittest.TestCase):
    def run_export(self, activity, diag, *args):
        with tempfile.TemporaryDirectory() as folder:
            export = Path(folder) / "private-export.zip"
            with zipfile.ZipFile(export, "w") as zip_file:
                for name, rows in (("activity", activity), ("diag", diag)):
                    zip_file.writestr(name + ".jsonl", "\n".join(map(json.dumps, rows)))
                zip_file.writestr("meta.json", '{"note":"private-metadata"}')
            run = subprocess.run(
                [sys.executable, str(SCRIPT), str(export), "--detection-scorecard", *args],
                check=True, capture_output=True, text=True,
            )
        self.assertNotIn("private-", run.stdout)
        return json.loads(run.stdout)

    def test_counters_exclude_boundary_windows_and_reports_do_not_emit_identifiers(self):
        activity = [
            {"type": "shot", "t": 1200, "cap_t": 1190, "pkg": "private-app", "flagged": True,
             "score": .8, "ver_ms": 22, "win": "private-title"},
            {"type": "shot", "t": 1300, "cap_t": 1290, "pkg": "private-app", "flagged": True,
             "same_scene": True, "ver_ms": 60},
            {"type": "shot", "t": 1400, "score": .8, "same": True},
            {"type": "rev", "t": 1500, "shot_t": 1190, "pkg": "private-app", "verdict": "ok"},
            {"type": "rev", "t": 1600, "shot_t": 1190, "pkg": "private-app", "verdict": "wrong"},
            {"type": "rev", "t": 1700, "shot_t": 1190, "pkg": "private-other-app", "verdict": "ok"},
            {"type": "shot", "t": 3000, "flagged": True},
        ]
        diag = [
            {"type": "perf", "t": 1250, "win": 500, "shot_req": 9},
            {"type": "perf", "t": 2000, "win": 750, "shot_req": 4, "shot_auto_queued": 1},
            {"type": "perf", "t": 3000, "win": 1000, "shot_req": 8},
            {"type": "perf", "t": 3200, "win": 500, "shot_req": 7},
            {"type": "perf", "t": 4000, "win": 1000, "shot_req": 10},
        ]
        result = self.run_export(activity, diag, "--since", "1970-01-01T00:00:01Z",
                                 "--until", "1970-01-01T00:00:03Z")
        self.assertEqual(result["new_flag_records"], 1)
        self.assertEqual(result["continued_flag_records"], 1)
        self.assertEqual(result["scored_capture_records"], 1)
        self.assertEqual(result["unchanged_capture_records"], 1)
        self.assertEqual(result["owner_reviews"], {"matched_wrong": 1, "matched_ok": 0, "unmatched_or_ambiguous": 1})
        self.assertEqual(result["verification_wall_ms"], {"samples": 2, "p50": 22, "p95": 60})
        self.assertEqual(result["diagnostic_windows"]["included"], 2)
        self.assertEqual(result["diagnostic_windows"]["crossing_cutoff"], 2)
        self.assertEqual(result["diagnostic_windows"]["counters"]["shot_req"], 12)

    def test_missing_observations_are_explicit(self):
        result = self.run_export([], [])
        self.assertEqual(result["capture_records"], 0)
        self.assertIsNone(result["verification_wall_ms"]["p95"])
        self.assertIsNone(result["diagnostic_windows"]["counters"])


if __name__ == "__main__":
    unittest.main()
