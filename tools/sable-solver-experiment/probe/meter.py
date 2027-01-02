"""Pair the instrumented solver samples. No total JNI times are used here."""
from collections import defaultdict
import argparse,json,statistics
from pathlib import Path

p=argparse.ArgumentParser()
p.add_argument("run",type=Path)
args=p.parse_args()
records=defaultdict(lambda: defaultdict(list))
samples=[]
for log in sorted(args.run.glob("*.log")):
    rows=[]
    for s in log.read_text(encoding="utf8").splitlines():
        if s.startswith("METER "):
            _,variant,ns,workers,chunks,enabled,substeps,active=s.split()
            assert int(substeps)==18
            rows.append((int(variant),int(ns),int(workers),int(chunks),enabled=="true",int(active)))
        if not s.startswith("CASE "):
            continue
        _,case,round_,bodies,ticks,*rest=s.split()
        ticks=int(ticks)
        if int(round_)==0:
            assert len(rows)==2*(ticks+6), (case,len(rows))
            assert ticks%6==0
            rows=rows[12:]
            for i in range(0,len(rows),2):
                a,b=rows[i:i+2]
                assert a[0]==b[0] and a[0] in (0,1,2)
                assert a[5]==b[5]==int(bodies)
                t=a[1]+b[1]
                records[case][a[0]].append([t/1e6,a[2],a[3],int(a[4])])
                samples.append(dict(log=log.name,scene=case,tick=i//2,mode=a[0],ns=t,workers=a[2],chunks=a[3],plan=a[4]))
        rows=[]
    assert not rows
assert records
print("scene count  legacy / pack-only / full   [ms,workers,chunks,enabled]")
for case,variants in sorted(records.items()):
    assert set(variants)=={0,1,2}
    assert len({len(rows) for rows in variants.values()})==1
    def val(i):
        t,w,c,e=zip(*variants[i])
        return f"{statistics.median(t):.3f},{statistics.median(w):g},{statistics.median(c):g},{sum(e)}"
    print(case,len(variants[0]),*[val(i) for i in (0,1,2)])
(args.run/'solver.jsonl').write_text(''.join(json.dumps(r)+'\n' for r in samples))
