# 复现实验

对应 [MoePus/rapier 的 Sable 源码提交](https://github.com/MoePus/rapier/tree/7f2d017b722a4562ebe5352e714d3984eeb70e77) 与 [SableBetterTPS 1.0.1.0](https://github.com/MoePus/SableBetterTPS/tree/1b16a2f8d3349ed23e80890ae4809b5ff0d1da39)。改动都在 `solver.patch`。本目录里的程序仅用于离线实验。请勿把 JNI 探针类放进游戏。

## 两份原生库

准备 Git、Python 3.12+、JDK 21、可构建 Rapier 的 Rust 工具链，并将上述 Rapier 仓库放在本目录的同级 `rapier` 目录。以下示例在本目录执行，工作目录名须尚未使用。首次编译要下载 Cargo 依赖，已有缓存时可以加 `--offline`。脚本只保留 Sable 桥、marten 和 rapier3d 三个工作区成员，二者使用相同的 `Cargo.lock` 和发布配置。

```bash
python3 prepare.py ../rapier build/baseline --baseline
python3 prepare.py ../rapier build/candidate
mkdir -p build/libs build/probe
export CARGO_PROFILE_RELEASE_LTO=thin
export CARGO_PROFILE_RELEASE_STRIP=symbols
for variant in baseline candidate
do
  cargo build --manifest-path build/$variant/Cargo.toml --locked --release -p sable_rapier
  cp build/$variant/target/release/libsable_rapier.so build/libs/$variant.so
done
cargo test --manifest-path build/candidate/Cargo.toml --release --locked --lib -p rapier3d -p sable_rapier --features rapier3d/parallel,rapier3d/unsync-callbacks,rapier3d/solver-bounds-checks -- --test-threads=3
```

Windows 用 PowerShell，先将 Java 21、MSVC 构建工具和 Cargo 放到环境中。JNI 测试需要 `JAVA_HOME` 和 `jvm.dll`。

```powershell
python prepare.py ../rapier build/baseline --baseline
python prepare.py ../rapier build/candidate
New-Item -ItemType Directory -Path build/libs,build/probe -Force
$env:CARGO_PROFILE_RELEASE_LTO = 'thin'
$env:CARGO_PROFILE_RELEASE_STRIP = 'symbols'
$env:Path = "$env:JAVA_HOME/bin/server;$env:JAVA_HOME/bin;$env:Path"
foreach ($variant in 'baseline','candidate') {
    cargo build --manifest-path "build/$variant/Cargo.toml" --locked --release -p sable_rapier
    if ($LASTEXITCODE -ne 0) { throw 'build failed' }
    Copy-Item -LiteralPath "build/$variant/target/release/sable_rapier.dll" -Destination "build/libs/$variant.dll"
}
cargo test --manifest-path build/candidate/Cargo.toml --release --locked --lib -p rapier3d -p sable_rapier --features 'rapier3d/parallel,rapier3d/unsync-callbacks,rapier3d/solver-bounds-checks' -- --test-threads=3
```

本次 Windows x86‑64 使用 Rust 1.95.0，Linux x86‑64 使用 nightly-2026-01-29、cargo-zigbuild 和 Zig 0.13.0 从 Windows 交叉编译，目标 `x86_64-unknown-linux-gnu.2.17`。两版还使用相同的 `--remap-path-prefix`。不同工具链、目标选项或目录可能生成不同的二进制文件。

## 同场景 JNI 对照

先把 `probe/Rapier3D.java` 和 `probe/suite.py` 复制到 `build/probe/`，再运行以下命令。Windows 用 `python` 代替 `python3`。只使用自己信任的本地原生库，脚本会将已选文件的哈希与测试进程实际加载的文件核对。不要让测试与编译或生产服务器争用同一台机器。

```bash
javac --release 21 -encoding UTF-8 -d build/probe build/probe/Rapier3D.java
python3 build/probe/suite.py trace baseline:4,candidate:1,candidate:4,candidate:8 air64,ground1,ground32,ground64,ground128,deck1,deck4,deck8,deck16,deck32,deck64,deck1heavy,deck2heavy,deck4heavy,deck8heavy,deck16heavy,deckMeet,deckMeetHeavy,deckLinked,deckUneven,deckRemove,deckDrop --visits 1 --ticks 24 --trace --libs build/libs
python3 build/probe/suite.py wake baseline:4,candidate:1,candidate:4,candidate:8 wake --visits 1 --ticks 92 --trace --libs build/libs
python3 probe/compare.py build/results/linux/trace/samples.jsonl build/results/linux/wake/samples.jsonl
```

最后一行在 Windows 下把 `linux` 改为 `windows`。线程数指 Rayon 线程池的配置值。求解阶段会根据工作量缩小参与线程数。每个进程只加载一份库。每个物理场景只有一个 JNI 调用者，每步统一检测碰撞并读取一次事件列表。每游戏刻连续调用两次 25 毫秒模拟步。原生调用之外的 Java 校验、添加升力和读取事件不计入 `step`。计时与逐步比对分开运行。

## 比较完整物理步

数据中的 `baseline` 是用相同工具链构建的未改动求解器，`release` 是从原发布包提取的文件，`v4` 对应下面的 `candidate`。运行原发布包对照时，从本地 1.0.1.0 JAR 读取原生资源。脚本先校验资源哈希，随后写出 `release.dll` 和 `release.so`。没有原发布包时，跳过第一行，并在第二行去掉 `release:4,`。

```bash
java -cp /path/to/lz4-java-1.8.0.jar NativeBundle.java --extract-release /path/to/sablebettertps-1.21.1-1.0.1.0.jar build/libs/release
python3 build/probe/suite.py wall baseline:4,release:4,candidate:1,candidate:4 air64,ground64,deck64,deck32,deck1heavy,deck4heavy,deck8heavy,deck16heavy --visits 4 --ticks 18 --libs build/libs
python3 probe/compare.py build/results/linux/wall/samples.jsonl --json build/results/linux/wall.json
```

每套配置每轮启动独立 JVM，先丢弃一遍短测，然后各场景重新建场、预热 6 刻、采样 18 刻。共 4 轮，轮换进程和场景顺序。每组 72 个样本。保留所有慢帧。P50 取中位数，P95 取升序排列后第 69 个样本。这里仅比较最终状态、累计事件数和刚体数。逐步校验使用上一节的 `--trace`。若要将原发布库也纳入逐步校验，在提取后重跑上一节，将两个配置列表分别追加 `,release:4`。

以下命令移除子进程的 `RAYON_NUM_THREADS` 环境变量，比较两版沿用默认线程池的表现。

```bash
python3 build/probe/suite.py auto release:auto,candidate:auto air64,ground64,deck64,deck32,deck1heavy,deck4heavy,deck8heavy,deck16heavy --visits 4 --ticks 18 --libs build/libs
python3 probe/compare.py build/results/linux/auto/samples.jsonl --json build/results/linux/auto.json
```

单独测实验版的扩展性时，设为 1、2、4、8 个 Rayon 线程。这一轮与上面的版本对照各自独立，耗时应在同一轮中比较。

```bash
python3 build/probe/suite.py scale candidate:1,candidate:2,candidate:4,candidate:8 air64,ground64,deck1heavy,deck32,deck8heavy,deck16heavy --visits 4 --ticks 18 --libs build/libs
python3 probe/compare.py build/results/linux/scale/samples.jsonl --json build/results/linux/scale.json
```

随附的证据包可直接解压分析。在解压根目录执行以下命令即可，不需要 Java、Rust 或游戏环境。将 `linux` 换成 `windows` 可以查看 Windows 对照。重新汇总时，`tables.py` 使用随包的目录和版本名称。

```bash
python3 probe/compare.py linux/v4-state/combined.jsonl linux/v4-wake/combined.jsonl
python3 probe/compare.py linux/v4-ab/samples.jsonl linux/v4-release/samples.jsonl linux/v4-scale/samples.jsonl
python3 probe/tables.py .
```

## 单独测求解器

`instrument.py` 只用于第三份一次性副本。它在一个 JVM 中每六个游戏刻切换一次完整的 A、B、C、C、B、A 循环。A 保留既有的并行着色与串行尾段，B 只重排 SIMD，C 额外并行执行相互独立的尾段任务并限制参与线程。每种模式使用相同的求解迭代次数。计时从 `init_and_solve` 进入到速度求解和写回结束，包含规划开销。这个计时库不得打包进游戏。

```bash
python3 prepare.py ../rapier build/meter
python3 probe/instrument.py build/meter
cargo build --manifest-path build/meter/Cargo.toml --locked --release -p sable_rapier
cp build/meter/target/release/libsable_rapier.so build/libs/meter.so
python3 build/probe/suite.py meter meter:4 ground64,deck64,deck32,deck1heavy,deck4heavy,deck8heavy,deck16heavy --visits 4 --ticks 30 --libs build/libs
python3 probe/meter.py build/results/linux/meter
```

## 生成本地测试包

将两个平台编译出的实验库放在 `build/libs/candidate.dll` 和 `build/libs/candidate.so`。另备本次使用的未修改 SableBetterTPS JAR 和 lz4-java 1.8.0。脚本核对基础 JAR 与上游原生资源的 SHA‑256，输出一个新文件，拒绝覆盖已有文件。它保留所有原始 Java 类及其余四个平台的库，在元数据中标明实验版，并附带许可证和补丁。

```bash
python3 package.py /path/to/sablebettertps-1.21.1-1.0.1.0.jar /path/to/lz4-java-1.8.0.jar build/candidate build/libs/candidate build/sablebettertps-1.21.1-1.0.1.0-solver-test.2.jar --patch solver.patch
```

该包仅作离线对照。备份测试服后，停止测试服，只替换 SableBetterTPS 这一个 JAR，保留 Sable 2.0.6。不要同时放两个同 ID 的 BetterTPS。确认 `config/sablebettertps.toml` 的 `nativeRapier = true`。启动前给测试进程设 `PFD_SOLVER_TRACE=1`，首次启用并行接触分组时进程标准错误流会输出一条 `[sable-solver-test] parallel contact plan active`，可从进程控制台查看。轻载、全部休眠或不满足条件的场景不会触发。也可以核对启动后 `.sable/natives/` 中对应平台文件的 SHA-256。回退时停服换回原始 BetterTPS JAR 即可。

原生求解器使用随附的 Apache 2.0 许可证。Sable 桥与 BetterTPS 的条款见随附的 PolyForm Shield 1.0.0 文件和原始 JAR 的 LICENSE.md。

## NeoForge 联调

使用仓库里的 `tools/independent-tick-probe` 与它的 `managed-physics` 模式。这里只在它的私有测试副本里增加场景，未改变原测试工程。该模式会生成方块、组装、强加载、存盘并自动停服。仅在无玩家的一次性测试存档中执行，测试模板和服务端模组包未随本目录分发。

1. 按原探针说明准备一份没有遗留物理子层的平坦测试存档副本，使用本机回环地址和临时端口。将本目录的 `probe/SolverSmoke.java` 和 `audit/NativeAccessAudit.java` 放进测试工程副本的 `src/main/java/clock/`。在副本里 `FactoryPhysics.tick` 的开头添加 `SolverSmoke.tick(server, ticks);`。
2. 在测试运行目录里新建空文件 `.solver-test-marker`，设置 `PFD_SOLVER_TRACE=1` 和 `RAYON_NUM_THREADS=4`，只替换副本中的 BetterTPS。
3. 从仓库根目录运行 `./gradlew --offline -p build/rapier-lab/game -PprobeDir=solver1 -PprobeMode=managed-physics runServer -x downloadAssets --console=plain`。这里假定同版本的 `build/moddev/minecraft_assets.properties` 和缓存已经准备好。Windows 使用 `gradlew.bat`。
4. 检查是否出现 `parallel contact plan active`、`overworld sublevels=65 landed=64` 和 `PHYSICS PASS`，并比较运行目录 `.sable/natives/` 中加载的库与编译产物的 SHA‑256。此联调用于验证游戏加载、并发碰撞及存盘，不用于计算整服加速比。

长测可保留相同的探针调用，按 [独立推进实验](../independent-tick-probe/README.md) 先后使用 `managed-physics-soak` 和 `managed-physics-recover`。两次运行目录都需要 `.solver-test-marker`，同时创建 `.double-decks` 和 `.repeat-drops` 可测试 128 块甲板和四轮落地。首次稳定后记录 `world/deck-ids.txt`，每次存盘检查点重新核对唯一标识和高度。恢复模式只读取存档中的甲板，要求 `SOLVER stable=128 restored=true`，并在 600 刻内再完成一次检查。核验时调用 `verify_managed.py` 并同时传入两次运行的目录名及 `--require-decks 128`。长测保留原有的 12000 刻和 600 刻时限，分别检查 30 条和 2 条 `NATIVE_AUDIT`。

短时连续碰撞测试使用全新的 `managed-physics` 测试副本。只把副本中 `FactoryPhysics.java` 的 `soak ? 12_000 : recover ? 600 : 210` 末项从 `210` 改成 `450`，在游戏目录建立空文件 `.repeat-drops`，设置 `RAYON_NUM_THREADS=8`。在第 200、300、400 和 500 刻核对全部甲板的落点，三次撤去地面后各存盘一次。再加空文件 `.double-decks` 可将甲板数改成 128，此时每轮应看到 `sublevels=129 landed=128`。检查六条 `NATIVE_AUDIT` 的原生方法同步标志、死锁数，以及 `PHYSICS PASS`、`CLOCK_PROBE DONE`、最终全维度存盘和进程退出。
