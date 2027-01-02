"""Run against an isolated NeoForge installation. Never points a process at a live save."""
import argparse
import json
import os
import shutil
import subprocess
import time
import zipfile
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor

parser = argparse.ArgumentParser()
parser.add_argument('--controller', type=Path, help='Create Factory Controller JAR for controller tests')
parser.add_argument('--fluid-logistics', type=Path, help='Install Fluid Logistics for controller or requester tests')
parser.add_argument('--tick-controller', type=Path, help='Install Create Tick Controller in the test server')
parser.add_argument('--extra-mod', type=Path, action='append', default=[], help='Install an additional compatibility fixture mod')
parser.add_argument('--stock-diagnostic', type=Path, help='Verify the factorystock command in the same-world restart case')
parser.add_argument('--previous-mod', type=Path, help='Old factory mod JAR for the controller-upgrade test')
for name in ('work','mod','create','classpath','launch','java'):
    parser.add_argument('--'+name, type=Path, required=True)
default_cases = ['gauge-isolation-shared','gauge-isolation-log','gauge-isolation-flush','gauge-isolation-parallel','opaque-input','vault-input','double-chest','admission-burst','slow-log','slow-flush','display','split-display','idle-display','forwarded','gauge','restock','race','partial','short','redstone','redstone-full','torn-output','torn-input','gauge-recovery','clean-stop','accepted','checkpoint','queued','packing','extracted','boxed','verified','packed']
parser.add_argument('cases', nargs='*')
args = parser.parse_args()
if not args.cases:
    args.cases = [*default_cases, 'pulse-iron-factory', 'pulse-iron-cross', 'pulse-parcel-factory', 'pulse-iron-busy']
    if args.fluid_logistics:
        # Fluid Logistics replaces the native panel on the first tick. Verify that the
        # replacement runs on the coordinator instead of demanding native parallelism.
        args.cases[args.cases.index('gauge-isolation-parallel')] = 'gauge-isolation-coordinated'
        args.cases.extend(['pulse-water-factory', 'pulse-water-cross'])
if 'controller-fluid-stock' in args.cases and not args.fluid_logistics:
    parser.error('controller-fluid-stock requires --fluid-logistics')
if any(name.startswith('controller-') for name in args.cases) and not args.controller:
    parser.error('controller tests require --controller')
if any(name in args.cases for name in ('controller-upgrade', 'ab-stock-upgrade', 'ice-restock-drawer-upgrade')) and not args.previous_mod:
    parser.error('upgrade tests require --previous-mod')
work, src = args.work.resolve(), Path(__file__).resolve().parent
work.mkdir(parents=True,exist_ok=True)
def run_server(game, mode, cut='', expect=''):
    logfile=game/('test-'+mode+'-'+cut+'-'+str(time.time_ns())+'.log')
    cmd=[str(args.java/'java'),'-XX:ActiveProcessorCount=4','-Xmx1100M','-Dfile.encoding=UTF-8',
         '-Dprobe.local=disposable','-Dprobe.twoOnly='+str(all(case.startswith('ab-stock-') for case in args.cases)).lower(),
         '-Dprobe.torn='+str(game.name.startswith('torn')).lower(),'-Dprobe.mode='+mode,'-Dprobe.cut='+cut,'-Dprobe.expect='+expect,'@run.args','nogui']
    with logfile.open('wb') as log:
        p = subprocess.Popen(cmd,cwd=game,stdout=log,stderr=subprocess.STDOUT)
        try:
            for _ in range(600):
                data = logfile.read_bytes()
                if cut and ('ORDER_CUT '+cut).encode() in data:
                    p.kill()
                    p.wait(timeout=15)
                    print('killed at',cut,flush=True)
                    return
                if p.poll() is not None:
                    assert not cut and p.returncode==0 and ('ORDER_PASS '+mode).encode() in data, str(logfile)
                    if args.stock_diagnostic and mode == 'controller-link-same-reopen':
                        server_log = (game/'logs'/'latest.log').read_text(encoding='utf-8')
                        for expected in ('已登记链接中离线=1/2', '101, 87, 101 区块未加载', '已登记链接中离线=0/2', '仪表格='):
                            assert expected in server_log, (expected, logfile)
                    print(mode,expect,game.name,'PASS',flush=True)
                    return
                time.sleep(0.25)
            raise TimeoutError(str(logfile))
        finally:
            if p.poll() is None:
                p.kill()
                p.wait()
