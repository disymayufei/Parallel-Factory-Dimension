"""Compare two mod JARs in new, isolated NeoForge dedicated-server instances."""
import argparse
import json
import shutil
import subprocess
import zipfile
from pathlib import Path

parser = argparse.ArgumentParser()
for name in ("java", "classpath", "launch", "before", "after", "work"):
    parser.add_argument("--" + name, type=Path, required=True)
parser.add_argument("--extra-mod", action="append", default=[], type=Path)
parser.add_argument("--cached-baseline", action="store_true", help="Compare against .19's per-region cache")
args = parser.parse_args()
src = Path(__file__).resolve().parent
work = args.work.resolve()
work.mkdir(parents=True, exist_ok=False)
classes = work / "classes"
classes.mkdir()
classpath = args.classpath.read_text().splitlines()[2].strip('"')
javac_args = work / "javac.args"
javac_args.write_text('-proc:none\n-encoding\nUTF-8\n-cp\n"' + classpath.replace('\\', '/') +
                      '"\n-d\n"' + classes.as_posix() + '"\n' +
                      '\n'.join('"' + f.as_posix() + '"' for f in src.glob("*.java")))
subprocess.run([args.java / "javac", "@" + str(javac_args)], check=True)
probe = work / "navigationprobe.jar"
with zipfile.ZipFile(probe, "w") as jar:
    jar.writestr("META-INF/neoforge.mods.toml", 'modLoader="javafml"\nloaderVersion="[4,)"\nlicense="MIT"\n'
                 '[[mods]]\nmodId="navigationprobe"\nversion="1"\ndisplayName="Navigation probe"\n'
                 '[[mixins]]\nconfig="navprobe.json"\n')
    jar.writestr("navprobe.json", json.dumps(dict(required=True, package="navprobe.mixin",
                 compatibilityLevel="JAVA_21", mixins=["CountEmpty"], injectors=dict(defaultRequire=1))))
    for f in classes.rglob("*.class"):
        jar.write(f, f.relative_to(classes))

checksums = {}
for label, mod in (("before", args.before), ("after", args.after)):
    game = work / label
    mods = game / "mods"
    mods.mkdir(parents=True)
    for path in [probe, mod, *args.extra_mod]:
        shutil.copy2(path, mods)
    (game / "eula.txt").write_text("eula=true\n")
    (game / "server.properties").write_text("online-mode=false\nserver-ip=127.0.0.1\nserver-port=0\n"
        "level-seed=31877\nlevel-type=minecraft:flat\nview-distance=2\nsimulation-distance=2\nmax-tick-time=-1\n")
    log = game / "benchmark.log"
    with log.open("wb") as out:
        result = subprocess.run([args.java / "java", "-Xms1G", "-Xmx1G", "-XX:ActiveProcessorCount=4",
            "-Dnav.patched=" + str(label == "after" or args.cached_baseline).lower(),
            "-Dnav.direct=" + str(label == "after").lower(), "@" + str(args.launch.resolve()), "nogui"],
            cwd=game, stdout=out, stderr=subprocess.STDOUT, timeout=240)
    lines = log.read_text(encoding="utf8", errors="replace").splitlines()
    print(label, *[s for s in lines if s.startswith("NAV_")], sep="\n", flush=True)
    if result.returncode or "NAV_PASS" not in lines:
        raise RuntimeError(log)
    for line in lines:
        if line.startswith("NAV_RESULT"):
            _, name, count, *_, checksum = line.split()
            expected_misses = 0 if label == "after" else (8 if args.cached_baseline else 10000)
            if name == "lookups" and int(count.split("=")[1]) != expected_misses:
                raise AssertionError(line)
            if checksums.setdefault(name, checksum) != checksum:
                raise AssertionError("Different result for " + name)
