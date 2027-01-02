# 工厂独立推进实验

仅用于本地一次性测试存档。测试会放方块、改变区块强加载、传送实体、执行完整存盘并停止服务器。不要对线上或已有玩家存档运行。没有正式模组注册项，测试用 Gradle 禁用了 jar 任务。

## independent-dim 分支验证

`managed-*` 模式直接运行工厂模组的调度器，没有额外的计时线程。使用 Java 21、Minecraft 1.21.1、NeoForge 21.1.234、分支构建、Create 6.0.10、Sable 2.0.6 和相应依赖。独立实验使用 62 个顶层 JAR，模板里已有 10 座强加载测试工厂。每次复制同一模板到一个全新目录，监听 `127.0.0.1`，端口为 `0`。所有配置只作用于这份副本。

将本目录的构建文件和 src 复制到 `build/clock-probe`。例如，准备好 `build/clock-probe/trial01` 下的 mods、config、world、server.properties 和已接受协议的 eula.txt 后，在仓库根目录运行以下命令。日志文件名须与运行目录和模式对应。离线运行需要已有 Gradle 缓存。

```powershell
.\gradlew.bat --offline -p build/clock-probe -PprobeDir=trial01 -PprobeMode=managed-player runServer -x downloadAssets --console=plain *> build/clock-probe/trial01-managed-player.log
python tools/independent-tick-probe/verify_managed.py --jar build/libs/parallel-factory-dimension-1.8.8-alpha.3.jar trial01
```

核验脚本使用 Python 3.11 或更高版本，并读取本次主工程构建的 JUnit XML。一次可传入多个试验名。`--require-suite` 检查基础回归组，`--require-sable` 要求包含物理碰撞、两种锁回调、调度切换、跨世界访问和双人子层追踪。两个开关可以合用。加 `--baseline <同一整合包的对照日志>` 会按错误文本和次数比较新增错误。Gradle 退出码为零也可能伴随游戏内断言失败，脚本会检查模组散列、服务端退出和保存标记、探针完成标记、断言及各场景的日志。

