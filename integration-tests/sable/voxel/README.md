# Sable 物理并发回归测试

使用独立空白存档。测试会创建八个工厂、强加载区块、组装一个铁块并在完成后停服。请勿在正式存档运行。

1. 在本目录的 `run/mods` 下放入工厂模组、Sable 2.0.6 和 Create 6.0.10。可选装一个版本的 SableBetterTPS。使用测试服自己的 EULA 配置，在 `server.properties` 设置 `server-ip=127.0.0.1` 和 `server-port=0`。
2. 在 `config/dimparallel_factory.properties` 设置 `enabled=true`、`maxThreads=8`、`independentFactoryTicks=false`。探针按服务器刻检查所有工厂的结果，需要每刻等待维度完成。仓库根目录运行 `gradlew.bat -p integration-tests/sable/voxel runServer`。可以用 `-PprobeDir=绝对路径` 指定独立测试目录。
3. 检查 `VOXEL_READY levels=8`、三条 `VOXEL_LAMPS`、`PHYSICS_CHECK` 的四项错误数均为零、下列并发检查、`PHYSICS_SAVE_PASS`、`PHYSICS_WHEEL_PASS`、`VOXEL_PASS` 和最终全维度保存记录。即使服务端崩溃，Gradle 也可能报告构建成功。

先检查红石灯断电后的计划刻与熄灭时间。每座工厂随后在维度工作线程上运行 20,000 组独立的惯量、浮力矩阵、角速度和矩阵内积计算，分别与解析值或主线程串行结果核对。再按不同顺序遍历原版非动态方块状态，逐一检查质心和两种碰撞判定。最后检查维度物理参数表的运行时类型，并在真实子层上对照反作用轮嵌套回调和串行调用的角动量。

使用 Python 3.11 或更高版本可在仓库根目录批量核验。将控制台日志放在同名运行目录旁，例如 `build/tests/voxel01.log` 对应 `build/tests/voxel01/mods`。以下命令检查实际装载的工厂 JAR 散列、全部标记、附属模组测试和最后一次存盘。若同时提供原版 Sable、正式版 BetterTPS 和实验版求解器的体素及 JNI 日志，可以加 `--require-matrix` 检查六组是否齐全。

```powershell
python integration-tests/sable/verify.py --jar build/libs/parallel-factory-dimension-1.8.8-alpha.3.jar build/tests/voxel01.log
```

## 并发检查

- 强加载刚生效时，区块可能还在等待实体数据。第 39 刻开始等待八个区块都满足原版计划刻的实体加载和区块模拟条件，超过 600 刻即失败。`extraTicks` 是这段等待时间。此后按测试刻计时，第 40 刻通电，第 44 刻断电，第 46 刻检查熄灯计划已排队，第 56 刻检查灯灭且计划已消耗。
- `STEP_ISOLATION` 在主世界物理步内让另一维度的工作线程修改方块。另一维度应立即更新质量、唤醒物体，`deferred` 和 `crossQueued` 都应为 0。本维度保留延迟唤醒，失效对象跳过。单独注入一次可识别的异常，检查上下文恢复为 `restored=true`。
- `STEP_CONTACTS queued=8192 expected=8192` 和 `STEP_OBJECTS replayed=8` 检查同一场景内八个 Java 线程并发调用实际唤醒入口。探针在调用原生步进之前构造重叠，真实 JNI 碰撞另由上级目录的 Rapier 探针验证。
- `MATERIAL_RELOAD previous=true published=true preserved=true` 检查材料重载期间仍能读取旧表、成功后整表发布、中途失败后保留旧表。`MATERIAL_WRITES added=256 snapshots=stable` 检查并发新增与旧快照遍历。
- `TRACKING_CHECK globalReads=0 stale=false` 检查子层广播、地块区块接收者查询和清理失效玩家时，工作线程没有查全服玩家表。双人收包、离开维度和并发退出检查见[独立推进实验](../../../tools/independent-tick-probe/README.md)。

## 附属模组与存盘

