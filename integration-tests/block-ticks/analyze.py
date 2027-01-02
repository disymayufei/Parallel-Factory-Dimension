"""Summarise disposable tick-probe logs. Python 3.10+, no dependencies."""

import argparse
import json
import random
import re
import statistics
from pathlib import Path


def load(path):
    lines = path.read_text(encoding="utf-8", errors="replace").splitlines()
    if any("PROBE_FAIL" in line or "thread/FATAL" in line for line in lines):
        raise ValueError(f"Failed run: {path}")

    def field(key):
        prefix = f"PROBE_{key} "
        matches = [line.split(prefix, 1)[1] for line in lines if prefix in line]
        if len(matches) != 1:
            raise ValueError(f"Expected one {key} marker in {path}")
        return matches[0]

    result = field("PASS")
    moved = int(re.search(r"moved=(\d+)", result)[1])
    size = int(re.search(r"ticks=(\d+)", result)[1])
    counts = [line.split(" size=", 1)[1] for line in lines if "PROBE_CENSUS " in line]
    if len(counts) != 2 or counts[0] != counts[1]:
        raise ValueError(f"Changes in ticker population: {path}")
    flags = field("FLAGS") if any("PROBE_FLAGS " in line for line in lines) else None
    timings = [json.loads(field(key)) for key in ("NS", "CYCLES")]
    if min(timings[0]) <= 0 or any(len(row) != size for row in timings):
        raise ValueError(f"Missing or incomplete measurements in {path}")
    if flags is not None:
        if not any("PROBE_SWITCH" in line for line in lines):
            raise ValueError(f"Backing stores not verified: {path}")
        valid = {"0"*10 + "1"*20 + "0"*10, "1"*10 + "0"*20 + "1"*10}
        if len(flags) != size or size % 40 or any(flags[i:i+40] not in valid for i in range(0, size, 40)):
            raise ValueError(f"Unbalanced switch schedule: {path}")
    workers = chunks = active = 0
    factories = []
    if any("PROBE_FACTORIES " in line for line in lines):
        summary = dict(pair.split("=") for pair in field("FACTORIES").split())
        workers, chunks, active = (int(summary[k]) for k in ("workers", "chunks", "active"))
        if flags is None:
            factories = [[float(summary[k])] for k in ("meanNs", "meanCycles")]
        else:
            ticks = json.loads(field("FACTORY_TICKS"))
            if len(ticks) != size // 10 or min(ticks) <= 0:
                raise ValueError(f"Empty factory interval: {path}")
            for key in ("FACTORY_NS", "FACTORY_CYCLES"):
                totals = json.loads(field(key))
                factories.append([cost / n for cost, n in zip(totals, ticks, strict=True)])
    calls = field("CALLS") if any("PROBE_CALLS " in line for line in lines) else None
    if calls:
        print(path.name, "overworld Create calls", calls)
    if workers and "calls" in summary:
        rate = int(summary["calls"]) / int(summary["ticks"])
        print(path.name, f"Create calls/factory tick {rate:.2f}")
        if flags:
            actual = json.loads(field("FACTORY_CALLS"))
            for flag, name in zip("01", ("shared", "isolated")):
                indices = [j for j in range(len(ticks)) if flags[j * 10] == flag]
                n = sum(ticks[j] for j in indices)
                print(f"{name}: {n} factory ticks, {sum(actual[j] for j in indices) / n:.2f} calls/tick")
    signature = (counts[0], moved, size, any(timings[1]), workers, chunks, active, calls)
    return signature, flags, timings, factories


def quantile(values, q):
    return sorted(values)[int(len(values) * q)]


def describe(values):
    return [statistics.mean(values), statistics.median(values),
            quantile(values, 0.95), quantile(values, 0.99)]


def delta(a, b):
    return 100 * (b / a - 1)


def pretty(row):
    return " ".join(f"{value:8.3f}" for value in row)


def summarize(groups, paired, means_only=False):
    before = [x for a, _ in groups for x in a]
    after = [x for _, b in groups for x in b]
    a, b = describe(before), describe(after)
    if means_only:
        a, b = a[:1], b[:1]
        print(" " * 14 + "mean")
    else:
        print(" " * 14 + "mean   median      p95      p99")
    print("baseline ", pretty(a), f" n={len(before)}")
    print("candidate", pretty(b), f" n={len(after)}")
    print("delta %  ", pretty([delta(x, y) for x, y in zip(a, b)]))
    if paired:
        # Preserve temporal clustering within each 40-tick block. This interval
        # describes the sampled workload, not differences between machines.
        means = [(statistics.mean(x), statistics.mean(y)) for x, y in groups]
        rng = random.Random(25)
        boots = []
        for _ in range(5000):
            sample = rng.choices(means, k=len(means))
            boots.append(delta(*map(sum, zip(*sample))))
        print("paired mean change, bootstrap 95% interval (%)",
              pretty([quantile(boots, p) for p in (0.025, 0.975)]),
              f"  faster blocks={sum(x > y for x, y in means)}/{len(means)}")
    else:
        print("mean change by process pair (%)", pretty([delta(statistics.mean(x), statistics.mean(y))
                                                         for x, y in groups]))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("logs", nargs="+", type=Path, help="paired logs, or candidates in pair order")
    parser.add_argument("--baseline", nargs="+", type=Path, help="one original log per candidate")
    args = parser.parse_args()
    candidates = list(map(load, args.logs))
    baselines = list(map(load, args.baseline or []))
    if len({r[0] for r in candidates + baselines}) != 1:
        parser.error("Compare the same scene, transfer volume, sample size and cycle counter")
    if baselines and len(candidates) != len(baselines):
        parser.error("Use one baseline for each candidate")
    if any((r[1] is None) != bool(baselines) for r in candidates + baselines):
        parser.error("Use --baseline only with separate runs, never mixed with crossover logs")
    counts, moved, size, cpu, workers, chunks, active, _ = candidates[0][0]
    print("size=" + counts.split(" types=")[0], "moved=", moved)
    if workers:
        print(f"{workers} factories x {chunks} chunks, {active} active factory tickers")
    for metric, label in enumerate(("ms/tick", "million CPU cycles/tick")):
        if metric == 1 and not cpu:
            break
        groups, factory_groups, combined = [], [], []
        for idx, (_, flags, timings, factories) in enumerate(candidates):
            values = [v / 1e6 for v in timings[metric]]
            if flags is None:
                groups.append(([v / 1e6 for v in baselines[idx][2][metric]], values))
                if workers:
                    x = baselines[idx][3][metric][0] / 1e6
                    y = factories[metric][0] / 1e6
                    factory_groups.append(([x], [y]))
                    combined.append(([statistics.mean(groups[-1][0]) + workers * x],
                                     [statistics.mean(values) + workers * y]))
            else:
                for i in range(0, size, 40):
                    block = list(zip(flags[i:i+40], values[i:i+40]))
                    groups.append([[v for flag, v in block if flag == k] for k in "01"])
                    if workers:
                        indices = range(i // 10, i // 10 + 4)
                        costs = [[factories[metric][j] / 1e6 for j in indices if flags[j * 10] == k]
                                 for k in "01"]
                        factory_groups.append(costs)
                        combined.append([[statistics.mean(g) + workers * statistics.mean(c)]
                                         for g, c in zip(groups[-1], costs)])
        print("overworld", label)
        summarize(groups, not baselines)
        if workers:
            print("per factory", label)
            summarize(factory_groups, not baselines, True)
            print(f"normalised sum, 1 overworld + {workers} factory ticks", label)
            summarize(combined, not baselines, True)


if __name__ == "__main__":
    main()