| 模式 | maxThreads | 场景 |
|---|---:|---|
| managed-cpu | 6 | 工厂 A 的盔甲架更新忙等 100 毫秒，工厂 B 无额外负载。检查按钮、漏斗、主线程回调、异步读取、货运、实体传送和完整存盘。 |
| managed-saturated | 2 | 两座工厂各占用 100 毫秒，共用一个后台模拟名额。 |
| managed-mixed | 3 | 11 座工厂共用两个后台名额。两个阶段分别给重工厂添加 10 和 85 毫秒、轻工厂添加 1 和 2 毫秒忙等。 |
| managed-player | 6 | 进程内的 ServerPlayer 和模拟连接往返三次，经过服务端传送确认、移动、放置、开箱和槽位点击处理。核对区块包与发送事件、有人时的调度、卸载拒绝及回程位置。 |
| managed-players | 6 | 工厂模拟始终额外等待 95 毫秒。先记录无人时 60 个服务器刻，再让工厂主和一位受邀玩家往返三次。两人同一刻点击同一格并轮换先后顺序，工厂主每次先离开五刻，检查物品数量和最后一名访客离开前的调度。 |
| managed-login | 6 | 用服务器已有的 NeoForge 通道模拟同模组连接，实际调用 PlayerList 的入服和退出流程。检查从繁忙工厂退出再登录、离线期间撤销访客权限、返回主世界和背包保存。 |
| managed-respawn | 6 | 在工厂使用床后返回主世界，两次通过服务端重生请求替换玩家对象，分别验证允许和撤销权限两种结果。 |
| managed-login-independent、managed-respawn-independent | 6 | 开启有人工厂独立推进。每刻增加 85 毫秒延迟，验证工厂正在更新时退出、读档、床重生、撤权回退和连接归属。 |
| managed-residents、managed-residents-control | 6 | 两名玩家实际加入服务端玩家列表和连接循环。每轮测量 100 个服务器刻，工厂额外等待 95 毫秒。后缀 control 关闭有人工厂开关。检查移动、放置、开箱、三次同格取放、区块、时钟和统计命令。 |
| managed-residents-cpu、managed-residents-cpu-control | 6 | 与上一组相同，改用 95 毫秒 CPU 忙等。 |
| managed-residents-traffic | 6 | 两个玩家交替切换物品栏并排入 NeoForge 主线程回调。逐项检查执行顺序、回调时的槽位和最终积压。 |
| managed-residents-freeze | 6 | 在网络收到操作、服务器尚未处理它时冻结全服，核对操作保留、时钟暂停和独立调度恢复。 |
| managed-residents-sable | 6 | 在工厂内组装一个铁块，核对两人的子层区块包、地块接收者和广播次数。工厂主离开后，把过期 UUID 放回追踪名单，只有访客能收到。安装 BetterTPS 时还验证退出和重生清理对忙碌世界的交接。 |
| managed-access | 6 | 主线程在目标忙时读取实体、实体列表、红石和流体计划刻、区块与方块。确认等到目标释放，同时没有收回另一座工厂。 |
| managed-physics | 6 | 两座工厂和主世界各组装一个 Sable 物理铁块，核对原生碰撞、持续方块修改与存盘。每次修改另加一次受控物理回调，检查回调在该维度交回后由主线程按序执行一次，存盘后 edits 与 effects 一致。重叠计数只代表维度任务重叠，原生调用仍然串行。 |
| managed-physics-access | 6 | 工厂线程持有真实子层时，核对 15 条跨世界读取与 3 条定时扫描。另测组装当刻的序列化、机器计算、投影登记、跨世界索引和广播中途玩家退出。 |
| managed-physics-lock | 2 或 1 | 测试持有 Sable 物理锁时的服务器回调，以及主线程等待普通维度结束时的回调。每条路径各执行 12 次阻塞调用和 12 次提交。单线程对照关闭两个独立推进开关，只测普通维度。 |
| joined-ownership / managed-ownership | 1 | 分别关闭和开启独立推进。用两个空闲任务检测同一个下界、同一座工厂内的重叠。取消调用方 Future 后立刻进入保存屏障，验证实际任务结束后才能返回。检查卸载保护能在下一刻解除。 |
| isolated-ownership | 1 | 开启 isolatedFactoryTicks 及两个独立推进选项。验证下界和空闲任务留在主线程，无人工厂可并行，运行中注册跨维度供需后转到主线程，撤销后恢复并行。 |
| managed-physics-switch / joined-physics-switch | 2 | 分别开启和关闭独立推进，创建空工厂和已有结构的工厂。运行 `factory physics off` 后尝试组装，分别统计调用 lockPhysics 和进入锁内更新的次数，两座工厂均须零申请，悬空结构位置不变。独立推进组在冻结状态保存，关闭独立推进组在线解冻验证下落。 |
| managed-physics-restore | 2 | 复制上一次 managed-physics-switch 完整停服后的 world 到新测试目录。验证开关持久化、结构 UUID 和高度、两座工厂零申请，以及重新启用后继续下落和组装。 |
| managed-physics-resume | 6 | 在独立推进、主线程、普通维度工作线程之间切换，确认物理效果在下一次世界更新前恰好执行一次，检查 `late=0`。 |
| managed-physics-handoff、joined-physics-handoff | 6 | 在真实组装后的工厂上，8 个线程分 512 轮提交 32768 个任务，主线程同时排空队列。检查每个发送者的顺序、执行线程和总数。存盘前依次经过工厂、主世界、工厂、模拟的 Sable 物理效果、主线程传送队列和工厂，要求 ABCDEF 恰好执行一次。最后一个回调提交的读取必须在服务器主线程上完成，保存准备结束后工厂应空闲且可再次并行。joined 模式关闭两个独立推进开关。 |
| managed-physics-journal | 6 | 仅限 Windows 与 BetterTPS。用测试目录下独立的日志文件调用实际的 RollbackJournal.install，分别占用源和目标。持续占用应报告原始错误并保留两个文件，短时占用在观察到重试等待后解除，核对原子替换结果。 |
| managed-physics-reload、managed-physics-reload-async | 6 | 从服务器主线程或后台线程请求重载，检查 Simulated 末地海洋物理参数、失败后恢复、嵌套请求和工厂时钟。 |
| managed-physics-soak | 6 | 从空白平坦世界启动八座强加载工厂和主世界，运行 12,000 刻。每 500 刻完整保存，检查 Java 死锁、每个世界的进度以及修改数与回调数。 |
| managed-physics-recover | 6 | 从上一行正常停服后的存档副本重启。验证九个子层的 UUID、落点和最后一次方块写入，再运行 600 刻并复查。 |
| managed-pulse-local、managed-pulse-cross | 6 | 同工厂、跨工厂各测试 Create 红石请求器真实上升沿。核对箱内余量、包内物品、订单号数量、库存快照和请求器回执。 |
| managed-pulse-cold-local、managed-pulse-cold-cross | 6 | 供货端准备完成前发出脉冲，独立记录异步订单写入和设备确认时间。 |
| managed-pulse-cold-empty、managed-pulse-cold-missing | 6 | 验证已接空箱正常报告缺货，无同频供货端时等待有上限。 |
| managed-controls | 6 | 冻结、单步三刻、解冻、运行中卸载、重载、运行中停服，核对最后排入的两次修改。 |
| managed-restart-save、managed-restart-load | 6 | 先运行 save，关服完毕后复制它的 world 至新目录，再启动 load。验证强加载工厂在新进程中恢复时钟、计划刻和库存，撤销加载票后自动卸载并归还名额。 |
| joined-controls | 1 和 6 | 单线程回退和六线程关闭独立推进均使用逐刻等待模式。工厂结束更新后向主世界排入任务，再由它给工厂排入方块修改。卸载后读档检查金块、64 个物品和一次交接，停服时累计应有两次交接。 |
| managed-lifecycle、lifecycle | 6 | 分别启用和关闭独立开关，检查过热锁定、试运行、流体和按钮计划刻、卸载重载与物品守恒。 |

