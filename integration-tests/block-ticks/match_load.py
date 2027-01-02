"""Compare whole-JAR runs under matched outside CPU load on Windows."""
import argparse
import json
import re
import statistics as stats
from pathlib import Path
from analyze import load, delta, pretty, quantile

SPAN = 10
# Choose pairs by unrelated machine activity alone, before examining tick times.
MAX_OUTSIDE_BP = 3500
MAX_DISTANCE_BP = 600
MIN_COVERAGE = .35


def read(path):
    signature, flags, timings, _ = load(path)
    if flags is not None or not signature[3]:
        raise ValueError("Use pinned whole-JAR logs without crossover")
    text = path.read_text(encoding="utf-8", errors="replace")

    def vector(name):
        values = re.findall(r"PROBE_" + name + r" (\[.*\])", text)
        if len(values) != 1:
            raise ValueError(f"Missing or duplicated {name} in {path}")
        row = json.loads(values[0])
        if not all(type(v) is int and v >= 0 for v in row):
            raise ValueError(f"Invalid {name} in {path}")
        return row

    setup = re.findall(r"PROBE_BEGIN mode=bench java=(\S+) chunks=(\d+) cold=(\d+) flow=(true|false) warm=(\d+)", text)
    if len(setup) != 1:
        raise ValueError(f"Missing or duplicated bench parameters in {path}")
    _, chunks, _, flow, warm = setup[0]
    batches, remainder = divmod(int(warm) + signature[2], 100)
    expected = 32 + (batches * int(chunks) * 32 * 32 if flow == "true" else 0)
    if (flow == "true" and remainder) or signature[1] != expected:
        raise ValueError(f"Incomplete item transfer in {path}")
    signature += (setup[0],)

    load_bp = vector("OUTSIDE_BP")
    workers = signature[4]
    counts = signature[7]
    valid = int(re.search(r"valid=(\d+)", signature[0])[1])
    if counts != f"min={valid} max={valid} total={valid * signature[2]}":
        raise ValueError(f"Not all active Create tickers ran exactly once per tick in {path}")
    if len(load_bp) * SPAN != len(timings[0]) or max(load_bp) > 10_000 or min(timings[1]) <= 0:
        raise ValueError(f"Invalid CPU or load measurements in {path}")
    result = []
    if workers:
        totals = re.search(r"PROBE_FACTORIES [^\r\n]*?calls=(\d+) ticks=(\d+)", text)
        if not totals or int(totals[2]) <= 0 or int(totals[1]) * workers != int(totals[2]) * signature[6]:
            raise ValueError(f"Factory call rate changed over the full interval in {path}")
        ticks = vector("FACTORY_TICKS")
        calls = vector("FACTORY_CALLS")
        worker = [vector("FACTORY_" + k) for k in ("NS", "CYCLES")]
        if not all(len(x) == len(load_bp) and min(x) > 0 for x in [ticks, calls] + worker):
            raise ValueError("Incomplete factory workload")
        if any(c * workers != t * signature[6] for c, t in zip(calls, ticks)):
            raise ValueError("Create factory call rate changed")
    for i, cpu in enumerate(load_bp):
        rows = []
        for metric in range(2):
            main = [v / 1e6 for v in timings[metric][i * SPAN:(i + 1) * SPAN]]
            single = worker[metric][i] / (1e6 * ticks[i]) if workers else 0.0
            rows.append((main, single))
        result.append((cpu, rows))
    allocations = []
    if "PROBE_MAIN_ALLOC " in text:
        for key in (["MAIN", "WORKER"] if workers else ["MAIN"]):
            match = re.search(r"PROBE_" + key + r"_ALLOC bytes=(\d+) ticks=(\d+)", text)
            expected_ticks = signature[2] if key == "MAIN" else int(totals[2])
            if not match or int(match[2]) != expected_ticks:
                raise ValueError(f"Missing allocation samples in {path}")
            allocations.append(int(match[1]) / int(match[2]))
        if workers:
            allocations.append(allocations[0] + workers * allocations[1])
    return signature, result, allocations