def seed():
    game=work/'seed'
    game.mkdir()
    mods=game/'mods'
    mods.mkdir()
    shutil.copy2(args.mod, mods)
    shutil.copy2(args.create, mods)
    for extra in args.extra_mod:
        shutil.copy2(extra, mods)
    if args.tick_controller:
        shutil.copy2(args.tick_controller, mods)
    if args.stock_diagnostic:
        shutil.copy2(args.stock_diagnostic, mods)
    classes=work/'classes'
    classes.mkdir(exist_ok=True)
    cp=[str(args.mod.resolve()),str(args.create.resolve()),args.classpath.read_text().splitlines()[2].strip('"')]
    probe_sources = list(src.glob('*.java'))
    if args.controller:
        shutil.copy2(args.controller, mods)
        cp.append(str(args.controller.resolve()))
        probe_sources.extend((src/'controller').glob('*.java'))
    if args.fluid_logistics:
        shutil.copy2(args.fluid_logistics, mods)
    if 'controller-fluid-stock' in args.cases:
        cp.append(str(args.fluid_logistics.resolve()))
        probe_sources.extend((src/'fluid').glob('*.java'))
    javac=work/'javac.args'
    javac.write_text('-proc:none\n-encoding\nUTF-8\n-cp\n"'+os.pathsep.join(cp).replace('\\','/')+'"\n-d\n"'+classes.as_posix()+'"\n'+'\n'.join('"'+f.as_posix()+'"' for f in probe_sources))
    subprocess.run([str(args.java/'javac'),'@'+str(javac)],check=True)
    with zipfile.ZipFile(mods/'orderprobe.jar','w') as z:
        metadata = 'modLoader="javafml"\nloaderVersion="[4,)"\nlicense="MIT"\n[[mods]]\nmodId="orderprobe"\nversion="1"\ndisplayName="Order probe"\n[[mixins]]\nconfig="probe.json"\n'
        if args.controller:
            metadata += '[[mods]]\nmodId="controllerprobe"\nversion="1"\ndisplayName="Controller probe"\n'
        if 'controller-fluid-stock' in args.cases:
            metadata += '[[mods]]\nmodId="fluidstockprobe"\nversion="1"\ndisplayName="Fluid stock probe"\n'
        z.writestr('META-INF/neoforge.mods.toml', metadata)
        z.writestr('probe.json',json.dumps(dict(required=True,package='probe.fault',compatibilityLevel='JAVA_21',mixins=['JournalCut','SlowFlush','PackingCut','GaugeOverlap','GaugeEffect','InboxProbe','OnlineProbe','StockDisplayProbe'] + (['ControllerThreadProbe'] if args.controller else []),injectors=dict(defaultRequire=1))))
        for f in classes.rglob('*.class'):
            z.write(f,f.relative_to(classes))
    shutil.copy2(args.launch,game/'run.args')
    (game/'eula.txt').write_text('eula=true\n')
    (game/'server.properties').write_text('online-mode=false\nserver-ip=127.0.0.1\nserver-port=0\nview-distance=2\nsimulation-distance=2\nlevel-type=minecraft:flat\n')
    (game/'config').mkdir()
    (game/'.tick-test-only').touch()
    (game/'config'/'dimparallel_factory.properties').write_text('enabled=true\nmaxThreads=4\n')
    run_server(game,'seed')