除关闭基础调度的对照组外，服务端设置 `enabled=true` 和 `independentFactoryTicks=true`。在 `managed-login`、`managed-respawn` 以及以 `-control` 结尾的双人对照组关闭 `independentPlayerTicks`。以 `-independent` 结尾和其余 `managed-residents*` 模式开启该项。旧版 `managed-player` 和 `managed-players` 使用未登记在玩家列表的测试对象，应始终走逐刻等待路径。

双人测试的网络线程通过进程内通道把游戏包交给 `Connection`，初始登录从握手结束后开始。独立组还会通过实际使用物品包启动时空齿轮，在蓄力期间完整存盘，验证返回落点，再让访客在一批已排入的操作之间传走并验证旧操作取消。主动等待次数只统计性能测量窗口里主线程在目标维度更新期间调用 `acquire` 的次数。P95 为服务器相邻两刻间隔。不要用这些数字推断磁盘、网络或其他锁完全没有等待。

两种 `physics-handoff` 测试还会写入工厂专用的 `clock_probe_marker.dat`。先设置版本 1，在该工厂的 `ServerLevel.save` 入口改为版本 2 并重新标脏。默认应在服务器线程上生成两次快照，设置 `overlapFactoryDataWrites=false` 后应只生成一次。两组都要求保存返回后立即从压缩文件读到版本 2。

在 `SavedData.save` 和维度保存入口分别提交读取，要求立即在主线程完成且工厂未交给工作线程。另测试直接保存单维度及在完整保存的维度回调中注入一次异常。探针要求异常传出，正常和异常退出后均恢复原有调度，记录 `SAVE_OWNER`。

在隔离测试目录中创建空文件 `.measure-factory-saves` 并启用 `overlapChunkWrites`，可在 `managed-physics-soak` 中追加 16 次完整存盘。从模拟第 520 刻到第 820 刻每隔 20 刻一次，按关闭、开启、开启、关闭的顺序重复四组。日志 `PAIRED_SAVE` 的 `elapsedUs` 是完整调用耗时，单位为微秒。测试仅临时改变内存中的设置。

`managed-physics-access` 使用 Sable 2.0.6、Create Simulated、Offroad 和 Aeronautics 1.3.2、Aeronautics Toolgun 0.3.6、Automated Logistics 0.4.5、Sable Photomancy 1.0.1、Sable Cleanup Tools 0.3.0 和 Synaxis 1.5.0。BetterTPS 追踪测试覆盖 1.0.1.0 和 1.0.1.0-solver-test.2。

- 组装铁块的同一刻就调用序列化，检查实时边界与保存边界。工具枪、图纸、清理工具、物理杖、自动物流和 Photomancy 的 15 条 `PHYSICS ACCESS` 都要有实际读取且 `early=0`。三条定时扫描应为 `deferred=true`。失效碰撞和驱动记录要移除，交接后碰撞恢复，驱动只推进一次。Synaxis 保留忙碌维度的更新，空闲后处理完毕。
- 检查拖拽坐标快照独立、失效拖拽被撤销、广播只在主线程发一次。三条 `PHYSICS ROSTER` 分别覆盖全服、同维度、范围广播，均应为 `stable=true remaining=2`。另检查把手同步包的 UUID 快照和图纸队列。
- 用 8 个线程对 Photomancy 的锁表和待处理状态表各写入 4096 个测试键，检查内外层数据。另验证 2048 个投影登记、忙碌期间的扫描保留和 1024 次揭示状态同步。气球热空气计算共检查 80000 次，同时验证 Offroad、Simulated、螺旋桨、钻头和磁石计算使用的临时对象。
- `PHYSICS INDEX` 使用 4 个真实世界作为键，在隔离的管理器实例上重复 1024 轮。磁铁和配对调用实际登记逻辑，约束恢复、已观察容器和区块状态直接执行对应索引操作。逐轮核对表大小和取值，五项不一致计数和异常数都应为零。

