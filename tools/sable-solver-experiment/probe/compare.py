"""Compare paired JNI measurements and validate full per-substep state/event hashes."""
from pathlib import Path
import argparse, math, statistics, json
from collections import defaultdict

def percentile(values, quantile):
    return sorted(values)[math.ceil(len(values)*quantile)-1]

def describe(data):
    values=[ns/1e6 for row in data for ns in row['ns']]
    return {
        'p50':statistics.median(values),
        'p95':percentile(values,.95),
        'mean':statistics.mean(values),
        'samples':len(values),
        'process_ms':sum(row['cpu'] for row in data)/1e6/len(values)
    }

p=argparse.ArgumentParser()
p.add_argument('path',type=Path,nargs='+')
p.add_argument('--json',type=Path)
args=p.parse_args()
summary=[]
failed=False
for source in args.path:
    rows=defaultdict(lambda:defaultdict(list))
    info=set()
    for line in source.read_text().splitlines():
        entry=json.loads(line)
        assert len(entry['ns'])==entry['ticks']
        info.add((entry['platform'],entry['trace'],entry['probe']))
        key=entry['variant']+':'+entry['threads']
        rows[entry['scene']][key].append(entry)
    assert len(info)==1
    platform,trace,probe=info.pop()
    keys=list(next(iter(rows.values())))
    print(platform,source.parent.name,'trace' if trace else 'p50/p95 (ms per simulated tick)',*keys)
    for case,variants in rows.items():
        assert list(variants)==keys
        settings={(r['visit'],r['ticks']) for r in variants[keys[0]]}
        assert all({(r['visit'],r['ticks']) for r in items}==settings for items in variants.values())
        states={(r['state'],r['collisions'],r['events'],r['bodies']) for items in variants.values() for r in items}
        if len(states)!=1:
            failed=True
        record={'scene':case,'platform':platform,'trace':trace,'probe':probe,
                'matched':len(states)==1,'run':source.parent.name}
        if trace:
            record['steps']=sum((r['ticks']+6)*2 for r in variants[keys[0]])
            print(case,record['steps'],'identical' if record['matched'] else 'DIFFERENCE')
        else:
            record['stats']={key:describe(items) for key,items in variants.items()}
            print(case,*['%.3f/%.3f'%(s['p50'],s['p95']) for s in record['stats'].values()],
                  'identical' if record['matched'] else 'DIFFERENCE')
        summary.append(record)
if args.json:
    args.json.write_text(json.dumps(summary,indent=2)+'\n')
if failed:
    raise SystemExit('State, collision or count difference found')
