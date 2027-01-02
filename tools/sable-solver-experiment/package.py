"""Package only the local experiment. The base JAR and all original Java classes stay intact."""
import argparse,hashlib,subprocess,tempfile,zipfile
from pathlib import Path

BUNDLE='natives/sable_rapier/sable_rapier_binaries.zip.l4z'
META='META-INF/neoforge.mods.toml'
def sha(data):
    return hashlib.sha256(data).hexdigest()

def main():
    p=argparse.ArgumentParser()
    p.add_argument('original',type=Path)
    p.add_argument('lz4',type=Path)
    p.add_argument('engine',type=Path)
    p.add_argument('prefix',type=Path,help='path to the libraries, without .dll and .so extensions')
    p.add_argument('output',type=Path)
    p.add_argument('--patch',type=Path)
    a=p.parse_args()
    if a.output.exists():
        raise FileExistsError(a.output)
    if sha(a.original.read_bytes())!='357eb68ebe5e7a8c0f890b813863d91a35296228069b04e9d023daec0ca37284':
        raise ValueError('Use the tested SableBetterTPS 1.0.1.0 JAR')
    root=Path(__file__).resolve().parent
    a.output.parent.mkdir(parents=True,exist_ok=True)
    with tempfile.TemporaryDirectory(dir=a.output.parent) as tmp:
        temp=Path(tmp)
        resource=temp/'natives.l4z'
        subprocess.run(['java','-cp',str(a.lz4),str(root/'NativeBundle.java'),str(a.original),
                        str(a.prefix)+'.dll',str(a.prefix)+'.so',str(resource)],check=True)
        jar=temp/'experiment.jar'
        content=resource.read_bytes()
        with zipfile.ZipFile(a.original) as src, zipfile.ZipFile(jar,'w') as dst:
            assert len(src.namelist())==len(set(src.namelist()))
            assert not any(n.upper().endswith(('.RSA','.DSA','.SF','.EC')) for n in src.namelist())
            for entry in src.infolist():
                data=src.read(entry.filename)
                if entry.filename==BUNDLE:
                    data=content
                elif entry.filename==META:
                    assert data.count(b'version = "1.0.1.0"')==1
                    data=data.replace(b'version = "1.0.1.0"',b'version = "1.0.1.0-solver-test.2"')
                    data=data.replace(b'displayName = "SableBetterTPS"',b'displayName = "SableBetterTPS (Solver Test)"')
                dst.writestr(entry,data)
            def add(name,body):
                dst.writestr(zipfile.ZipInfo('META-INF/solver-test/'+name,(2026,12,19,0,0,0)),body,
                            compress_type=zipfile.ZIP_DEFLATED)
            # Match the original test build across LF and CRLF checkouts.
            for name,path in [('LICENSE-rapier.txt','LICENSE'),('LICENSE-sable.md','bindings/sable/LICENSE.md')]:
                upstream=(a.engine/path).read_text(encoding='utf8')
                if upstream!=(root/name).read_text(encoding='utf8'):
                    raise ValueError('Unexpected upstream license '+path)
                add(name,upstream.replace('\n','\r\n').encode('utf8'))
            add('NOTICE.txt',b'Unofficial local test build. Original SableBetterTPS 1.0.1.0 by MoePus.\n'
                b'Rapier source: https://github.com/MoePus/rapier/tree/7f2d017b722a4562ebe5352e714d3984eeb70e77\n'
                b'Modified 2026-12-20: parallel rigid contacts, adaptive worker count and panic cancellation for Windows and Linux x86_64.\n'
                b'Original Java classes and the four other native targets are unchanged. Experimental.\n')
            if a.patch:
                add('solver.patch',a.patch.read_bytes())
        with zipfile.ZipFile(a.original) as src, zipfile.ZipFile(jar) as out:
            assert out.testzip() is None and out.read(BUNDLE)==content
            assert b'1.0.1.0-solver-test.2' in out.read(META)
            for name in src.namelist():
                if name not in (META,BUNDLE):
                    assert src.read(name)==out.read(name), name
        with a.output.open('xb') as dest:
            dest.write(jar.read_bytes())
    print(a.output,sha(a.output.read_bytes()))

if __name__=='__main__':
    main()
