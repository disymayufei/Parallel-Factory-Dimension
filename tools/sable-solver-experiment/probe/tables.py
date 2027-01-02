"""Re-create the compact tables from archived JSON. Read-only, no native libraries."""
from collections import defaultdict
from pathlib import Path
import json
import math
import statistics
import argparse

p=argparse.ArgumentParser()
p.add_argument("evidence",type=Path)
a=p.parse_args()
names={
    "air64":"64 艘悬空",
    "ground64":"64 艘接地",
    "deck64":"64 × 2",
    "deck32":"32 × 16",
    "deck1heavy":"1 × 128",
    "deck4heavy":"4 × 128",
    "deck8heavy":"8 × 128",
    "deck16heavy":"16 × 128",
}

def read(path):
    for line in path.read_text(encoding="utf8").splitlines():
        yield json.loads(line)

def show(samples):
    p50=statistics.median(samples)/1e6
    p95=sorted(samples)[math.ceil(.95*len(samples))-1]/1e6
    return f"{p50:.2f} / {p95:.2f}"

def main(run,keys):
    times=defaultdict(lambda: defaultdict(dict))
    identities=defaultdict(set)
    for row in read(run):
        assert not row["trace"] and row["ticks"]==len(row["ns"])==18
        key=row["variant"]+":"+row["threads"]
        name=row["scene"]
        identities[name].add((row['state'],row['collisions'],row['bodies'],row['events']))
        assert key in keys and row["visit"] not in times[name][key]
        times[name][key][row["visit"]]=row["ns"]
    assert times and set(times)<=set(names)
    for name,label in names.items():
        if name not in times:
            continue
        assert len(identities[name])==1
        sets=[times[name][key] for key in keys]
        assert all(set(s)==set(range(4)) for s in sets)
        ns=[[n for group in s.values() for n in group] for s in sets]
        gain=statistics.median(ns[0])/statistics.median(ns[-1])
        faster=sum(statistics.median(sets[0][i])>statistics.median(sets[-1][i]) for i in range(4))
        print("|",label,"|"," | ".join(map(show,ns)),f"| {gain:.2f}× | {faster}/4 |")

print("# 同一物理世界内的求解器实验")
print("\n表中耗时为每个模拟游戏刻的 P50 / P95，单位毫秒。场景中的乘号表示甲板数 × 每块甲板上的独立散件数。")
print("倍率按 P50 计算。最后一列统计实验版或指定配置在四轮对照中位数胜出的次数。求解阶段一表另列启用并行分组的采样数。")
print("每个模拟游戏刻调用两次原生步进。计时库仅记录每个采样中第一步的分组标记。\n")
print("## 求解阶段的分组对照")
solver=defaultdict(lambda:defaultdict(list))
plans=defaultdict(int)
for entry in read(a.evidence/'linux/v4-meter/solver.jsonl'):
    solver[entry["scene"]][entry["mode"]].append(entry["ns"])
    if entry['plan']:
        assert entry['mode']==2
        plans[entry["scene"]]+=1
print("\n| 场景 | 原路径 A | 仅重排 B | 完整 C | B / C | 并行分组命中 |")
print("|---|---:|---:|---:|---:|---:|")
for name,label in names.items():
    if name not in solver:
        continue
    ns=[solver[name][i] for i in range(3)]
    assert all(len(row)==40 for row in ns)
    ratio=statistics.median(ns[1])/statistics.median(ns[2])
    print("|",label,"|"," | ".join(map(show,ns)),f"| {ratio:.2f}× | {plans[name]}/40 |")
for platform in ["linux","windows"]:
    title="Linux（WSL2）" if platform=="linux" else "Windows"
    print(f"\n## {title} 的完整物理步\n")
    print("| 场景 | 发布 4 | 原码重编 4 | 实验 1 | 实验 4 | 发布 / 实验 4 | 实验更快 |")
    print("|---|---:|---:|---:|---:|---:|---:|")
    main(a.evidence/platform/"v4-ab/samples.jsonl",["release:4","baseline:4","v4:1","v4:4"])
    auto=a.evidence/platform/"v4-release/samples.jsonl"
    if auto.is_file():
        print(f"\n### {title} 沿用默认线程池\n")
        print("| 场景 | 发布 | 实验 | 发布 / 实验 | 实验更快 |")
        print("|---|---:|---:|---:|---:|")
        main(auto,["release:auto","v4:auto"])
    scale=a.evidence/platform/"v4-scale/samples.jsonl"
    if scale.is_file():
        print(f"\n### {title} 实验版的线程数对照\n")
        print("| 场景 | 1 线程 | 2 线程 | 4 线程 | 8 线程 | 1 / 8 线程 | 8 线程快于 1 线程 |")
        print("|---|---:|---:|---:|---:|---:|---:|")
        main(scale,["v4:1","v4:2","v4:4","v4:8"])
