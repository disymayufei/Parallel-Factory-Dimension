# 方块实体更新与配方上下文回归

这是一个独立的 NeoForge 21.1.233 开发服。主项目不引用这里的源集，测试工程也不打包 JAR。探针会建造测试结构、创建工厂、设置强加载、调整游戏规则并在结束后关闭测试进程。只在专用空目录运行。

## 环境

1. 在此目录下创建 `run/mods`，放入待测的并行工厂模组、Create 6.0.10、Polymorph 1.1.0+1.21.1、Create Lazy Tick 2.7.29-hotspot.3-6.0.10、Create BioTech 2.2.1.1-stability、Ponderer Lib 0.1.3、Sable Photomancy 1.0.1、Create Connected 1.3.3-mc1.21.1、Create Additional Logistics 1.4.5、对应依赖和需要复现的性能模组。对照时只替换并行工厂 JAR。保留相同的模组配置。每次运行使用唯一的 `-Plabel`，生成的世界名为 `test_<label>`。
2. 在 `run/config/dimparallel.properties` 启用 `enabled=true`、`independentFactoryTicks=true`，关闭 `isolatedFactoryTicks` 和 `independentPlayerTicks`。给独立工厂保留足够的工作线程。测试使用 `maxThreads=-1`，JVM 使用 `-XX:ActiveProcessorCount=12`。如需限制模组注册并发，可在隔离服的 `config/fml.toml` 设置 `maxThreads=1`。
3. 自行阅读并接受 Minecraft EULA 后准备测试服 `eula.txt`。在 `run` 创建空文件 `.tick-test-only`，并按下方设置 `run/server.properties`。测试服不能包含正式存档或玩家数据。
4. Gradle 编译使用 JDK 21。可通过 `-PprobeJava=25` 选择 JDK 25 运行服务端。确保两个 JDK 都能被 Gradle 工具链发现。首次运行需要已缓存的依赖或网络访问。

```properties
server-ip=127.0.0.1
server-port=0
enable-query=false
enable-rcon=false
view-distance=3
simulation-distance=3
level-seed=654232040
level-type=minecraft:flat
generate-structures=false
difficulty=peaceful
spawn-animals=false
spawn-monsters=false
spawn-npcs=false
sync-chunk-writes=false
```

下面的 PowerShell 命令在仓库根目录运行。`run/` 和 `*.log` 均被 Git 忽略。捕获日志时使用 UTF-8。

## 配方上下文和更新顺序

```powershell
$dir = 'integration-tests/block-ticks'
.\gradlew.bat -p $dir runServer '-PprobeJava=25' '-Plabel=life_new' '-Pprobe.mode=life' '-Pprobe.recipes=true' '-Pprobe.clock=true' '-Pprobe.failedRecipe=true' '-Pprobe.bio=true' *> life_new.log
```

主世界和 8 个独立工厂分别创建 1,152 个信标和 7,300 个检查更新顺序的对象。每个维度验证 158 轮，覆盖本轮新增下轮移除、重新绑定、移除后恢复、漏斗两次唤醒。独立工厂必须真的在工作线程执行。探针在实际信标更新函数入口核对 Polymorph 返回的对象。各维度分别比较前 100,000 次，并检查完整窗口的每一次调用。后台工厂推进节奏会影响实际信标回调数。

候选包使用 `-Pprobe.clock=true` 复测时钟请求。先检查空队列、无关坐标、同一坐标不同维度、过期清理、重复请求和回调顺序，再让 8 个线程竞争 64 条请求并并发处理 4,096 条独立请求和同等数量的重复提交。开启 `-Pprobe.failedRecipe=true` 还会在正常测试完成后运行单个故意抛错的机器，要求原异常仍然上报且机器上下文已清空。保持隔离服的 `removeErroringBlockEntities=false`，探针会接住这次测试异常。

同时给两组加 `-Pprobe.bio=true`，用实际的 BioTech 事件处理器对拟态死亡和手术台超时路径进行交错写入。用独立线程在遍历两条本地记录之间插入另一维度的记录。原包需在两个方法内分别复现并发修改异常。候选包各重复 256 轮，核对取消、超时与卸载行为。另用 8 个线程在掉落物快照表内测试 16,384 次存取。探针不在这些后台线程访问世界。

