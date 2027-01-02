"""Validate independent-tick probe logs against the exact JAR under test. Python 3.11+."""
from argparse import ArgumentParser
from collections import Counter
from hashlib import file_digest
from pathlib import Path
import re
from xml.etree import ElementTree as ET


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def sha(path):
    with path.open("rb") as stream:
        return file_digest(stream, "sha256").hexdigest()


def mods(folder):
    return {f.name: sha(f) for f in sorted((folder / "mods").glob("*.jar"))}


def read(path):
    data = path.read_bytes()
    return data.decode("utf-16" if data[:2] in (b"\xff\xfe", b"\xfe\xff") else "utf-8", errors="replace")


def errors(text):
    return Counter(re.findall(r"/ERROR\] (.*)", text))


def number(fields, name):
    return int(fields[name])


def values(line):
    return dict(re.findall(r"(\w+)=(\S+)", line))


def verify_decks(root, text, data, recover, decks):
    """Check the opt-in solver overlay, including both identities written by the first JVM."""
    ticks = [90, 590] if recover else list(range(590, 12091, 500))
    expected = [f"SOLVER stable={decks} restored={str(recover).lower()} tick={tick}" for tick in ticks]
    require([s for s in data if s.startswith("SOLVER stable=")] == expected, f"{root.name} unstable decks")
    audits = [values(s) for s in data if s.startswith("NATIVE_AUDIT ")]
    times = ticks if recover else [20, 105, 200, 300, 400, 500, *ticks]
    require([number(a, "tick") for a in audits] == times
            and all(a["static_synchronized"] == "57" and a["java_deadlocks"] == "0" for a in audits),
            f"{root.name} missing native synchronization or deadlock check")
    if not recover:
        require(re.search(r"parallel contact plan active: workers=([2-9]|\d{2,})\b", text),
                f"{root.name} missing parallel solver trace")
        require([s for s in data if s.startswith("SOLVER mid-drop save ")] ==
                [f"SOLVER mid-drop save tick={tick}" for tick in (216, 316, 416)], f"{root.name} missed live save")
        require([s for s in data if s.startswith("SOLVER overworld ")] ==
                [f"SOLVER overworld sublevels={decks+1} landed={decks} tick={200+i*100} expectedY={146.5-i*3}"
                 for i in range(4)], f"{root.name} bad landing")
    world = root / "world"
    ids = read(world / "deck-ids.txt").splitlines()
    bodies = [line.split("\t") for line in read(world / "clock-physics.tsv").splitlines()]
    require(len(ids) == len(set(ids)) == decks and len(bodies) == 9
            and all(len(b) == 4 for b in bodies) and len({b[0] for b in bodies}) == 9
            and len({b[1] for b in bodies}.union(ids)) == 9 + decks, f"{root.name} duplicate or missing IDs")
    return ids, bodies


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("trials", nargs="+", help="local run directory names, e.g. trial01 trial02")
    parser.add_argument("--base", type=Path, default=Path("build/clock-probe"))
    parser.add_argument("--out", type=Path, default=Path("build/reports/clock-probe/managed"))
    parser.add_argument("--jar", type=Path, required=True)
    parser.add_argument("--baseline", type=Path, help="optional log from an otherwise identical mod set")
    parser.add_argument("--compat", type=Path, help="optional simulated-live compatibility log beside its test folder")
    parser.add_argument("--compat-baseline", type=Path, help="previous log from the same simulated-live harness")
    parser.add_argument("--require-suite", action="store_true")
    parser.add_argument("--require-sable", action="store_true", help="require the short Sable regressions and both lock modes")
    parser.add_argument("--require-reload", action="store_true", help="require both server and background data reloads")
    parser.add_argument("--require-decks", type=int, choices=(64, 128), help="require a matching solver soak and restart pair")
    options = parser.parse_args()
    jar = sha(options.jar)
    existing = errors(read(options.baseline)) if options.baseline else None
    tests = [ET.parse(f).getroot() for f in Path("build/test-results/test").glob("TEST-*.xml")]
    require(tests and not any(int(t.get(k)) for t in tests for k in ("skipped", "errors", "failures")),
            "Missing or unsuccessful unit tests")
    total = sum(int(t.get("tests")) for t in tests)
    ref, log, rows, tested, perf, receipts = None, [], [], set(), [], []
    deltas, restart, handoffs = [], {}, []
    mixed, residents, deck_runs = [], [], {}
    for name in options.trials:
        require(re.fullmatch(r"[a-zA-Z0-9_]+", name), "Use local directory names")
        files = list(options.base.glob(name + "-*.log"))
        require(len(files) == 1, f"{name} needs exactly one log")
        path = files[0]
        mode = path.stem[len(name) + 1:]
        root = options.base / name
        installed = mods(root)
        require(installed.get(options.jar.name) == jar, f"{name} tested a different JAR")
        if ref is None:
            ref = installed
        require(ref == installed, f"{name} changed the mod set")
        config = read(root / "config/dimparallel_factory.properties")
        threads = int(re.search(r"(?m)^maxThreads=(\d+)", config)[1])
        isolated = "isolatedFactoryTicks=true" in config
        enabled = "independentFactoryTicks=true" in config and not isolated
        text = read(path)
        require(isolated == ("Isolated factory ticks:" in text), name)
        require(all(x in text for x in ("BUILD SUCCESSFUL", "All dimensions are saved", "CLOCK_PROBE DONE",
                "Starting Minecraft server on 127.0.0.1:0",
                f"Started worker pool with {threads} threads")), f"{name} did not complete")
        require(not any(x in text for x in ("CLOCK_PROBE FAIL", "/FATAL]", "AssertionError", "InvalidInjectionException",
                "Encountered an unexpected exception", "Failed to handle packet", "Exception ticking world")), f"{name} crashed")
        managed = mode.startswith("managed-") and not (mode == "managed-physics-lock" and not enabled)
        require(managed == (enabled and threads >= 2) == ("Independent factory ticks enabled" in text),
                f"{name} scheduler did not match config")
        player_ticks = managed and "independentPlayerTicks=true" in config
        require(player_ticks == ("Independent player ticks enabled" in text), f"{name} incorrect player mode")
        if mode == "joined-controls":
            mode += "-one" if threads == 1 else "-off"
        tested.add(mode)
        data = re.findall(r"CLOCK_PROBE ([^\r\n]+)", text)
        require(data.count("DONE") == 1, f"{name} bad completion count")
        log.extend(["", f"[{name} {mode}]", *data])
        delta = errors(text) - existing if existing is not None else Counter()
        deltas.extend((name, detail) for detail in delta.elements())
        rows.append(f"| {name} | {mode} | {threads} | {sum(errors(text).values())} | "
                    + (str(sum(delta.values())) if existing is not None else "—") + " |")

        def only(key):
            found = [line for line in data if line.startswith(key)]
            require(len(found) == 1, f"{name} expected one {key}")
            return values(found[0])

        if mode in ("managed-saturated", "managed-cpu"):
            result = only("RESULT phase=2 ")
            inter = only("INTEROP ")
            require(inter["submitted"] == inter["extracted"] and number(inter, "submitted") > 0
                    and inter["idleWhileBusy"] == "0/10" and inter["transferLocated"] == "true"
                    and inter["joinedDuring"] == inter["saveBusy"] == inter["pollsDuring"] == "0", name)
            for stage in (2, 3):
                r = only(f"RESULT phase={stage} ")
                wait = only(f"WAIT phase={stage} ")
                require(r["early"] == wait["serverExecuteEarly"] == "0/" + r["slow"] and r["clockJumps"] == "0"
                        and r["slowTotal"] == r["fastTotal"] == "64"
                        and only(f"REDSTONE phase={stage} ")["buttonTicks"] == "20", name)
            perf.append(f"| {mode} | {result['mainTPS']} | {result['slowTPS']} | {result['fastTPS']} "
                        f"| {result['p95MS']} | {inter['extracted']}/{inter['submitted']} | {float(only('FLUSH ')['ms']):.1f} |")
        elif "pulse" in mode:
            ack, result = only("PULSE ACK "), only("PULSE RESULT ")
            gap = number(ack, "deviceTick") - number(ack, "durableTick")
            require(ack["count"] == "1" and 0 <= gap < 20 and result["zeros"] == "0", name)
            if mode.endswith(("missing", "empty")):
                require(result["packed"] == "0" and result["state"] == "short" and result["success"] == "false", name)
            else:
                require(result["packed"] == "3" and result["remaining"] == result["stock"] == "61"
                        and result["success"] == "true" and result["state"] == "packed", name)
            receipts.append(f"| {name} | {mode} | {ack['durableTick']} | {ack['deviceTick']} | {gap} | {result['packed']} "
                            f"| {float(result['worstMS']):.2f} | {result['gapsAbove75']} |")
        elif mode.endswith("lifecycle"):
            require("LIFECYCLE PASS before=7 after=13 total=64" in text, name)
        elif mode in ("managed-player", "managed-players"):
            packet = only("PLAYER PACKETS ")
            joined = only("PLAYER PASS ")
            shared = mode == "managed-players"
            require(packet["teleports"] == ("12" if shared else "6") and packet["moves"] == packet["chests"] == "3"
                    and number(packet, "chunks") > 0 and packet["chunks"] == packet["sentEvents"]
                    and joined["joined"] == ("75" if shared else "60")
                    and number(joined, "background") > 0 and joined["total"] == "64", name)
            if shared:
                empty, presence = only("SHARED EMPTY "), only("SHARED PASS ")
                require(presence["sameSlot"] == "3" and presence["guestOnlyTicks"] == "15"
                        and number(empty, "backgroundStarts") > 0 and empty["mainTicks"] == "60", name)
                if "warmup" not in empty:
                    require(not options.require_suite, f"{name} lacks a full server warmup")
                free = 1000 * number(empty, "mainTicks") / float(empty["ms"])
                occupied = 1000 * number(joined, "joined") / float(presence["joinedMS"])
                handoffs.extend([f"未登记到服务器玩家列表的模拟玩家触发逐刻等待。该测试给同一座工厂每次更新加入 95 毫秒等待。无人时服务器在 60 刻内测得 {free:.2f} TPS，"
                                  f"有玩家时在 75 刻内测得 {occupied:.2f} TPS。后者含交互与传送耗时。"
                                  "两名模拟玩家三次在同一刻点击同一格，每次只有一人拿到物品。"
                                  "工厂主先离开后，访客独自在场的 15 刻仍随服务器同步完成。", ""])
        elif mode.startswith("managed-residents"):
            control = mode.endswith("-control")
            require(player_ticks != control, f"{name} unexpected occupied mode")
            result, finish = only("OCCUPIED result "), only("OCCUPIED PASS ")
            queue = only("OCCUPIED queue ")
            require(result["connections"] == result["main"] == "100"
                    and abs(number(result, "gameplay") - 2 * number(result, "factory")) <= 2, name)
            require(finish["sameSlot"] == "3" and finish["audits"] == "9"
                    and number(finish, "chunks") > 0 and finish["chunks"] == finish["events"]
                    and finish["sent"] == finish["received"] and number(finish, "times") >= 8, name)
            require(queue["views"] == "1" and queue["pending"] == "0" and queue["ordered"] == queue["expected"], name)
            if mode.endswith("-traffic"):
                require(number(queue, "ordered") >= 40, name)
            if mode.endswith("-freeze"):
                require("OCCUPIED FREEZE accepted=true paused=true resumed=true" in text, name)
            if mode.endswith("-sable"):
                if "(sablebettertps)" in text:
                    require(text.count("OCCUPIED PURGE untouched=true removed=true") == 1, name)
                require(text.count("OCCUPIED PLOT owner=1 guest=1") == 1
                        and text.count("OCCUPIED TRACKING afterExit=false owner=1 guest=1") == 1
                        and text.count("OCCUPIED TRACKING afterExit=true owner=1 guest=2") == 1, name)
            if control:
                require(result["workerPackets"] == result["overlaps"] == "0", name)
            else:
                require(number(result, "workerPackets") > 10 and number(result, "overlaps") > 25, name)
                transfer = only("OCCUPIED HANDOFF ")
                require(transfer["ghosts"] == transfer["saveBusy"] == "0" and transfer["cancelled"] == transfer["home"] == "true"
                        and 40 <= number(transfer, "windup") < 55, name)
            waits = "逐刻等待" if control else result["waits"]
            residents.append(f"| {name} | {mode} | {result['mainTPS']} | {result['factoryTPS']} | {result['p95']} "
                             f"| {waits} | {finish['received']}/{finish['sent']} | {queue['peak']} |")
        elif mode in ("managed-login", "managed-login-independent"):
            require(player_ticks == mode.endswith("-independent"), name)
            login = only("LOGIN PASS ")
            require(login["logins"] == login["logouts"] == "3" and login["diamonds"] == "7"
                    and number(login, "background") > 0 and number(login, "attended") > 0
                    and (login["busyHandoffs"] == "2" if player_ticks else login["attended"] == "24")
                    and login["revokedHome"] == "true", name)
            if not player_ticks:
                handoffs.extend(["重登测试调用服务器的玩家列表、玩家读档和存盘。一名受邀玩家从工厂退出后重新登录，"
                             "回到原工厂和原坐标。离线期间移除访问权后再登录，玩家回到主世界原位置。"
                             "三次登录、三次退出，背包里的 7 颗钻石数量和槽位保持一致。", ""])
        elif mode in ("managed-respawn", "managed-respawn-independent"):
            require(player_ticks == mode.endswith("-independent"), name)
            spawn = only("RESPAWN PASS ")
            require(spawn["bed"] == spawn["revokedOverworld"] == "true" and spawn["replacements"] == "2"
                    and number(spawn, "attended") > 0 and number(spawn, "background") > 0
                    and (number(spawn, "busyHandoffs") > 0 if player_ticks else spawn["attended"] == "20"), name)
            if not player_ticks:
                handoffs.extend(["工厂无人并且正在更新时，主世界中死亡的受邀玩家可以重生在工厂的床旁。"
                             "撤销权限后再次死亡，玩家在主世界重生。两次重生都验证了玩家对象替换和维度归属。", ""])
        elif mode == "managed-physics":
            require(only("PHYSICS PASS ")["bodies"] == "3" and text.count(" hit=true") >= 3, name)
        elif mode == "managed-physics-access":
            require(data.count("PHYSICS ACCESS PASS") == 1, name)
            require(data.count("PHYSICS BOUNDS immediate=true unitCube=true") == 1
                    and "Recovering zeroed out bounds" not in text, name)
            require(data.count("PHYSICS PROJECTORS deferred=true drained=true count=2048 found=2048") == 1, name)
            require(data.count("PHYSICS BALLOONS trials=80000 errors=0") == 1, name)
            require(data.count("PHYSICS MACHINES offroad=true simulated=true bounds=true thrust=true") == 1, name)
            require(data.count("PHYSICS SIMULATED handles=true diagrams=true") == 1, name)
            require(data.count("PHYSICS LODESTONES distinct=true stable=true") == 1, name)
            reveals = only("PHYSICS REVEALS ")
            require(reveals["reads"] == "1024" and number(reveals, "changes") > 0, name)
            require(data.count("PHYSICS INDEX rounds=1024 blocks=0 pairs=0 restores=0 observed=0 chunks=0 errors=0") == 1,
                    name)
            require(data.count("PHYSICS DRAG revoked=true globalReads=0") == 1, name)
            require(data.count("PHYSICS DRAG snapshot=true") == 1
                    and data.count("PHYSICS DRAG delivered=1 onWorker=0") == 1, name)
            for kind in range(3):
                require(data.count(f"PHYSICS ROSTER mode={kind} stable=true remaining=2") == 1, name)
            require(data.count("PHYSICS SCAN restored=true") == 1, name)
            require(data.count("PHYSICS REDIRECT deferred=true drained=true") == 1, name)
            for table in ("locks", "pendingStates"):
                require(data.count(f"PHYSICS TABLE name={table} count=4096 found=4096 errors=0") == 1, name)
            for operation in ("collision", "active", "drive"):
                require(data.count(f"PHYSICS SCAN name={operation} deferred=true") == 1, name)
            for operation in ("collision", "active", "directory", "groups", "flush", "recovery", "staff",
                              "cleanup", "rename", "diagram", "pending", "manage", "find", "static", "drive"):
                result = only(f"PHYSICS ACCESS name={operation} ")
                require(number(result, "reads") > 0 and result["early"] == "0", name)
        elif mode in ("managed-ownership", "joined-ownership"):
            require(data.count("OWNERSHIP ordinaryOverlap=false factoryOverlap=false earlySave=false") == 1, name)
        elif mode == "isolated-ownership":
            check = only("OWNERSHIP isolated=true ")
            require(isolated and number(check, "factoryWorkers") > 5 and check["ordinaryWorkers"] == "0"
                    and check["sharedOnOwner"] == "true", name)
        elif mode == "managed-physics-journal":
            require("(sablebettertps)" in text, name)
            for side in ("source", "target"):
                require(data.count(f"JOURNAL side={side} preserved=true retried=true installed=true") == 1, name)
        elif mode in ("managed-physics-handoff", "joined-physics-handoff"):
            require(data.count("HANDOFF PASS writers=8 deliveries=32768 chain=ABCDEF saveOwner=true") == 1, name)
            marker = only("SAVE_DATA ")
            require(data.count("SAVE_OWNER snapshot=true level=true resumed=true failureRestored=true") == 1, name)
            require(marker["diskRevision"] == "2" and marker["snapshots"] in ("1", "2"), name)
        elif mode in ("managed-physics-reload", "managed-physics-reload-async"):
            require(data.count("PHYSICS RELOAD_FAILURE preserved=true resumed=true") == 1, name)
            require(data.count("PHYSICS RELOAD applies=1 overlap=false gated=true during=true after=true") == 1, name)
            require(data.count("PHYSICS RELOAD_RESUME nestedRejected=true resumed=true") == 1, name)
        elif mode in ("managed-physics-switch", "managed-physics-restore", "joined-physics-switch"):
            result = only("SWITCH restore=")
            restore = mode.endswith("-restore")
            require(result["restore"] == str(restore).lower(), name)
            require(number(result, "before") == 0 if restore else number(result, "before") >= 5, name)
            require(number(result, "ticks") >= 10 and result["locked"] == result["attempts"] == "0", name)
            require(result["legacy"] == "1" and result["legacyTicks"] == result["legacyAttempts"] == "0", name)
            if mode != "managed-physics-switch":
                resumed = only("SWITCH resumed=")
                require(number(resumed, "resumed") > 0 and float(resumed["height"]) < float(result["height"]) - 0.1, name)
            else:
                require((root / "world/frozen.txt").read_text().splitlines() == [result["id"], result["height"]], name)
        elif mode == "managed-physics-lock":
            tested.add(mode + ("-independent" if managed else "-joined"))
            require(data.count("LOCK PASS") == 1 and "LOCK TIMEOUT" not in text, name)
            for context in (("independent", "joined") if managed else ("joined",)):
                result = only(f"LOCK callback={context} ")
                require(result["blocking"] == result["submitted"] == "12", name)
        elif mode == "managed-physics-resume":
            result = only("RESUME updates=")
            require(data.count("RESUME PASS") == 1 and result["late"] == "0"
                    and result["updates"] == result["effects"]
                    and min(number(result, key) for key in ("factory", "main", "joined")) > 0, name)
        elif mode in ("managed-physics-soak", "managed-physics-recover"):
            count = 24 if mode.endswith("-soak") else 1
            result = only("PHYSICS PASS ")
            require(result["bodies"] == "9" and number(result, "checkpoints") == count
                    and number(result, "overlap") >= 2 and number(result, "savedAt") > 0, name)
            if mode.endswith("-recover"):
                require(only("PHYSICS recovered=")["recovered"] == "9", name)
            worlds = [values(line) for line in data if line.startswith("PHYSICS world=")]
            require(len(worlds) == len({w["world"] for w in worlds}) == 9
                    and all(w["edits"] == w["effects"] and w["hit"] == "true" and 72 < float(w["y"]) < 84
                            and number(w, "edits") >= 60 for w in worlds), name)
            effects = 0
            for index in range(1, count + 1):
                checkpoint = only(f"PHYSICS checkpoint={index} ")
                require(checkpoint["deadlocks"] == "0" and number(checkpoint, "elapsed") == index * 500
                        and number(checkpoint, "effects") > effects, name)
                effects = number(checkpoint, "effects")
            if options.require_decks:
                require(mode not in deck_runs, "Use a single pair of deck runs")
                deck_runs[mode] = verify_decks(root, text, data, mode.endswith("-recover"), options.require_decks)
        elif mode == "managed-access":
            access = only("ACCESS PASS ")
            require(access["reads"] == "12" and number(access, "unrelatedOutstanding") > 0, name)
        elif mode == "managed-restart-save":
            restart["save"] = only("RESTART SAVE ")["clock"]
        elif mode == "managed-restart-load":
            restart["load"] = only("RESTART LOAD ")["clock"]
            require(only("RESTART PASS ")["restoredDelay"] == "13", name)
        elif mode == "managed-mixed":
            require(only("MIXED sampled=")["sampled"] == "11", name)
            for stage in (1, 2):
                result = only(f"MIXED phase={stage} ")
                require(result["peak"] == "2", name)
                delay = "10 和 1" if stage == 1 else "85 和 2"
                mixed.append(f"| {delay} | {result['mainTPS']} | {result['heavyTPS']} | "
                             f"{result['minLightTPS']} | {result['maxLightTPS']} |")
        elif "controls" in mode:
            control = only("CONTROL PASS ")
            restored = only("CONTROL reloaded ")
            require(restored.get("handoffs") == "1" and restored["inventory"] == "64"
                    and restored["uncommittedTicks"] == "0" and control["handoffs"] == "2", name)
            require(control["background"] == control["callbacks"] and (number(control, "background") > 0) == managed, name)
            if managed:
                require(control["stopAdvance"] == "0", name)
        else:
            raise SystemExit(f"Unknown mode {mode}")

    if len(restart) == 2:
        require(restart["save"] == restart["load"], "Restart jumped the factory clock")
    required = {"managed-" + m for m in ("cpu", "saturated", "physics", "mixed", "controls", "player", "players", "access",
                "restart-save", "restart-load", "login", "respawn",
                "login-independent", "respawn-independent", "residents", "residents-control", "residents-traffic",
                "residents-cpu", "residents-cpu-control", "residents-freeze",
                "pulse-cross", "pulse-local", "pulse-cold-cross", "pulse-cold-local", "pulse-cold-missing",
                "pulse-cold-empty", "lifecycle")} | {"lifecycle", "joined-controls-one", "joined-controls-off"}
    if options.require_suite:
        require(required <= tested, f"Missing {sorted(required - tested)}")
    if options.require_sable:
        sable = {"managed-physics", "managed-physics-lock-independent", "managed-physics-lock-joined",
                 "managed-physics-access", "managed-physics-resume", "managed-residents-sable"}
        require(sable <= tested, f"Missing {sorted(sable - tested)}")
    if options.require_reload:
        reloads = {"managed-physics-reload", "managed-physics-reload-async"}
        require(reloads <= tested, f"Missing {sorted(reloads - tested)}")
    if options.require_decks:
        require(len(deck_runs) == 2 and deck_runs["managed-physics-soak"] == deck_runs["managed-physics-recover"],
                "Missing or mismatched solver restart manifests")
    compat = []
    if options.compat:
        path = options.compat
        text = read(path)
        require(mods(path.with_suffix("")) == ref, "Compatibility run used a different mod set")
        require("Starting Minecraft server on 127.0.0.1:0" in text and "Started worker pool with " in text
                and "Independent factory ticks enabled" not in text and "Independent player ticks enabled" not in text
                and "All dimensions are saved" in text
                and "BUILD SUCCESSFUL" in text and not any(k in text for k in ("_FAIL ", "FATAL]", "AssertionError")),
                "Old configuration compatibility test failed")
        require("LEAVES_PASS worlds=10 size=20480 faults=0" in text and "DEPLOYERS_RESULT levels=10 " in text,
                "The compatibility probe requires a populated ten-factory test world")
        cases = set(re.findall(r"\b([A-Z_]+)_PASS\b", text))
        expected = set("BAKERIES TRACKER FURNITURE PLAYLIST LEAVES QUEST MINING ASSEMBLY DRILL BATCH CARPET_DYNAMIC CARPET DEPLOYERS CRITERION".split())
        require(expected <= cases, f"Missing old configuration checks {expected - cases}")
        compat = ["## 旧配置兼容回归", "", f"{len(cases)} 项通过，包括 " + "、".join(sorted(cases)) + "。", ""]
        if options.compat_baseline:
            control = errors(read(options.compat_baseline))
            extra = errors(text) - control
            compat.extend([f"兼容项目日志保留 {sum(errors(text).values())} 条 ERROR。对照该项目自身的 {options.compat_baseline.name}，"
                           f"新增 {sum(extra.values())} 条。", ""])
            deltas.extend((path.stem, detail) for detail in extra.elements())
    output = options.out
    output.mkdir(exist_ok=True, parents=True)
    (output / "observations.txt").write_text("\n".join(log) + "\n", encoding="utf-8")
    (output / "jars.sha256").write_text("".join(f"{v}  {k}\n" for k, v in ref.items()), encoding="utf-8")
    (output / "additional-errors.txt").write_text("".join(f"{n} {d}\n" for n, d in deltas), encoding="utf-8")
    summary = ["# 独立工厂调度测试", "", f"{options.jar.name}  ·  SHA-256 {jar}", "",
               f"{total} 个单元测试通过，{len(rows)} 次独立开服和停服通过。每次核对了 {len(ref)} 个顶层 JAR 的散列。", ""]
    if residents:
        summary.extend([
            "## 两名玩家在同一座慢工厂", "",
            "进程内连接通过独立网络线程发送游戏包，每轮测量 100 个服务器刻。工厂每刻额外耗时约 95 毫秒。"
            "带 cpu 的场景使用忙等，其余使用定时等待。带 control 的场景关闭有人工厂独立推进。"
            "P95 是服务器相邻两刻的间隔。主动等待统计测量段内主线程在该维度更新期间调用 acquire 的次数，"
            "不含收尾、主动存盘、传送或其他锁。排队峰值按服务器刻采样。", "",
            "| 实验 | 场景 | 主线程 TPS | 工厂 TPS | P95 毫秒 | 主动等待 | 受测操作处理 / 提交 | 排队峰值 |",
            "|---|---|---:|---:|---:|---:|---:|---:|", *residents, "",
            "每轮核对同一格的 4 个铁锭、3 次竞争取放、菜单关闭、区块追踪、时钟同步与统计命令。"
            "受测操作数统计移动、切换快捷栏、右键方块和点击容器。交互阶段结束得越早，剩余时间内发送的移动包越多。"
            "独立模式还验证齿轮返回、蓄力中完整存盘、命令式传送和旧维度操作取消。", "",
        ])
    if perf or handoffs:
        summary.extend([
            "## 负载与跨维度操作", "",
            *handoffs,
            "三项 TPS 和 P95 来自约 5 秒的负载阶段，P95 是主线程连续两刻的间隔。收发数与存盘时间来自后续交互阶段。"
            "CPU 测试在盔甲架更新中增加约 100 毫秒忙等。饱和测试让两座工厂各占用约 100 毫秒，共用一个后台名额。"
            "指标反映本次隔离服的采样，受启动追赶和最后一刻收尾影响。", "",
            "| 模式 | 主线程 TPS | 工厂 A TPS | 工厂 B TPS | P95 毫秒 | 收到 / 发出 | 完整存盘毫秒 |",
            "|---|---:|---:|---:|---:|---:|---:|", *perf, "",
        ])
    if mixed:
        summary.extend([
            "## 11 座工厂共用两个后台名额", "",
            "每个阶段测量 140 个服务器刻。为一座重工厂和十座轻工厂的更新添加不同长度的 CPU 忙等。", "",
            "| 每刻额外耗时（重、轻，毫秒） | 主线程 TPS | 重工厂 TPS | 轻工厂最低 TPS | 轻工厂最高 TPS |",
            "|---|---:|---:|---:|---:|", *mixed, "",
        ])
    if receipts:
        summary.extend([
            "## 机械动力红石请求器", "",
            "每次只发一个脉冲。记录订单写入完成和设备状态更新时的服务器刻数。空箱和没有同频供货端均应正常报告缺货。", "",
            "最后两列统计测量期间相邻服务器刻的实际间隔。冷启动（cold）包含供货端加载过程，不能将间隔全部归因于请求器。", "",
            "| 实验 | 模式 | 写盘完成 | 设备回执 | 相差刻数 | 出包铁锭 | 最大间隔（毫秒） | 超过 75 毫秒的次数 |",
            "|---|---|---:|---:|---:|---:|---:|---:|", *receipts, "",
        ])
    summary.extend([
        "## 其他观测", "", "~~~text",
        *(s for s in log if s.startswith(("OCCUPIED ", "PLAYER ", "SHARED ", "LOGIN ", "RESPAWN ", "CONTROL PASS", "ACCESS PASS", "MIXED ", "PHYSICS ", "SOLVER ", "LOCK ", "OWNERSHIP ", "SWITCH ", "RESUME ", "LIFECYCLE PASS", "RESTART "))),
        "~~~", "", *compat, "## 日志核验", "",
        "每组都要求探针完成、存盘结束、构建成功，无探针失败或致命错误。"
        "模组依赖不齐的测试环境本身可能报告 ERROR，表中保留原始条数。"
        + (f"基线取自 {options.baseline.name}，新增按 ERROR 文本和出现次数计算。" if existing is not None else ""),
        "", "| 实验 | 模式 | 线程池 | ERROR 条数 | 超出基线 |", "|---|---|---:|---:|---:|", *rows, "",
        "玩家通过服务端 ServerPlayer 和进程内模拟连接测试。未接入真实图形客户端或公网。"
        "物理测试的维度任务可以重叠，原生方法的调用仍受全局锁限制。"
        "测试不能排除第三方模组跨线程直接访问世界的风险。", "",
        "[探针输出](observations.txt) · [模组散列](jars.sha256) · [超出基线的日志](additional-errors.txt)", "",
    ])
    (output / "report.md").write_text("\n".join(summary), encoding="utf-8")
    strict = options.require_suite or options.require_sable or options.require_reload or options.require_decks
    for detail, count in Counter(detail for _, detail in deltas).most_common(4):
        print(count, detail[:140])
    require(not strict or not deltas, "Additional ERROR entries need review")
    comparison = f"{len(deltas)} extra error lines" if existing is not None else "no baseline comparison"
    print(f"PASS {len(rows)} runs, {total} tests, {comparison}")


if __name__ == "__main__":
    main()
