"""Run in a dedicated Python process. The parent enforces a hard JVM timeout."""
from pathlib import Path
import hashlib, json, os, re, subprocess, sys

work = Path(sys.argv[1]).resolve(strict=True)
platform = 'win' if os.name == 'nt' else 'linux'
suffix = '.dll' if platform == 'win' else '.so'
group = sys.argv[2]
java = sys.argv[3] if len(sys.argv)>3 else 'java'
class_name = 'dev.ryanhcode.sable.physics.impl.rapier.Rapier3D'
candidate = os.environ.get('PFD_AUDIT_CANDIDATE', 'v5')
if candidate not in ('v4', 'v5'):
    raise ValueError('Expected v4 (solver-test.1) or v5 (solver-test.2)')
hashes = {
    'v5.dll':'3cd45ccd590085c38c9e578bc5aebd6da5ed7449026d37062bd9c26dff2cfa3e',
    'v5.so':'983cae7c2adbbb465b0a1427b95944edb9ae017c5e25da99abc5ce73967c7e1f',
    'v4.dll':'6b36784d3b854d373695d9dd119080a836f19754c375895bd019d58395cef286',
    'v4.so':'b84b2045d1515c403fc775ed2bbd020dfc2c04a10de033a8f568adfc69a9ada7',
    'release.dll':'c2ca283129af8ecd35e21f2a4f6bff71a2f7cabf4ce50ca2fdc193017af43aa9',
    'release.so':'0f78d3fe97e2fb88376a3eab4fa749293428b3cdd885cc7fbd4ce05e9207005a'
}
groups = {
    'read':('ground4,ground16,ground64,ground128',14),
    'edit':('ground4,ground16,ground64,ground128',14),
    'regular':('air64,ground16,ground64,deck8,deck64,deck4heavy,deck16,deck32',24),
    'edge':('deckMeet,deckMeetHeavy,deckLinked,deckUneven,deckRemove,deckDrop,wake,ground1',76),
    'size':('deck1,deck4,deck1heavy,deck2heavy,deck8heavy,deck16heavy,ground128,air1',20)
}
scene_list,ticks = groups[group]
scenes=scene_list.split(',')
base = {}
summary = []
configs = [('release',4,1,1), (candidate,4,1,1), (candidate,1,4,1), (candidate,3,4,2),
           (candidate,4,4,3), (candidate,7,4,2), (candidate,8,8,2)]
if group == 'edge':
    configs = [(engine,threads,callers,min(rounds,2)) for engine,threads,callers,rounds in configs]
callback = group in ('read','edit')
if callback:
    configs = [('release',4,1,1), (candidate,4,1,1), (candidate,3,4,2), (candidate,4,4,2), (candidate,7,4,2)]
result = work/'results'/f'{group}-{platform}.json'
for engine,threads,callers,rounds in configs:
    name=engine+suffix
    lib=work.parent/'out'/name
    assert hashlib.sha256(lib.read_bytes()).hexdigest()==hashes[name]
    label=f'{group}-{platform}-{engine}-r{threads}-j{callers}'
    log=work/'logs'/(label+'.log')
    env=dict(os.environ, RAYON_NUM_THREADS=str(threads), PFD_SOLVER_TRACE='1')
    classes=(work/'callback' if callback else work)/'classes'
    cmd=[java,'-Xcheck:jni','-Daudit.edit='+str(group=='edit').lower(),'-Xms64m','-Xmx768m','-cp',str(classes),class_name,
         str(lib),hashes[name],str(callers),str(ticks),str(rounds),scene_list]
    err=log.with_suffix('.stderr')
    with log.open('wb') as capture, err.open('wb') as errors:
        rc=subprocess.run(cmd,env=env,cwd=work,stdout=capture,stderr=errors,timeout=320).returncode
    lines=log.read_text(encoding='utf8',errors='replace').splitlines()
    lines += err.read_text(encoding='utf8',errors='replace').splitlines()
    if rc or not any(line.startswith('COMPLETED ') for line in lines):
        raise RuntimeError((label,rc,lines[-3:]))
    samples={}
    diff=[]
    for line in lines:
        if line.startswith('CASE '):
            _,scene,iteration,n,t,events,elapsed,cpu,pairs,state,event=line.split()
            assert scene in scenes and int(t)==ticks and int(iteration) in range(rounds)
            key=scene+'-'+iteration
            assert key not in samples
            samples[key]=[int(n),int(events),state,event]
            if engine=='release':
                base[scene]=samples[key]
            if samples[key]!=base[scene]:
                diff.append([key,[k for k,x,y in zip(['bodies','count','state','events'],samples[key],base[scene]) if x!=y]])
    assert len(samples)==len(scenes)*rounds
    plans=[line for line in lines if 'parallel contact plan active' in line]
    contacts = [tuple(map(int,m.groups())) for line in lines
                if (m:=re.fullmatch(r'CONTACT \w+ calls=(\d+) edits=(\d+)',line))]
    assert len(contacts)==(len(samples) if callback else 0)
    warnings=[line for line in lines if re.search(r'WARNING|Exception|panicked|FATAL',line)]
    summary.append(dict(job=label,sha=hashes[name],rounds=rounds,threads=threads,callers=callers,
                        substeps=len(samples)*2*(ticks+6),samples=samples,delta=diff,
                        trace=plans,warning_count=len(warnings),first_warning=warnings[:1],
                        callbacks=sum(p[0] for p in contacts), edits=sum(p[1] for p in contacts)))
    result.write_text(json.dumps(summary,indent=2)+'\n',encoding='utf8')
    print(label,'cases',len(samples),'diff',len(diff),'warnings',len(warnings),'plan',len(plans),flush=True)