def case(name):
    game=work/name
    if name.startswith(('queue-','fxnt-')):
        # These cases build their own stock networks and must start with a fresh world.
        shutil.copytree(work/'seed', game, ignore=shutil.ignore_patterns('world','logs','crash-reports'))
        if name.startswith('fxnt-'):
            run_server(game, name)
            return
        suffix = next((s for s in ('-mixed','-offline','-0','-511') if name.endswith(s)), '')
        if args.previous_mod:
            (game/'mods'/args.mod.name).unlink()
            shutil.copy2(args.previous_mod, game/'mods')
        run_server(game, 'queue-seed'+suffix)
        if args.previous_mod:
            (game/'mods'/args.previous_mod.name).unlink()
            shutil.copy2(args.mod, game/'mods')
        run_server(game, name)
        if name == 'queue-pressure-0':
            run_server(game, 'queue-verify-pressure-0')
        elif name in ('queue-full', 'queue-mixed'):
            run_server(game, 'queue-verify'+suffix)
        return
    shutil.copytree(work/'seed',game)
    if '-owner' in name:
        (game/'config'/'dimparallel_factory.properties').write_text('enabled=true\nmaxThreads=1\n')
    if name.startswith('pulse-') and name.endswith('-restart'):
        run_server(game, name + '-save')
        run_server(game, name + '-reopen')
        return
    if name == 'controller-link-same-restart':
        run_server(game, 'controller-link-same-save')
        run_server(game, 'controller-link-same-reopen')
        return
    upgrades = {'ab-stock-upgrade': ('ab-stock-recipe-legacy', 'ab-stock-recipe-resume'),
                'ice-restock-drawer-upgrade': ('ice-restock-drawer-unload-legacy', 'ice-restock-drawer-reopen'),
                'controller-upgrade': ('controller-save', 'controller-reopen')}
    if name in upgrades:
        before, after = upgrades[name]
        mods = game/'mods'
        (mods/args.mod.name).unlink()
        shutil.copy2(args.previous_mod, mods)
        run_server(game, before)
        (mods/args.previous_mod.name).unlink()
        shutil.copy2(args.mod, mods)
        run_server(game, after)
        return
    if name == 'controller-fluid-stock' or name.startswith(('pulse-', 'gauge-isolation-', 'controller-link-', 'ab-stock-', 'ice-restock', 'duplex-owner')):
        if name.endswith('-serial'):
            (game/'config'/'dimparallel_factory.properties').write_text('enabled=false\nmaxThreads=4\n')
        run_server(game,name)
        return
    if name == 'freight-replay':
        mods = game/'mods'
        if args.previous_mod:
            (mods/args.mod.name).unlink()
            shutil.copy2(args.previous_mod, mods)
        run_server(game, 'freight-legacy')
        if args.previous_mod:
            (mods/args.previous_mod.name).unlink()
            shutil.copy2(args.mod, mods)
        run_server(game, 'freight-interrupt', 'partial-replay')
        run_server(game, 'freight-drain')
        run_server(game, 'freight-empty')
        return
    if name in ('controller-factory','controller-main','controller-race','controller-idle','opaque-input','vault-input','double-chest','admission-burst','slow-log','slow-flush','display','split-display','idle-display','forwarded','gauge','restock','race','partial','short','redstone','redstone-full'):
        run_server(game,name)
    else:
        if name=='gauge-recovery':
            if args.previous_mod:
                (game/'mods'/args.mod.name).unlink()
                shutil.copy2(args.previous_mod, game/'mods')
            run_server(game,'gauge-cut','boxed')
            if args.previous_mod:
                (game/'mods'/args.previous_mod.name).unlink()
                shutil.copy2(args.mod, game/'mods')
            run_server(game,'gauge-recover')
            return
        if name=='clean-stop':
            run_server(game,'clean-stop')
        elif name.startswith('torn'):
            run_server(game,'fault','verified')
            region = Path('world/dimensions/dimparallel_factory/factory/00000000000000000000000000000001/region')
            filename='r.0.-1.mca' if name=='torn-output' else 'r.0.0.mca'
            shutil.copy2(work/'seed'/region/filename, game/region/filename)
        else:
            run_server(game,'fault',name)
        expected='packed' if name in ('accepted','queued','verified','packed','checkpoint','clean-stop') else 'review'
        run_server(game,'verify',expect=expected)
        run_server(game,'verify',expect=expected)
if not (work/'seed').exists():
    seed()
with ThreadPoolExecutor(max_workers=2) as pool:
    futures = {name: pool.submit(case, name) for name in args.cases}
    errors = []
    for name, future in futures.items():
        try:
            future.result()
        except Exception as error:
            print(name, "FAILED", error, flush=True)
            errors.append(name)
    if errors:
        raise RuntimeError("Failed cases " + ", ".join(errors))