长测使用全新的平坦测试世界，保持至少八个工厂名额。第一次运行写入 `world/clock-physics.tsv`，正常停服后将整个 `world` 复制到另一份相同模组、相同配置的测试目录，运行恢复模式。两次运行必须使用独立的 JVM。可选的 [并行求解器场景](../sable-solver-experiment/REPRODUCE.md#neoforge-联调) 还会核对 64 或 128 块甲板的身份和高度。启用四轮落地和求解器跟踪时，在同一条核验命令中传入两次运行的目录名，按甲板数添加 `--require-decks 64` 或 `--require-decks 128`。此检查要求并行求解器日志、三次下落中存盘、全部原生接口检查、落地和重启记录均匹配。

重载组使用测试资源 `data/clock_probe/end_sea/reload_probe.json`，仅指向该组工厂。先让一次资源包选择受控失败，确认上次数据仍在。再调用 `MinecraftServer.reloadResources`，在 Simulated 开始遍历定义时记录工厂是否仍在忙，读取前后都应得到完整数据。最后从等待服务器回复的工厂回调内发起嵌套重载，要求立即收到失败结果且工厂继续推进。用 `--require-reload` 单独核验两份日志。重载会重新解析配方和战利品，`--baseline` 也要使用执行同样次数重载的对照日志。

每项使用新目录，不要在两个模式之间共用已经写过的存档。测试用服务器没有真实图形客户端，无法验证公网抖动、客户端预测或其他模组对同一玩家的操作。

可选的旧配置回归通过 `--compat` 传入独立的 `simulated-live` 测试日志，`--compat-baseline` 传入该测试工程自己的对照日志。测试目录名应与日志文件名（不含扩展名）相同。此组需要已有十座工厂、十套机械手设备的专用测试存档副本。空白存档不包含所需设备，已经运行过动态维度用例的存档还会多出第十一座工厂。两者都不能充当初始条件。测试使用不含两个独立运行开关的旧配置，预期启用常规并行。

## 旧实验说明

以下为 1.8.7 与早期时钟实验的历史方法。当前探针引用分支新增接口，重跑历史版本需配套当时的探针。旧实验从 DimensionSelection.secondary 的返回值移除两个测试工厂。每个工厂有独立的计时线程，周期目标 50ms，调用已有 tickLevelsTimed 和工作线程池执行。前一个工厂 tick 返回后才派发同一工厂的下一刻，超时不补跑。主世界、下界和末地仍走原有更新顺序。

每一组用同一模板的新副本，独立目录位于 build/clock-probe。模组及配置与本机隔离项目 build/simulated-live/schedule187two 一致，修改 maxThreads 为相应线程数，服务器仅监听回环地址并使用随机端口。启动参数为 Gradle 的 -PprobeDir=<新目录> -PprobeMode=<模式> runServer。程序要求可新建工厂的测试账号，测试 UUID 在源码中固定。

- both 模式在工厂 A 的 LevelTickEvent.Pre 内模拟耗时，工厂 B 无额外耗时。首次试验没有红石、下界间隔及额外实体的观测，后续源码已添加。
- entity 模式将 A 的延时移到实际盔甲架实体更新事件。工厂 B 无额外耗时。
- saturated 模式在 A、B 两个工厂的 LevelTickEvent.Pre 中都增加延时。测完两阶段停止。
- cpu 模式沿用实体更新事件，用单线程忙等约 100ms，其他模式用 parkNanos 占用工作线程约 100ms。两种方式均无法模拟真实机器的内存访问、Sable 全局锁或所有模组负载。
- 每次启动先用原有调度采样约 5 秒，再经过 60 个服务器 tick 的恢复期，改为独立推进采样约 5 秒。采样计数以 LevelTickEvent.Post 为准，结束计入最后一刻收尾时间。相邻阶段没有重置漏斗内部冷却，因此单次搬运量可能相差一件。
- 阶段 3 在独立推进时加入本模组货运终端、物品读取、盔甲架传送和一次 saveEverything(false,true,true)。idleWhileBusy 使用与 Create 仪表相同的 submitIdleLevel 接口执行方块状态只读探针，不表示实际发起 Create 订单。
- early 表示本次工厂 tick 通过 deferToServerThread 提交的观测回调在该 tick 的 Post 探针前执行。clockJumps 是相邻两次观测的游戏时间差大于 1 的次数。netherMedianMS 从主世界的 Post 事件量到下界的 Pre 事件，包含调度和两次事件之间的其他工作。
- lifecycle 模式单独使用常规调度。要求待测包支持独立模拟时钟。检查锁定 40 刻、低速与半速试运行、按钮经过 7 刻后手动卸载、离线至少 40 刻再加载、余下 13 刻及漏斗库存。成功时打印 LIFECYCLE PASS 和 DONE。
- 测试模组本身不隔离游戏时钟、网络、卸载和存档生命周期，计时取决于待测工厂包。没有真人客户端或长期稳定性测试。不要将实验逻辑移入正式模组直接使用。
