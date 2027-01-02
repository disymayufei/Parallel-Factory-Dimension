# 整合包并发检查

用 Python 3.11+、JDK 21 和 ASM 9.8 的 core、tree、analysis 组件离线运行。以下命令从项目根目录执行。先生成当前工厂模组的 `build/classes/java/main`，将待查目录、崩溃报告和 ASM 类路径分别赋给 `$mods`、`$cr` 和 `$asm`。

```powershell
python tools/concurrency-audit/inventory.py $mods $cr build/audit
javac -encoding UTF-8 -proc:none -cp "$asm" -d build/audit tools/concurrency-audit/Scan.java
java -Xmx2g -cp "build/audit;$asm" Scan build/audit
python tools/concurrency-audit/reach.py build/audit
$cp="build/audit;build/classes/java/main;$asm"
javac -encoding UTF-8 -proc:none -cp "$cp" -d build/audit tools/concurrency-audit/Verify.java
java -cp "$cp" Verify build/audit src/v1_21a/java/cn/disy920/dimparallel_factory/mixin/SharedTablesMixin.java
python tools/concurrency-audit/report.py build/audit
```

- `inventory.py` 的 `--server` 接受服务端 mods 目录或含 mods 的 ZIP。可重复使用 `--extra` 指向其他本地目录，仅补充清单中未能匹配的候选版本。报告文件名有时会截断，同 ID 和版本也可能来自不同构建。
- `Scan.java` 静态读取 class，不加载被扫描的类。它扫描静态赋值、部分集合与数组操作、原生方法以及若干等待操作。字段来源由 ASM SourceInterpreter 追踪，另有常见视图、迭代器和类型转换的传播规则。
- `reach.py` 以事件订阅、注入、方法名及参数描述符构造可能入口，包含 lambda 目标。同名重载合并。锁提示依据方法标志和线性 monitor 指令计数。分支、回调、虚调用、反射、运行时 Mixin 组合、脚本和原生库都需要其他证据。单例内部状态及间接别名可能漏检。
- `Verify.java` 在原 class 副本上应用 SharedTablePatches，并运行 ASM BasicVerifier。它要求样本覆盖所有共享表标记类，缺少目标时会报告缺项。它不模拟完整 ModLauncher，也不验证每个游戏功能。
- `report.py` 对比标记类、模组 ID 和配置，输出静态 HTML 及 CSV。归档和内嵌依赖均按出现次数计数。工作目录的 sources.tsv 和 inventory.json 含本地路径，分发时只使用导出的 ZIP。
- `review.json` 将复核分组绑定到文件 SHA-256。文件更新后需要重新评估。分类依据是候选调用点，不能据此确认其他调用路径都安全。
- `BatchProbe.java` 等测试源供临时的 flush_probe 测试服使用。它们会改变测试存档，不要装到正式服务器。预先加载十个工厂维度，在第 64 个服务器 tick 向 Aeronautics 各添加一条任务。第 65 个 tick 开始时核对归属，避免同一 Post 事件回调顺序造成误报。还会检查多种运行时字段类型。
- `CarpetProbe.java` 开启刷怪统计并在统计中创建第十一个工厂。`AssemblyProbe.java` 在 Sable 真实搬运方块期间用回调测试两个世界的物品生成。`TrackerProbe.java` 检查 ServerWarashi 采样栈所属线程。`DrillProbe.java` 比较 Create 钻头刷石算法在服务端串行调用与工厂并发调用下的输出。
- 测试旧构建时可设 JVM 属性 `probe.oldBuild=true` 跳过新字段断言。如果需要在旧版 Carpet 崩溃路径之外检查其他项目，再设 `probe.skipTracking=true`。正式验收两项均关闭。检查所有 PASS、FAIL、异常和存盘完成记录，Gradle 的退出状态无法单独证明服务器跑完。

## 1.8.6 扩展检查

- `report.py` 还导出 `waits.csv` 和 `singletons.csv`。单例筛选要求类里存在本类类型的静态字段，保留可能的调用链和入口未知的实例写入。检查时要进一步区分哨兵对象、共享实例、按世界创建的实例与客户端调用。
- `OptionalProbe.java` 在临时存档调整时间并放置发酵箱，检查座椅初始化、歌单发布、家具请求和蝙蝠日期。后两项资源回调使用内存数据。测试不向资源服务下单。
- `SingletonProbe.java` 仅用于包含 FTB Ultimine、FTB Quests、Fast Leaf Decay、Simple Tomb 和 Framework 的临时测试服。会放置并破坏原木、构造测试玩家和触发物品回调。只把实际玩家连接的出站发送替换为空实现，避免访问真实客户端。
- `release186.py` 用于核验本次归档，依赖 `build/audit_full` 的扫描结果和 `build/simulated-live` 下的 extra186base、extra186final、extra186second 三组留存记录。旧版的具体漏记条数会随调度变化，重新实验时应保留新证据，不能把旧数字当成必然结果。
