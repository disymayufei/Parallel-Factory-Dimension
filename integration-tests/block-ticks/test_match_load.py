"""Regression checks for load matching and the opt-in release check."""
from contextlib import redirect_stderr, redirect_stdout
import io
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import match_load


def run_log(main=1200, cycles=4800, worker=800, load=1500):
    windows = 10
    return "\n".join([
        "PROBE_BEGIN mode=bench java=25 chunks=1 cold=0 flow=true warm=100",
        "PROBE_CENSUS tick=130 size=2 valid=2",
        "PROBE_CENSUS tick=240 size=2 valid=2",
        "PROBE_CALLS min=2 max=2 total=200",
        f"PROBE_NS {[main] * 100}",
        f"PROBE_CYCLES {[cycles] * 100}",
        f"PROBE_OUTSIDE_BP {[load] * windows}",
        f"PROBE_FACTORIES workers=2 chunks=1 active=2 calls=200 ticks=200 meanNs={worker} meanCycles={worker * 4}",
        f"PROBE_FACTORY_TICKS {[20] * windows}",
        f"PROBE_FACTORY_CALLS {[20] * windows}",
        f"PROBE_FACTORY_NS {[worker * 20] * windows}",
        f"PROBE_FACTORY_CYCLES {[worker * 80] * windows}",
        "PROBE_MAIN_ALLOC bytes=400 ticks=100",
        "PROBE_WORKER_ALLOC bytes=800 ticks=200",
        "PROBE_PASS ticks=100 moved=2080",
    ])


class MatchLoadTests(unittest.TestCase):
    def compare(self, candidate, group="matched"):
        with TemporaryDirectory() as tmp:
            before, after = Path(tmp) / "a.log", Path(tmp) / "b.log"
            before.write_text(run_log(), encoding="utf8")
            after.write_text(candidate, encoding="utf8")
            argv = ["match_load.py", str(after), "--baseline", str(before), "--require-lower", group]
            with patch.object(sys, "argv", argv), redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
                match_load.main()

    def test_all_costs_lower(self):
        self.compare(run_log(1100, 4600, 500))

    def test_lighter_workers_do_not_mask_a_slower_main_thread(self):
        with self.assertRaisesRegex(SystemExit, "did not both fall"):
            self.compare(run_log(1300, 4900, 100))

    def test_wall_time_alone_is_insufficient(self):
        with self.assertRaisesRegex(SystemExit, "did not both fall"):
            self.compare(run_log(1100, 4800, 500))

    def test_no_matched_samples(self):
        faster = run_log(1100, 4600, 500, load=3100)
        with self.assertRaisesRegex(SystemExit, "No process pair"):
            self.compare(faster)
        self.compare(faster, "all")

    def test_lost_items_or_ticks_and_different_workloads_are_invalid(self):
        for old, new in [("moved=2080", "moved=2079"), ("total=200", "total=199"),
                         ("calls=200", "calls=199"), ("bytes=800 ticks=200", "bytes=800 ticks=199"),
                         ("FACTORY_CALLS [20", "FACTORY_CALLS [19"), ("java=25", "java=21"),
                         ("OUTSIDE_BP [1500", "OUTSIDE_BP [10001")]:
            with self.subTest(field=old), self.assertRaises(ValueError):
                self.compare(run_log(1100, 4600, 500).replace(old, new))


if __name__ == "__main__":
    unittest.main()