def summarize(rows, workers):
    result = [stats.mean(row[0] for row in rows) / 100]
    for metric in range(2):
        main = [v for _, r in rows for v in r[metric][0]]
        worker = stats.mean(r[metric][1] for _, r in rows)
        result.extend((stats.mean(main), quantile(main, .95), worker, stats.mean(main) + workers * worker))
    return result


def report(key, baseline, candidate, workers):
    a = summarize(baseline, workers)
    b = summarize(candidate, workers)
    d = [delta(x, y) if x else 0 for x, y in zip(a[1:], b[1:])]
    print(key, "ticks", len(baseline) * SPAN)
    print("old       ", pretty(a))
    print("new       ", pretty(b))
    print("delta %            ", pretty(d))
    return d


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("candidate", type=Path, nargs="+")
    parser.add_argument("--baseline", type=Path, nargs="+", required=True)
    parser.add_argument("--require-lower", choices=("all", "matched"),
                        help="Fail unless both time and cycles per tick fall in the selected group")
    args = parser.parse_args()
    used = args.candidate + args.baseline
    if len(set(p.resolve() for p in used)) != len(used):
        parser.error("Each process may be used only once")
    full_a, full_b, paired_a, paired_b = [], [], [], []
    allocations_a, allocations_b = [], []
    reference = None
    included = 0
    for old, new in zip(args.baseline, args.candidate, strict=True):
        sig_a, a, mem_a = read(old)
        sig_b, b, mem_b = read(new)
        if len(mem_a) != len(mem_b):
            raise ValueError("Allocation tracking must be identical")
        allocations_a.append(mem_a)
        allocations_b.append(mem_b)
        reference = reference or sig_a
        if reference != sig_a or sig_a != sig_b:
            raise ValueError("Different workloads")
        workers = sig_a[4]
        full_a.extend(a)
        full_b.extend(b)
        paired = [(x, y) for x, y in zip(a, b, strict=True)
                  if max(x[0], y[0]) <= MAX_OUTSIDE_BP and abs(x[0] - y[0]) <= MAX_DISTANCE_BP]
        print("columns: outside%, ms(mean p95 worker sum), Mcycles(mean p95 worker sum)")
        print(old.stem, new.stem, f"load-matched windows {len(paired)}/{len(a)}")
        if not paired:
            continue
        left, right = zip(*paired)
        report("matched pair", left, right, workers)
        if len(paired) / len(a) >= MIN_COVERAGE:
            paired_a.extend(left)
            paired_b.extend(right)
            included += 1
        else:
            print("Too few matched windows, excluded from matched aggregate")
    if len(set(map(len, allocations_a))) != 1:
        raise ValueError("Cannot combine processes with different allocation tracking")
    if allocations_a[0]:
        a = list(map(stats.mean, zip(*allocations_a)))
        b = list(map(stats.mean, zip(*allocations_b)))
        print("Allocated bytes per tick, all windows (main, worker, sum)")
        print("old       ", pretty(a))
        print("new       ", pretty(b))
        print("delta %   ", pretty([delta(x, y) if x else 0 for x, y in zip(a, b)]))
    changes = {"all": report("all unfiltered", full_a, full_b, workers)}
    print("load-matched pairs", included, "of", len(args.candidate))
    if paired_a:
        changes["matched"] = report("matched aggregate", paired_a, paired_b, workers)
    if args.require_lower:
        row = changes.get(args.require_lower)
        if row is None:
            raise SystemExit("No process pair met the outside-load criteria")
        # Columns per metric are mean, P95, per-factory mean and normalised sum.
        columns = [0, 2, 3, 4, 6, 7] if workers else [0, 4]
        if not all(row[i] < 0 for i in columns):
            raise SystemExit("Time and CPU cycles did not both fall for every measured group")


if __name__ == "__main__":
    main()