对照 fix19 时去掉 `-Pprobe.clock=true`、`-Pprobe.failedRecipe=true`。只在原包对照中添加 `'-Pprobe.expectRace=true'`。此时探针要求复现至少一次上下文错误。候选包必须使用默认条件，错误数为零才通过。

在启用了默认坐标缓存的候选包上，可以单独加 `-Pprobe.verifyRemoval=true` 检查缩短后的移除路径。生命周期测试在每个维度核对即时移除与恢复、其他模组直接改写更新器、换绑另一台同位置机器后清空两个旧引用。性能场景会在计时区间外统计命中数并核对移除状态。fix19 没有这条路径，整包性能对照两边都省略此参数。

另外可在标记过的空测试目录里单独使用 `-Pprobe.mode=life` 和 `-Pprobe.failedStop=true` 检查异常停服。探针会在一个独立工厂执行时主动抛出 `PROBE_EXPECTED_STOP_FAILURE`，本次进程预期会生成崩溃报告。要求日志在异常之后依次出现 `Stopping server`、`Saving worlds`、`All dimensions are saved`，没有 Watchdog 或区块保存失败。此测试不会输出正常的 `PROBE_PASS`。

额外加入 `-Pprobe.verifyOwner=true` 时，在生命周期测试通过前核对配方槽已经绑定实际服务器线程，并且在两个更新之间没有遗留机器引用。此参数只适用于提供了主线程配方槽的候选包。

## 库存桥和胶片打印机

使用相同的模组和配置，先放入 fix19，再替换成候选包。给每次运行分配新标签。下面的 `pin` 和 `alloc` 选项用于 Windows x64 + HotSpot 的周期和分配计数，在其他系统上不支持的选项可以省略。每次都在新建世界中运行。

```powershell
$film = @('-PprobeJava=25', '-Pprobe.mode=life', '-Pprobe.film=true', '-Pprobe.testEncoding=true', '-Pprobe.pin=true', '-Pprobe.alloc=true')
.\gradlew.bat -p $dir runServer @film '-Plabel=film_old' '-Pprobe.expectRace=true' *> film_old.log
# 在测试服关闭后切换到候选包
.\gradlew.bat -p $dir runServer @film '-Plabel=film_new' '-Pprobe.verifyEncoding=true' *> film_new.log
```

- 探针在真实库存桥的递归保护内暂停另一条线程，检查同一时刻另一座桥仍返回 1,152 个槽位，同线程递归返回 0。原包应复现跨线程错误返回 0。工作线程只进入递归保护，不读写世界。
- 打印机连接实际库存桥，桥下接可逐次计数的 NeoForge 物品处理器。每次刷新核对 24 行需求，包括不同命名组件。预热 100 次后计时 320 次，计时覆盖 `forceMaterialSnapshotRefresh`，不含测试断言。用 `PROBE_FILM` 比较快照哈希、耗时、周期、分配量、取槽次数。只比较该方法，不能据此推算整个世界每刻耗时。
- 核对读取异常后的恢复、68 种物品变体的计数、整数饱和、两行清单和 8,193 格容器的处理。最后清空库存再补料，调用实际支付接口从 7 个铁锭取走 4 个，核对剩余 3 个，另 18 个有名称的铁锭不变。以 `PROBE_PASS film` 和没有 `PROBE_FAIL` 为准。
- 两组都添加 `-Pprobe.testEncoding=true`，检查修改快照副本、显示堆叠数、蓝图主题和库存组件后的结果，在恢复数据后核对哈希与原值相同。仅在候选包上加 `-Pprobe.verifyEncoding=true`，另查编码复用和失效时清除。加长测试时同时给两组增加 `-Pprobe.filmWarm=1280`、`-Pprobe.filmSamples=3200`。正反顺序各跑一次。

## Additional Logistics 动力网络

使用两个新建测试世界分别运行原包和候选包。链路测试和方块种类测试各自独立，每个进程单独使用新的标签。