第 63 刻在 Post 事件之前提交物理效果并调用完整存盘，检查存盘返回时效果已经执行一次，再次清空队列也不会重复执行。独立推进模式由 [managed-physics](../../../tools/independent-tick-probe/README.md) 另测。

第 70 刻在组装完成后立即检查铁块的实时边界和序列化边界。两者均须覆盖从 `(7, 86, 7)` 到 `(8, 87, 8)` 的单位立方体，输出 `PHYSICS_BOUNDS_PASS`。只安装 Sable 2.0.6 和 Create 的对照服在组装当刻写出全零边界，下一刻才恢复正常。

可选装 Create: Escalated 1.3.1，或 Create Big Cannons 5.11.6 / 5.11.7 加 Ritchie's Projectile Library 2.1.2。安装火炮模组时，测试会在临时工厂引爆游戏内炮弹。在测试目录的 `config/createbigcannons-server.toml` 中设置以下参数以消除引信随机性，保留默认开启的 Sable 碰撞引爆选项。

```toml
[munitions.fuzes]
impactFuzeDetonationChance = 0.0
impactFuzeDurability = 3
inertiaFuzeDetonationChance = 1.0
inertiaFuzeDurability = -1
```

`AddonProbe` 在没有原生锁的受控物理步中调用 Sable 的 Java 碰撞入口，使用真实方块和回调。检查 `WALKWAY_PASS` 或 `SHELL_PASS` 与已装模组相符。两种回调都不能加载缺失区块。火炮测试还从两个异步任务触发撞击，检查引信耐久从 3 降至 1，步进中实体保持原值。随后测试替换同位置的炮弹和重复撞击。

安装火炮模组时另有真实 Rapier 下落场景。第 64 刻放置带惯性引信的炮弹，第 70 刻确认炮弹仍在并在其上方 12 格组装铁块。第 150 刻检查炮弹已消失并输出 `SHELL_DROP_PASS`。

## 2026-12-20 回归记录

Windows x64、Java 21、NeoForge 21.1.234。在修复前的工厂模组上，使用 `solver-test.2` 复现了 `MassTracker$1.apply → Int2ObjectOpenHashMap.computeIfAbsent → rehash` 数组越界，服务器报告 `Exception ticking world`。同轮 160,000 组计算中，惯量、浮力矩阵、角速度和矩阵内积各出现 6,373、8,573、2,727、1,756 次偏差。次数受线程调度影响。

修复后分别使用 Sable 原生库、SableBetterTPS 1.0.1.0 和 `solver-test.2`。每轮八个线程，160,000 组计算零偏差，212,040 次方块状态检查和反作用轮回调均通过。开启独立推进的[并行求解器联调](../../../tools/sable-solver-experiment/REPRODUCE.md#neoforge-联调)另用新存档和 62 个模组包，128 块甲板连续四轮落地，三次下落中存盘，主世界与两个工厂的碰撞检查通过。

这是短时无人压力测试，不能据此推算实际崩溃概率。批量创建工厂时部分轮次有 41 至 45 刻的落后提示。整合包中已有的战利品表、标签、配方错误和新建平坦世界的空生成设置提示仍在。

### 附属模组复测

修复前，Escalated 1.3.1 在 Sable 2.0.6 的 Java 碰撞入口抛出 `AbstractMethodError`。Create Big Cannons 5.11.6 同样只实现了旧签名。5.11.7 已适配新签名，但缺失区块检查失败。另在关闭独立推进时复现完整存盘返回后仍有一个效果等待 Post。

修复后，Escalated 1.3.1 分别搭配火炮 5.11.6 和 5.11.7，在 `solver-test.2` 上通过附属模组回调、存盘、真实下落与八工厂回归。5.11.7 另在不装 BetterTPS 时通过回调与存盘测试。独立推进的 62 包测试不含这两个附属模组，主世界和两座工厂共 1,044 次受控回调均与修改次数及顺序匹配。两组测试中分别有 49 刻、40 刻的落后提示，未对性能进行归因。
