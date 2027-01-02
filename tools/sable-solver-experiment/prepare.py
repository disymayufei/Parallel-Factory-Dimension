"""Make a minimal reproducible build tree from the exact upstream commit."""
from pathlib import Path
import argparse
import os
import shutil
import subprocess
import tarfile
import tempfile

BASE = "7f2d017b722a4562ebe5352e714d3984eeb70e77"
ROOT = Path(__file__).resolve().parent
p = argparse.ArgumentParser()
p.add_argument("checkout", type=Path, help="MoePus/rapier Git checkout or bare repository")
p.add_argument("output", type=Path, help="new, empty path")
p.add_argument("--baseline", action="store_true")
args = p.parse_args()
dest = args.output.resolve()
if dest.exists():
    raise FileExistsError(dest)
git = ["git", "-C", str(args.checkout.resolve()), "-c", "core.autocrlf=false"]
subprocess.run([*git, "cat-file", "-e", BASE+"^{commit}"], check=True)
dest.mkdir(parents=True)
with tempfile.TemporaryDirectory(dir=dest) as tmp:
    archive = Path(tmp)/"rapier.tar"
    subprocess.run([*git, "archive", "--format=tar", "--output="+str(archive), BASE, "--",
                    "src", "crates/rapier3d", "bindings/sable", "Cargo.toml", "LICENSE",
                    "README.md", ".cargo/config.toml", "rustfmt.toml"], check=True)
    with tarfile.open(archive) as tar:
        tar.extractall(dest, filter="data")

manifest = dest/"Cargo.toml"
s = manifest.read_text(encoding="utf8")
s = ('[workspace]\nmembers = ["crates/rapier3d","bindings/sable/marten","bindings/sable/sable_rapier"]\n'
     'resolver = "2"\n\n'+s[s.index("[workspace.package]"):])
s = s[:s.index("[patch.crates-io]")]+s[s.index("[profile.release]"):]
manifest.write_text(s, encoding="utf8", newline="\n")
shutil.copyfile(ROOT/"Cargo.lock", dest/"Cargo.lock")
if not args.baseline:
    # Apply from a directory with no parent Git context, even when the build is
    # staged inside a different repository. Do not touch its index.
    env = dict(os.environ, GIT_CEILING_DIRECTORIES=str(dest.parent))
    cmd = ["git", "-c", "core.autocrlf=false", "apply", "--whitespace=error-all"]
    for options in (["--check"], []):
        subprocess.run([*cmd, *options, str(ROOT/"solver.patch")], cwd=dest, env=env, check=True)
    if not (dest/"src/dynamics/solver/staged_island_solver/overflow.rs").is_file():
        raise RuntimeError("Patch not applied")
print("Prepared", "baseline" if args.baseline else "solver-test", dest)