```powershell
$drive = @('-PprobeJava=25', '-Pprobe.mode=life', '-Pprobe.kinetic=true', '-Pprobe.pin=true', '-Pprobe.alloc=true')
.\gradlew.bat -p $dir runServer @drive '-Plabel=drive_old' '-Pprobe.expectRace=true' *> drive_old.log
.\gradlew.bat -p $dir runServer @drive '-Plabel=types_old' '-Pprobe.expectRace=true' '-Pprobe.kineticMatrix=true' *> types_old.log
# 在测试服关闭后切换到候选包
.\gradlew.bat -p $dir runServer @drive '-Plabel=drive_new' *> drive_new.log
.\gradlew.bat -p $dir runServer @drive '-Plabel=types_new' '-Pprobe.kineticMatrix=true' *> types_new.log
```

- 先在两个工厂的相同坐标登记更新，再模拟另一个线程在复制和清空队列之间提交更新。分别核对 `PROBE_KINETIC_QUEUE` 中两次处理的数量。旧包预期为 1、0，候选包为 2、1。
- 另外检查三轴、垂直邻接、断开和重连。计时只覆盖 `walkBlocks` 对 240 节直轴的遍历，预热 800 次、测量 4,800 次。每次都验证访问集合和端点顺序。比对 `PROBE_KINETIC_SWEEP` 的端点数和两个校验值，再看平均耗时、周期与分配量。此调用位于服务器事件处理，不计入下方方块实体测试的节省量。
- `-Pprobe.kineticMatrix=true` 单独检查已注册的直轴和齿轮三轴连接，并核对柔性轴的六面连接、转弯和颜色限制。检查 `PROBE_KINETIC_MATRIX` 的覆盖数与两组 `PROBE_PASS kinetic matrix`。

## 整包性能对照

```powershell
$opts = @('-PprobeJava=25', '-Pprobe.warm=600', '-Pprobe.samples=2400', '-Pprobe.rate=20',
          '-Pprobe.chunks=12', '-Pprobe.cold=8', '-Pprobe.workers=6', '-Pprobe.flow=true')
.\gradlew.bat -p $dir runServer @opts '-Plabel=base1' *> base1.log
```

按原包、候选包、候选包、原包的顺序运行，依次替换 `run/mods` 里唯一的并行工厂模组、标签和输出日志文件名。Windows x64 可给所有组都加 `'-Pprobe.pin=true'` 和 `'-Pprobe.core=4'`，固定主线程并使用 `QueryThreadCycleTime` 读取各线程 CPU 周期。默认不使用 Windows 计数器。

```powershell
python integration-tests/block-ticks/analyze.py candidate1.log candidate2.log --baseline base1.log base2.log
```

每个主世界区块铺设同一组传送带、传动轴、置物台、合成器、漏斗、溜槽、风扇、打包机、储罐等机器。8 个外围区块已登记但不进入模拟范围。每 100 刻向每个活动区块的 32 条独立溜槽各放入 32 个铁锭，检查上轮输入和输出。放料、验收和统计排在计时区间外。每个工厂另行放置 3 个区块的机器。保持相同的预热长度、采样长度和模组配置。先确认 `PROBE_PASS`、输送总量、登记数、活跃数及工厂数，再看统计。

## 核对外部负载

在 Windows x64 固定主线程的整包试验中，所有组都可加 `-Pprobe.load=true`。探针每 10 刻在计时范围之外读取系统与测试 JVM 的 CPU 时间差，用系统非空闲时间减去测试 JVM 的用量，按机器总 CPU 时间折算。此模式与下方同进程试验互斥。可同时给所有组加 `-Pprobe.alloc=true`，通过 JDK `ThreadMXBean` 记录每次方块实体更新期间该线程分配的字节数。该计数不代表存活堆大小。

```powershell
python integration-tests/block-ticks/match_load.py candidate1.log candidate2.log --baseline base1.log base2.log
```

脚本同时列出未筛选的全部样本和相近负载的样本。按每对进程中对应的 10 刻窗口配对。外部 CPU 使用率均不高于 35%，相差不超过 6 个百分点。匹配不足 35% 的一对进程只显示单独结果。筛选不查看游戏耗时。核对每次实际 Create 更新次数和铁锭输送总量。线程频率变化、温度和 JIT 差异仍可能影响结果。

