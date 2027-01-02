from pathlib import Path
import hashlib,collections,re,csv
base=Path('build/clock-probe')
out=Path('build/reports/clock-probe')
out.mkdir(exist_ok=True,parents=True)
def sha(p):
 with p.open('rb') as f:
  return hashlib.file_digest(f,'sha256').hexdigest()
logs=[]
rows=[]
jars=None
old=Path('build/simulated-live/schedule187two.log').read_text(encoding='utf8',errors='replace')
def errors(text):return collections.Counter(re.findall(r'/ERROR\] (.*)',text))
for group,workers in [('pair1',6),('pair2',2),('saturation',2),('spare',3),('cpu',6)]:
 text=(base/(group+'.log')).read_text(encoding='utf8',errors='replace')
 existing={p.name:sha(p) for p in (base/group/'mods').glob('*.jar')}
 if jars is None: jars=existing
 assert len(existing)==62 and existing==jars and existing['parallel-factory-dimension-1.8.7.jar']==sha(Path('build/libs/parallel-factory-dimension-1.8.7.jar'))
 assert 'CLOCK_PROBE DONE' in text and 'CLOCK_PROBE FAIL' not in text and '/FATAL]' not in text
 assert 'All dimensions are saved' in text and 'BUILD SUCCESSFUL' in text and f'Started worker pool with {workers} threads' in text
 extra=errors(text)-errors(old)
 logs.append(f'[{group}] workers={workers} errors={sum(errors(text).values())} additional_vs_1.8.7={sum(extra.values())}')
 if extra:print(group,list(extra)[:2])
 other={}
 for line in re.findall(r'CLOCK_PROBE (.*)',text):
  logs.append(line)
  fields=dict(re.findall(r'(\w+)=(\S+)',line))
  if line.startswith(('GAP ','REDSTONE ')):other.update(fields)
  if line.startswith('RESULT '):
   rows.append(dict(run=group,workers=workers,**{**other,**fields}));other={}
 logs.append('')
assert len(rows)==13
(out/'observations.txt').write_text('\n'.join(logs),encoding='utf8')
with (out/'ticks.csv').open('w',encoding='utf-8-sig',newline='') as f:
 w=csv.DictWriter(f,fieldnames=list(dict.fromkeys(k for row in rows for k in row)))
 w.writeheader();w.writerows(rows)
(out/'jars.sha256').write_text(''.join(v+'  '+k+'\n' for k,v in sorted(jars.items())),encoding='utf8')
for row in rows:print(' '.join(row.get(k,'-') for k in ('run','phase','mainTPS','fastTPS','slowTPS','p95MS','buttonTicks','early','netherMedianMS')))
