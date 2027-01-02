"""Replays a known local build of the Sable JNI bridge. No game, saves, or network."""
import argparse, hashlib, json, os, statistics, subprocess
from pathlib import Path

root=Path(__file__).resolve().parent
platform='windows' if os.name=='nt' else 'linux'
main='dev.ryanhcode.sable.physics.impl.rapier.Rapier3D'
parser=argparse.ArgumentParser()
parser.add_argument('run')
parser.add_argument('variants', help='comma-separated library-stem:thread-count pairs')
parser.add_argument('cases')
parser.add_argument('--java',default='java')
parser.add_argument('--ticks',type=int,default=18)
parser.add_argument('--visits',type=int,default=4)
parser.add_argument('--trace',action='store_true')
parser.add_argument('--out',type=Path,default=root.parent/'results')
parser.add_argument('--libs',type=Path,default=root.parent/'out')
args=parser.parse_args()
def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()
variants=args.variants.split(',')
out=args.out/platform/args.run
out.mkdir(parents=True,exist_ok=True)
cases=args.cases.split(',')
assert len(set(cases))==len(cases) and args.ticks>0 and args.visits>0
bench=out/'samples.jsonl'
def run(key,visit):
    version,threads=key.split(':')
    library=(args.libs/(version+('.dll' if os.name=='nt' else '.so'))).resolve(strict=True)
    env=os.environ.copy()
    if threads=='auto':
        env.pop('RAYON_NUM_THREADS',None)
    else:
        env['RAYON_NUM_THREADS']=threads
    digest=sha(library)
    probe=sha(root/'Rapier3D.java')
    cmd=[args.java,'-Xms128m','-Xmx256m','-XX:+UseSerialGC','-cp',str(root),main,str(library),digest,
         str(visit),str(args.ticks),'trace' if args.trace else 'bench',args.cases]
    result=subprocess.run(cmd,cwd=root,env=env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=360)
    data=result.stdout.decode('utf8',errors='replace')
    (out/f'{visit}-{version}-{threads}.log').write_text(data,encoding='utf8')
    if result.returncode:
        print(data[-1000:])
        result.check_returncode()
    assert 'ENGINE '+library.name+' '+digest in data
    samples=[s.split() for s in data.splitlines() if s.startswith('CASE ') and s.split()[2]=='0']
    assert sorted(r[1] for r in samples)==sorted(cases)
    values={}
    for row in samples:
        ts=json.loads(row[8])
        assert len(ts)==args.ticks and min(ts)>0
        values[row[1]]=statistics.median(ts)/1e6
        rec=dict(platform=platform,variant=version,threads=threads,sha=digest,probe=probe,visit=visit,
                 scene=row[1],bodies=int(row[3]),ticks=int(row[4]),events=int(row[5]),wall=int(row[6]),cpu=int(row[7]),
                 ns=ts,state=row[9],collisions=row[10],trace=args.trace)
        log.write(json.dumps(rec)+'\n')
    log.flush()
    print(platform,visit,key,' '.join(f'{c}={values[c]:.3f}' for c in cases),flush=True)
with bench.open('w',encoding='utf-8') as log:
    for visit in range(args.visits):
        order=variants.copy()
        i=(visit//2)%len(order)
        order=order[i:]+order[:i]
        if visit%2:
            order.reverse()
        for key in order:
            run(key,visit)