可选参数 `--require-lower matched` 要求相近负载下的主世界、单工厂和折算总量的平均耗时与 CPU 周期均下降。没有合格的配对时脚本也会返回失败。`--require-lower all` 对未筛选的全部样本执行相同检查。P95 和分配量单独展示。应在测试前选定条件，保留所有日志，结合多轮正反顺序对照判断波动。脚本只比较数据，不会部署或重启服务器。

双进程复测时，两个不同的空工作目录可以分别命名为 `twin_A1` 和 `twin_B1`，并都放置 `.tick-test-only`。在各自目录直接运行独立的测试 JVM，分别传入 `-Dprobe.peer=twin_B1` 和 `-Dprobe.peer=twin_A1`。双方只在建造场景前等待对方就绪，最多等待 25 秒。每组使用新目录和相同堆设置，复测时对调两个主线程的逻辑核。核对 `PROBE_WARMED` 至 `PROBE_PASS` 的实际重叠时间。这时“外部 CPU”包含另一套服的开销，应单独列出整段结果。

## 生存 1 服修复包的对照参数

最终的对照在不同目录启动两个独立 JVM，保留各自原始日志。使用相同的依赖、相同的模组配置和空世界模板，两边仅替换并行工厂模组。以下为单个进程的参数示例，示例进程工作目录为 `twin_l6A1`，世界参数为 `--world test_l6A1`。第二个进程使用目录 `twin_l6B1`、世界 `test_l6B1`、对端 `twin_l6A1` 和逻辑核 6，第一条性能数据之前两边必须都通过 `PROBE_PEER`。进程内的 `probe.peer` 依赖当前工作目录为 `twin_标签`，两个目录必须在同一父目录下。Gradle 默认的 `run` 工作目录只适合上面的分时对照。

```text
-Xms1536M -Xmx2560M -Xlog:gc -XX:ActiveProcessorCount=12
-Dprobe.mode=bench -Dprobe.warm=480 -Dprobe.samples=1520 -Dprobe.rate=20
-Dprobe.pin=true -Dprobe.core=4 -Dprobe.load=true -Dprobe.alloc=true
-Dprobe.chunks=12 -Dprobe.cold=8 -Dprobe.flow=true -Dprobe.workers=6
-Dprobe.peer=twin_l6B1
```

分别测试 6、8 个工厂，每种规模先测四对。固定主线程时每对交换或平衡逻辑核。按同规模分别运行核对程序。补测时沿用相同的负载和新的目录名，并把全部补测结果和初次结果一起比较。检查每对 `PROBE_WARMED` 到 `PROBE_PASS` 的时段重叠率，要求至少 90%。折算分配量也要下降。单独记录 P95 和各对的差异，不能只挑最好的进程。

```powershell
$lab = 'build/sable-safety/tick20'
$baseline = 1..4 | ForEach-Object { "$lab/l6A$_.log" }
$trial = 1..4 | ForEach-Object { "$lab/l6B$_.log" }
python -B integration-tests/block-ticks/match_load.py @trial --baseline @baseline --require-lower all
python -B -m unittest discover -s integration-tests/block-ticks -p test_match_load.py
```

## 在同一个 JVM 内核对效果

```powershell
.\gradlew.bat -p $dir runServer @opts '-Plabel=paired1' '-Pprobe.cross=true' '-Pprobe.seed=131' *> paired1.log
python integration-tests/block-ticks/analyze.py paired1.log
```

只对已安装候选包的隔离服开启此项。测试替身在启动时核验 Polymorph 旧字段和新线程局部槽均能通过原 API 读写。然后以 10 刻为一段，每 40 刻随机选择 ABBA 或 BAAB，交替使用原共享字段和线程局部槽。共享字段会重新引入竞争，测试服必须完全隔离。工厂计时跨过切换点的样本只进入全程总数。这个试验只切换配方上下文的读写方式，时钟请求和线程调度始终使用候选包逻辑。完整收益须另做整包对照。

探针计时覆盖整个 `Level.tickBlockEntities`。每个工作线程独立计时，按工厂数量折算每个主世界刻对应的总工作量。线程耗时可以重叠，合计值不能当作 MSPT。95% 区间按 40 刻一组做 5,000 次配对重采样，描述这一测试环境的波动。不要把压测结果直接换算成正式服 TPS。
