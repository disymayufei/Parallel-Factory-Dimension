"""Three factory dimensions, real Rapier collider updates and collisions in an isolated NeoForge server."""
import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import zipfile

parser = argparse.ArgumentParser()
for key in ('work', 'java', 'mod', 'sable', 'classpath', 'launch'):
    parser.add_argument('--' + key, required=True, type=Path)
parser.add_argument('--extra-mod', action='append', default=[], type=Path)
args = parser.parse_args()
work = args.work.resolve()
work.mkdir(parents=True, exist_ok=False)
mods = work / 'mods'
mods.mkdir()
classes = work / 'classes'
classes.mkdir()
for jar in [args.mod, args.sable, *args.extra_mod]:
    shutil.copy2(jar, mods)
sources = Path(__file__).resolve().parent
cp = os.pathsep.join([args.mod.resolve().as_posix(), args.sable.resolve().as_posix(),
                      args.classpath.read_text().splitlines()[2].strip('"')])
params = work / 'compile.args'
params.write_text('-proc:none\n-encoding\nUTF-8\n-cp\n"' + cp + '"\n-d\n"' + classes.as_posix() + '"\n'
                  + '\n'.join('"' + p.as_posix() + '"' for p in sources.glob('*.java')))
subprocess.run([str(args.java / 'javac'), '@' + str(params)], check=True)
with zipfile.ZipFile(mods / 'rapierprobe.jar', 'w') as out:
    out.writestr('META-INF/neoforge.mods.toml',
                 'modLoader="javafml"\nloaderVersion="[4,)"\nlicense="MIT"\n[[mods]]\nmodId="rapierprobe"\nversion="1"\n'
                 'displayName="Rapier integration probe"\n[[mixins]]\nconfig="rapierprobe.json"\n')
    out.writestr('rapierprobe.json', json.dumps(dict(required=True, package='probe.mixin', compatibilityLevel='JAVA_21',
                 mixins=['FragileHit', 'OtherHit', 'RapierEdit'], injectors=dict(defaultRequire=1))))
    for path in classes.rglob('*.class'):
        out.write(path, path.relative_to(classes))
(work / 'config').mkdir()
(work / 'config' / 'dimparallel_factory.properties').write_text('enabled=true\nmaxThreads=4\n')
(work / 'server.properties').write_text('online-mode=false\nserver-ip=127.0.0.1\nserver-port=0\n'
                                         'view-distance=2\nsimulation-distance=2\nlevel-type=minecraft:flat\n')
(work / 'eula.txt').write_text('eula=true\n')
log = work / 'server.log'
with log.open('wb') as output:
    process = subprocess.Popen([str(args.java / 'java'), '-XX:ActiveProcessorCount=4', '-Xmx2G',
                                '@' + str(args.launch.resolve()), 'nogui'], stdout=output, stderr=subprocess.STDOUT, cwd=work)
    try:
        code = process.wait(timeout=150)
    except subprocess.TimeoutExpired:
        try:
            with (work / 'threads.txt').open('wb') as dump:
                subprocess.run([str(args.java / 'jcmd'), str(process.pid), 'Thread.print'], stdout=dump, timeout=12)
        finally:
            process.kill()
            process.wait()
        raise
markers = [line for line in log.read_text(encoding='utf-8', errors='replace').splitlines() if line.startswith('RAPIER_')]
print('\n'.join(markers))
if code != 0 or not any(line.startswith('RAPIER_PASS ') for line in markers):
    raise SystemExit('Rapier integration failed: ' + str(log))
