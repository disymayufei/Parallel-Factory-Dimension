# 七条传送带的世界测试

本目录是隔离环境专用的 NeoForge 测试模组。它会搭建线路、保存世界、停止测试进程，部分场景会直接调用 `Runtime.halt(63)`。只在一次性目录和新建的 `test_*` 世界使用。禁止将探针、Mixin 配置或测试启动参数放入发行包及正常服务器。

## 启动

1. 使用项目对应的 NeoForge 1.21.1 开发环境和 Java 21 或更新版本。将 `Probe.java`、`Hooks.java`、`Faults.java`、`BufferProbe.java` 以 `--release 21` 编译到独立输出目录。编译类路径包含开发环境服务端类、待测工厂模组、Create 6.0.10、NeoForge、Mixin 和 MixinExtras。把 `resources/` 的内容复制到输出目录，用 `-Dfml.modFolders=tick_probe%%<输出目录>` 单独加载。测试旧版本时使用同一份已编译探针。
2. 准备可离线启动的整合包副本。每次只放一个待测工厂维度 jar，保持两版依赖、配置和世界生成参数一致。测量模式会检查 CreateLazyTick 的真实调用栈。本次测试使用 Create 6.0.10 axisfix、CreateLazyTick 2.7.29-hotspot.3-6.0.10、Sable 2.0.6 和 NeoForge 21.1.233。
3. 在空测试目录放置 `.tick-test-only`。使用回环地址、随机端口、禁用查询和 RCON。下例为 JVM 选项，世界参数用 `--world test_LB1`。fix23 使用 `-Dprobe.batch=false`。每一轮单独记录标准输出 `LB1.log` 及 JFR 文件。

```text
-Dprobe.local=disposable
-Dprobe.mode=measure
-Dprobe.batch=true
-Dprobe.waves=200
-Dprobe.warm=32
-XX:StartFlightRecording=settings=/path/to/forces.jfc,filename=LB1.jfr,dumponexit=true
```

4. 在日志所在目录用记录时的 JDK 运行 `java /path/to/analysis/CountWaves.java LA1 LB1`。文件前缀 `LA` 表示 fix23，`LB` 表示 fix24。启动、停服及检查点清理不计入发货调用。每行对应一次 World Tick，负数为预热。每笔文件同步都要落在一次投料与收货之间。列 `files` 包含首次建段的文件同步，`meta` 是其中的元数据同步数，`dirs` 单列目录同步数。总文件同步耗时见 `file_nanos`，完整下界方块实体更新耗时见 `pass_us`。后者覆盖批处理，`belts_us` 只测带子自身方法，不能单独作为性能结论。

## 线路和判定

下界到主世界，四条朝北的水平带从末段发货，转速 −256，长度为 2、2、2、16。长带的控制器和漏斗分属不同区块。另三条朝东的两格带从起段发货，转速 +256。各段有机壳，黄铜漏斗收起，无过滤和红石锁。通过真实牵引链处理程序绑定七对终端。探针在服务器 tick 前投放和提取，传送带、漏斗、终端和维度更新均由服务器本身驱动。

- `measure` 每 tick 在入口判定位置投放七份，六份为 1–4 件，另一份 5–64 件。逐笔检查返回值、原栈、翻板、传输回调、模拟提取、实际提取与第二次取空。核对每次真实接口调用的立即返回值，不能把预留伪装成成功。
- `travel` 从各条带的另一端经真实 `ItemHandlerBeltSegment` 插入 1–7 件铁锭。长带先运行 27 tick，随后其余六条投料，要求第 29 tick 同时到达、全部收齐。
- `flow` 按上述行程连续运行 `probe.waves` 轮，每 4 tick 从上游投料一次。每个 tick 核对各线的投料总数、传送带库存、终端可取数及已提取量。长带中仍有在途物品时做完整存档。
- `fallback` 检查 700 次模拟插入零写盘、7 次直插逐笔同步、超限退回和容量背压。`filtered` 要求七个有过滤的漏斗都使用同步路径。
- `race` 在带子更新和提交之间全取、部分取、替换对象、上锁、使收货端离线、拆漏斗。只有第七条本轮成功。下一轮核对剩余 9 件和替换对象。`change` 覆盖拆发货端、端点卸载回调、跨区块控制器失效、过滤改变、异种物品替换。下一轮只收到替换后的泥土。`pause` 在提交前触发停服状态，要求源货仍可正常提取。

## 故障与版本组合

