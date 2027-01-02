"""Check the NeoForge voxel and JNI probe logs alongside their isolated run directories."""
from argparse import ArgumentParser
from hashlib import file_digest
from pathlib import Path
import re


def digest(path):
    with path.open("rb") as stream:
        return file_digest(stream, "sha256").hexdigest()


def verify(log, jar, expected):
    def require(ok, description):
        if not ok:
            raise SystemExit(f"{log.name} failed ({description})")

    run = log.with_suffix("")
    installed = run / "mods" / jar.name
    require(installed.is_file() and digest(installed) == expected, "different or missing mod JAR")
    data = log.read_bytes()
    text = data.decode("utf-16" if data.startswith((b"\xff\xfe", b"\xfe\xff")) else "utf-8-sig", errors="replace")
    require("Starting Minecraft server on 127.0.0.1:0" in text and "Sable 2.0.6 (sable)" in text, "wrong fixture")
    for issue in ("AssertionError", "Exception ticking world", "InvalidInjectionException",
                  "ConcurrentModificationException", "Encountered an unexpected exception", "/FATAL]", "BUILD FAILED"):
        require(issue not in text, issue)
    lines = text.splitlines()
    backend = "stock"
    if "(sablebettertps)" in text:
        backend = "solver-test.2" if "1.0.1.0-solver-test.2 (sablebettertps)" in text else "1.0.1.0"
        require(f"{backend} (sablebettertps)" in text, "unexpected BetterTPS version")
    if "RAPIER_BRIDGE " in text:
        kind = "jni"
        required = [f"RAPIER_BRIDGE verified={53 if backend == 'stock' else 57}"]
        result = r"RAPIER_PASS worlds=3 edits=300 fragileHits=3 physicsNotifications=[1-9]\d*"
    else:
        kind = "voxel"
        required = [
            *(f"VOXEL_LAMPS tick={tick} levels=8" for tick in (42, 46, 56)),
            "PHYSICS_CHECK runs=160000 errors inertia=0 floating=0 angular=0 product=0",
            "STEP_CONTACTS queued=8192 expected=8192",
            "STEP_OBJECTS replayed=8",
            "STEP_ISOLATION exercised=true immediate=1 deferred=0 wakeups=2 local=1 restored=true crossQueued=0 localQueued=1",
            "MATERIAL_RELOAD previous=true published=true preserved=true",
            "MATERIAL_WRITES added=256 snapshots=stable",
            "TRACKING_CHECK globalReads=0 stale=false",
            "PHYSICS_SAVE_PASS", "PHYSICS_BOUNDS_PASS", "PHYSICS_WHEEL_PASS",
        ]
        if "(escalated)" in text:
            required.append("WALKWAY_PASS")
        if "(createbigcannons)" in text:
            required.extend(["SHELL_PASS", "SHELL_DROP_PASS"])
        result = r"VOXEL_PASS threads=[2-8] checks=212040 lamps=8"
    for marker in required:
        require(lines.count(marker) == 1, marker)
    finished = [i for i, line in enumerate(lines) if re.fullmatch(result, line)]
    require(len(finished) == 1, "missing or repeated completion")
    require(any("All dimensions are saved" in s for s in lines[finished[0]+1:]), "no final save")
    print(log.stem, backend, lines[finished[0]])
    return kind, backend


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--jar", type=Path, required=True)
    parser.add_argument("--require-matrix", action="store_true")
    parser.add_argument("logs", type=Path, nargs="+", help="e.g. build/tests/voxel01.log beside build/tests/voxel01/mods")
    args = parser.parse_args()
    expected = digest(args.jar)
    seen = {verify(log, args.jar, expected) for log in args.logs}
    if args.require_matrix:
        missing = {(k, b) for k in ("voxel", "jni") for b in ("stock", "1.0.1.0", "solver-test.2")} - seen
        if missing:
            raise SystemExit(f"Missing {sorted(missing)}")
    print(f"PASS {len(args.logs)} runs, SHA-256 {expected}")


if __name__ == "__main__":
    main()
