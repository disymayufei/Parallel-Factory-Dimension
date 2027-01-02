"""Overapproximate tick callbacks, retain the shortest static witness for inspection."""
from pathlib import Path
from collections import defaultdict, deque
import sys, re, json
out = Path(sys.argv[1])
def rows(name):
    with (out/(name+'.tsv')).open(encoding='utf8') as f:
        for line in f:
            yield line.rstrip('\r\n').split('\t')
inventory = json.loads((out/'inventory.json').read_text(encoding='utf8'))
classes = defaultdict(set)
for i,c,*_ in rows('classes'):
    classes[c].add(i)
graph = defaultdict(list)
for i,src,*targets in rows('calls'):
    if src.endswith('.<clinit>'): continue
    for t in targets:
        jars = classes.get(t.rsplit('.',1)[0],())
        if jars:
            for j in ([i] if i in jars else jars):
                if i==j or inventory['artifacts'][int(i)]['kind']==inventory['artifacts'][int(j)]['kind']:
                    graph[i,src].append((j,t))
def excluded(s):
    return re.search(r'(?i)(/client/|/render/|/renderers/|/gui/|/datagen/|/data(gen|generator)/|/jei/|/screens/|\.register|\.onRegister|\.gatherData|\.init$|\.commonSetup|\.onCommonSetup|\.setup$|\.onInitialize|\.onClient|\.clientTick|\.render)',s)
prev = {(i,s):None for i,s,kind in rows('roots') if kind=='possible' and not excluded(s)}
queue = deque(prev)
while queue:
    v = queue.popleft()
    for w in graph.get(v,()):
        if w not in prev and not excluded(w[1]):
            prev[w]=v
            queue.append(w)
del graph
def path(v):
    chain=[]
    while v:
        chain.append(v[1])
        v = prev[v]
    return ' -> '.join(reversed(chain))
types={}
for i,field,flags,desc in rows('fields'):
    if flags!='init':
        types[i,field]=desc
    elif desc:
        types[i,field]=desc
with (out/'sites.tsv').open('w',encoding='utf8') as f:
    for i,cls,method,line,kind,key,op,lock in rows('writes'):
        name=cls+'.'+method
        typ=types.get((i,key),'')
        v=i,name
        if method=='<clinit>': group='init'
        elif excluded(name): group='external'
        elif v not in prev: group='unresolved'
        elif lock!='-': group='guard'
        elif re.search('Concurrent|Atomic|ThreadLocal|synchronized|CopyOnWrite|Immutable',typ): group='primitive'
        else: group='candidate'
        print(i,group,kind,key,name,line,op,lock,typ,path(v) if v in prev else '',sep='\t',file=f)
print('possible entry points and reachable methods',len(prev))