每个箭头表示启动一个新 JVM，只复制上一轮的一次性测试世界。读到 `PROBE halt <模式>` 且退出码为 63 才算命中中断点。正常退出必须同时有 `PROBE done`，不能只看退出码。除指定故障外，出现货运存储错误均为失败。

| 场景顺序 | 验证 |
|---|---|
| `before`、`taken`、`torn`、`synced` 或 `appendcut` → `untaken` | 预留后、扣货写前、新段部分写、新段同步后发布前、旧段部分写。先前存档的货物只发放一次 |
| `durable` 或 `appendsync` → `replay` → `empty` | 已发布新段或追加已同步、内存尚未公布。先收 84 件，再收 0 件 |
| `short`、`fail` 或 `dualfail` → `untaken` | 半写、同步报错、同步和原地回滚都报错。首轮暂停货运，保留 84 件，重启一次性收齐 |
| `shrink` → `nine` → `empty` | 先存每条 12 件，外部各取 3 件存入独立木桶，下一 tick 余下 9 件发送后立刻中断。核对木桶 21 件、终端 63 件、带上 0 件，二次重启无重放 |
| fix23 `legacy` → fix24 `migrate` → `replay` | 从旧版无标识存档开始，首次批量落盘后中断并恢复 |
| `late` → `replay` | 先存带上货物再绑定终端，中断后只收 84 件 |
| `dormant` → `park` → `replay` | 发货区块不常加载，单独加载收货端不能放货。重新加载发货区块后自动恢复 |
| `departed` → `replay` | 只保存发货维度，收齐 84 件 |
| `receiver` 或 `partial` → `rest` | 已各取 2 件，只保存收货维度或完整保存，恢复余下 70 件 |
| `export` → 另一版本的 `rest` | 正常关服留 7 份旧格式在途文件，跨版读取只剩 70 件 |

`untaken` 和 `replay` 会等待真实载入和漏斗轮询，期间逐线检查带上和终端可取数量之和不超过原始数量。不要在未完成恢复的日志上直接降级。真实磁盘介质丢失、存档损坏及第三方独立库存自身的持久性不在探针保证范围内。

## fix25 小单缓冲

复用旧版的同步时序断言（例如 flow 和 travel）时，在测试目录的有效配置里显式填入 `factoryTransferBufferItems=0`。要测新的默认行为，另开测试世界，使用以下方式。

在上述一次性环境中使用 `-Dprobe.batch=true -Dprobe.mode=measure -Dprobe.async=true -Dprobe.bufferCase=bench`，保留旧配置且不填写 `factoryTransferBufferItems`，检查启动日志确认默认全服上限 64 件。每轮使用七条线路，单条 1 至 4 件，总共 14 件。对照组 fix24 或关闭缓冲时设置 `-Dprobe.async=false`。使用 `CountWaves` 时，名称以 LA 表示 fix24，以 LB 表示 fix25，缓冲场景名称包含 MB。Off 表示配置 0，Tiny 表示配置 8 件使整批回退。检验线程和数据同步次数时要保留 JFR 调用栈。

每轮从写入的真实运单检查 `dimparallel_belt_debit`。若本轮已有存档来源，整批必须走同步路径，CSV 中 stamped 为 1。其余默认开启场景必须由 factory-belt-save 写盘。writer 列统计后台日志数据同步次数。pass_us 只计首次方块实体更新过程，额外等待收货的 tick 另计。写入故障场景必须用没有存档标识的新货物。

将 bench 改成以下值会启用故障测试。箭头表示把前一个一次性世界复制给下一个测试进程，按新世界名改名。不要复用线上存档。

| 场景 | 断言 |
|---|---|
| stream → empty | 设置 `-Dprobe.waves=48`。每 4 tick 从七条传送带的真实上游各投一批小单，长带提前 27 tick 投料。第 24、68、132、196 tick 完整存档。每 tick 核对各路投料等于带上库存、在途运单和已提取量之和，按 ID 核实每次实际提取都已获得日志确认。检查顺序、回调、总数和重启后无重复。 |
| wait | 写盘前暂停 20 tick，不能再次入货、提取或触发成功特效，解除后收到 14 件 |
| stop → reopen → empty | 有在途写入时正常停服，收到 14 件，第二次重启为 0 |
| cut → empty | 扣货后写前强停，未存入任何快照的新货物可能全部丢失 |
| durable → reopen → empty | 同步完成后、公布前强停，只收一次 |
| savecut → reopen → empty | 写盘暂停时发起完整保存，保存不得越过写入，完成后强停仍只收一次 |
| fail | 模拟写入确认报错，暂停货运，无提前交付或自动退款 |
