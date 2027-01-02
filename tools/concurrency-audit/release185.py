"""Verify the three local comparison runs and package their redacted results."""
import csv, collections, hashlib, json, re, shutil, zipfile
from pathlib import Path
import xml.etree.ElementTree as ET

build=Path('build')
base=build/'audit_full'
live=build/'simulated-live'
reports=build/'reports/concurrency-1.8.5'
reports.mkdir(parents=True, exist_ok=True)
source=Path(__file__).parent
jar=build/'libs/parallel-factory-dimension-1.8.5.jar'
def sha(file):
    return hashlib.file_digest(file.open('rb'), 'sha256').hexdigest()
def read(f):
    return f.read_text(encoding='utf8',errors='replace')
def csv_rows(file):
    with file.open(encoding='utf-8-sig') as f:
        return list(csv.reader(f))[1:]
def check(condition,message):
    if not condition:
        raise ValueError(message)
files=['index.html','archives.csv','sites.csv','patches.csv','server.csv']
for name in files:
    shutil.copyfile(base/'report'/name,reports/name)
archives=csv_rows(reports/'archives.csv')
check(len(archives)==465 and all(r[13]=='0' for r in archives), 'scan')
check(sum(bool(r[14]) for r in archives)==62 and all(r[17]!='待核查' for r in archives),'review')
patches=csv_rows(reports/'patches.csv')
check(len(patches)==55 and len({r[2] for r in patches})==53,'patch targets')
tests=[ET.parse(f).getroot() for f in (build/'test-results/test').glob('TEST-*.xml')]
totals=[sum(int(t.get(k)) for t in tests) for k in ('tests','failures','skipped','errors')]
check(totals==[138,0,0,0], 'unit tests')
runs=('release184control','release185','release185b')
testlog=[sha(jar)+'  '+jar.name, 'JUnit tests, failures, skipped, errors: '+str(totals)]
errors=None
others=None
inventory=json.loads(read(base/'inventory.json'))['artifacts']
jars=[]
for run in runs:
    log=read(live/(run+'.log'))
    directory=live/run/'mods'
    check('All dimensions are saved' in log and 'BUILD SUCCESSFUL' in log and '/FATAL]' not in log,run)
    items={p.name:sha(p) for p in directory.glob('*.jar')}
    check(len(items)==53, run+' size')
    jarset={k:v for k,v in items.items() if not k.startswith(('parallel-factory-dimension-','neoforge-carpet-'))}
    if others is None:
        others=jarset
    check(jarset==others,run+' mods differ')
    for key,digest in sorted(items.items()):
        jars.append([run,key,digest])
    issues=collections.Counter(re.findall(r'/ERROR\] (.*)', log))
    if errors is None:
        errors=issues
    check(errors==issues and sum(errors.values())==297,run+' errors')
    for text in ('BATCH_PASS correct=10','DEPLOYERS_PASS','CRITERION_PASS','RAIL_CLASSES_LOADED'):
        check(text in log,run+' '+text)
    if run==runs[0]:
        for text in ('TRACKER_FAIL workers=10 writes=10 main=true','ASSEMBLY_FAIL before=true inside=false unrelated=false',
                     'cobblestone=193 missed=167'):
            check(text in log,run+' '+text)
    else:
        check(items[jar.name]==sha(jar), 'different binary')
        check(inventory[460 if run=='release185' else 335]['sha256'] in items.values(), 'Carpet binary')
        for text in ('TRACKER_PASS workers=10 writes=0 main=true','ASSEMBLY_PASS before=true inside=false unrelated=true',
                     'DRILL_PASS','cobblestone=360 missed=0','CARPET_DYNAMIC_PASS total=9 done=9',
                     'CARPET_PASS readable=10 accurate=10','PROMISE_GUARD true','PRINTER_LOADED'):
            check(text in log,run+' '+text)
        check(log.count('TABLE ')==16 and '_FAIL' not in log,run+' tables')
        classes=live/run/'.mixin.out'
        for name,marker in (('RecipeGridHandler',b'recipeEntry'),('SchematicPrinter',b'PatternLoad'),('SchematicInstances',b'PatternLoad'),
                *((n,b'RailwayFlags') for n in ('TrackEdge','Carriage','CarriageContraptionEntity','TravellingPoint','Navigation','TrackBlock','SignalPropagator'))):
            check(marker in next(classes.rglob(name+'.class')).read_bytes(),name)
    testlog+=['',run]
    testlog.extend(line.split(']: ')[-1] for line in log.splitlines()
        if re.search(r'\]: (TRACKER_|DRILL_|ASSEMBLY_|BATCH_|TABLE |PROMISE_GUARD|CARPET_|DEPLOYERS_|CRITERION_|PRINTER_|RAIL_CLASSES_)',line))
old=read(live/'carpet184.log')
testlog+=['','carpet184',next(line for line in old.splitlines() if 'SpawnReporter.local_spawns" is null' in line)]
(reports/'test-summary.txt').write_text('\n'.join(testlog)+'\n',encoding='utf8')
(reports/'startup-errors.txt').write_text('\n'.join(f'{n} × {text}' for text,n in sorted(errors.items()))+'\n',encoding='utf8')
with (reports/'test-jars.csv').open('w',encoding='utf-8-sig',newline='') as f:
    w=csv.writer(f)
    w.writerow(('对照组','文件名','SHA-256'))
    w.writerows(jars)
shutil.copyfile(source/'findings-1.8.5.md',reports/'findings.md')
shutil.copyfile(source/'aeromechania-1.5.12.md',reports/'findings-1.8.4.md')
files+=['test-summary.txt','test-jars.csv','startup-errors.txt','findings.md','findings-1.8.4.md']
archive=reports/'audit-1.8.5.zip'
with zipfile.ZipFile(archive,'w',zipfile.ZIP_DEFLATED) as z:
    for fname in files:
        data=(reports/fname).read_bytes()
        check(b'\\Users\\' not in data and b'StarLight Launcher' not in data,fname+' path leak')
        z.writestr(fname,data)
with zipfile.ZipFile(archive) as z:
    check(z.testzip() is None,'zip')
print(archive,archive.stat().st_size,sha(jar))
