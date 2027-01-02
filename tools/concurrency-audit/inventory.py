"""Inventory top-level and nested mods without loading their code. Python 3.11+."""
from pathlib import Path
import argparse, hashlib, io, json, re, zipfile, tomllib
from collections import Counter
p = argparse.ArgumentParser()
p.add_argument("directory", type=Path)
p.add_argument("report", type=Path)
p.add_argument("out", type=Path)
p.add_argument("--extra", type=Path, action="append", default=[])
p.add_argument("--server", type=Path)
a = p.parse_args()
a.out.mkdir(exist_ok=True, parents=True)
server = []
for line in a.report.read_text(encoding='utf-8-sig').splitlines():
    if '|Manifest: ' in line:
        f, display, mid, ver, *_ = map(str.strip, line.split('|'))
        server.append(dict(file=f, id=mid, version=ver))
rows = []

def meta(z):
    ids = {}
    names = set(z.namelist())
    version = ''
    if 'META-INF/MANIFEST.MF' in names:
        manifest = z.read('META-INF/MANIFEST.MF').decode('utf8','replace')
        m = re.search(r'(?im)^Implementation-Version: (.+)',manifest)
        if m: version = m[1].strip()
    for key in ('META-INF/neoforge.mods.toml','META-INF/mods.toml'):
        if key not in names: continue
        raw = z.read(key).decode('utf-8-sig','replace')
        try: mods = tomllib.loads(raw)['mods']
        except (ValueError, KeyError):
            mods = []
            for entry in re.split(r'\[\[mods\]\]',raw)[1:]:
                mods.append(dict(re.findall(r'(?m)^\s*(modId|version)\s*=\s*"([^"]+)"',entry.split('[[')[0])))
        for mod in mods:
            mid = mod.get('modId')
            if mid: ids[mid] = str(mod.get("version","")).replace('$'+'{file.jarVersion}',version)
    if 'fabric.mod.json' in names:
        raw = z.read('fabric.mod.json').decode('utf-8-sig','replace')
        try: data = json.loads(raw)
        except ValueError: data = dict(re.findall(r'"(id|version)"\s*:\s*"([^"]+)"',raw)[:2])
        if 'id' in data: ids.setdefault(data['id'],data.get('version',''))
    return ids

def scan(src, kind, name, depth=0):
    row = dict(kind=kind,path=name,mods={},classes=0,native=0)
    rows.append(row)
    try:
        buf = src.read_bytes() if isinstance(src,Path) else src
        row['sha256'] = hashlib.sha256(buf).hexdigest()
        with zipfile.ZipFile(io.BytesIO(buf)) as z:
            row['mods'] = meta(z)
            for i in z.infolist():
                if i.filename.endswith('.class'): row['classes'] += 1
                if i.filename.lower().endswith(('.so','.dll','.dylib')): row['native'] += 1
                if i.filename.lower().endswith('.jar'):
                    if depth>6 or i.file_size>536870912: raise ValueError('nested jar limit')
                    scan(z.read(i),kind,name+'!'+i.filename,depth+1)
    except Exception as e: row['error'] = str(e)

def ingest(root,kind):
    if root.is_file() and root.suffix.lower()=='.zip':
        with zipfile.ZipFile(root) as z:
            for x in z.infolist():
                f = Path(x.filename)
                if f.suffix.lower()=='.jar' and (len(f.parts)==1 or f.parent.name=='mods'):
                    scan(z.read(x),kind,str(root)+'!'+x.filename)
    else:
        for f in sorted(root.glob('*.jar')): scan(f,kind,str(f))

ingest(a.directory,"pack")
if a.server: ingest(a.server,"server")
def matches(row,mid,ver):
    return any((id==mid or len(mid)==30 and id.startswith(mid)) and (ver==v or len(ver)==20 and v.startswith(ver)) for id,v in row['mods'].items())

for extra in a.extra:
    missing = [s for s in server if not any(matches(r,s['id'],s['version']) for r in rows)]
    for f in sorted(extra.glob('*.jar')):
        if 'sources' in f.name or re.search(r'1\.20(?:\D|$)|26\.1\.|fabric-2\.0\.0',f.name): continue
        try:
            with zipfile.ZipFile(f) as z: ids = meta(z)
        except Exception: continue
        if any(matches({'mods':ids},s['id'],s['version']) for s in missing):
            scan(f,"candidate",str(f))
for s in server:
    def rank(r):
        return (0 if r["kind"]=="server" else 1 if r['kind']=="pack" else 2, 0 if r['path'].endswith(s['file']) else 1)
    eq=sorted([i for i,r in enumerate(rows) if matches(r,s['id'],s['version'])],key=lambda i:rank(rows[i]))
    s['matches']=eq
    s['ids']=[i for i,r in enumerate(rows) if s['id'] in r['mods']]
# Connector's generated classes may differ from the original. Keep cache files out of server matching.
for f in sorted((a.directory/'.connector').rglob('*.jar')):
    scan(f,'cache',str(f))
for i,r in enumerate(rows): r['index']=i
(a.out/'inventory.json').write_text(json.dumps(dict(server=server,artifacts=rows),ensure_ascii=False,indent=1),encoding='utf8')
(a.out/'sources.tsv').write_text(''.join(str(r["index"])+'\t'+r['path']+'\n' for r in rows if 'error' not in r),encoding='utf8')
print(Counter((r['kind'],'nested' if '!' in r['path'] else 'outer') for r in rows))
print('archives',len(rows),'class files',sum(r['classes'] for r in rows),'errors',[r['path'] for r in rows if 'error' in r])
print('server',len(server),'id+ver matched',sum(bool(s['matches']) for s in server))
print('missing:', ' '.join(s['id']+'@'+s['version']+('*' if s['ids'] else '') for s in server if not s['matches']))
