# Create 跨工厂物流集成测试

在一次性 NeoForge 1.21.1 专用服中运行。探针创建供货、下单、竞争下单三个工厂，初始供货箱只有一个可发出的铁锭。打包机和供货箱跨越两个区域文件。测试只监听 127.0.0.1 上系统分配的端口。

## fix25 回归

以下用例可以追加到命令行。使用新建的测试目录，保留自动生成的 .tick-test-only 文件。测试服会停机，不能把探针放进正常服务器。提供 --previous-mod 指向 fix24 时，排队测试会用 fix24 创建存档，再用新版本启动。

* queue-full、queue-full-511、queue-full-0 分别恢复 512、511 和 0 笔旧单。首个场景还重启核对第二次启动无新增写入。三台供货器各保持 20 个待发包裹和一个手持包，旧请求器分布为 121、97、294 笔。两个新网络通过实际红石方块切换供电，玩家走 Create 下单包。
* queue-unblock 只放出一个旧打包机的位置，要求仅最早 ID 取走两份泥土和两份沙砾。queue-burst 连续发出两组各八个脉冲，queue-offline 模拟旧来源维度离线。
* queue-pressure-0 从空队列开始，三台繁忙设备每 20 tick 各收到一次真实红石信号，共 21 轮。每台限 16 笔。两个健康网络分别在第 80、480 tick 发出请求，另加一笔玩家单。第 540 tick 要求恰有 48 笔排队、5 笔打包，随后重启复核 53 个 ID 和实物。
* queue-mixed 在旧单之外构造 8 笔 packing、1 笔 review、1 笔未知输入 checkpoint 和 64 笔见证维度未加载的 checkpoint。它会检查每笔的状态，正常停止、重启，再核对库存。此用例只写一次性合成世界。
* fxnt-drawer-unload、fxnt-cross-drawer-unload、fxnt-direct-drawer-unload、fxnt-opaque-drawer-unload 分别为单箱控制器、跨区块双箱控制器、直连箱和未识别的漏斗。使用 --extra-mod 指定 FXNT Storage，装好相应前置。故障注入只在扫描未知容器时把无关区块 [-16, -15] 当成已卸载。检查实际包裹、余量、承诺、特效、检查点见证数、区块保存调用及同步次数。
* fxnt-pair 同区块放两组真实控制器、打包机和仪表。要求两条回执、8 个见证、两次成功特效，只调用一次区块保存和一次同步。fxnt-remote-drawer-unload 将供货和仪表分放两个维度，要分别同步。fxnt-detach 在实际出包后立即拆掉控制器，必须保留包裹并转入待核对，不能发出成功特效。
* gauge-isolation-parallel 在原生 Create 面板上检查两个维度工作线程真正并行。带 Fluid Logistics 时用 --fluid-logistics 并选择 gauge-isolation-coordinated，面板在首轮更新中被替换，检查两个新面板均在服务器线程执行。两者都要产出两个真实包裹，验证库存。压力测试和恢复测试的期限按游戏 tick 统计，若存储停顿需同时保留 JFR 和日志以区分超时和物品状态。
* 日志里的 QUEUE_END 从第一轮脉冲计时，玩家请求安排在之后第 8 tick。FXNT_IO 的 chunkCalls 统计调用次数。若启用了 jdk.FileForce 录制，可单独编译 analysis/CountOrderForces.java，执行 java CountOrderForces <不含扩展名的录制文件名> 查看订单目录的文件和目录同步事件。

使用 Java 21 和 Python 3。准备已安装的 NeoForge 专用服启动参数文件，其中依赖库和模块路径指向绝对路径。另准备一份 javac 参数文件，前三行依次为 `-proc:none`、`-cp` 和带引号的测试编译类路径。它应包含 NeoForge 开发类路径、Minecraft、Mixin 和 Create 所带的 Ponder、Registrate。指定的 Mod 和 Create JAR 会放到编译路径首位及每个测试服中。使用新的测试输出目录。

```text
python run.py --work <新目录> --mod <工厂模组.jar> --create <Create.jar> --classpath <javac.args> --launch <服务端启动参数文件> --java <JDK的bin目录>
```

可以在末尾指定场景名，默认运行全部场景。每次强停都由外部 Python 进程在探针输出对应标志后终止 Java 进程。服务端没有机会执行关闭回调。普通玩家的发单测试进入 Create 的 PackageOrderRequestPacket 处理分支，在线测试玩家捕获服务端实际发送的聊天组件。

| 场景 | 核验内容 |
| --- | --- |
| gauge-isolation-log、gauge-isolation-flush | A 的日志写入或区块刷盘挂起后才启动 B 仪表，要求 B 在 A 释放前实际打包并取得持久化回执。 |
| gauge-isolation-parallel、gauge-isolation-shared | 两工厂的真实仪表在所属维度工作线程上同时进入核算。共箱用例让不同网络的打包机从两侧读取同一个桶，检查第一笔核验期间第二台无法扣货，解锁后两台各发一件。 |
| slow-log、slow-flush | 分别挂起扣货前的订单日志和出包后的区块刷盘。服务器再运行 30 tick 后才解除挂起，期间不得提前确认。恢复后核对库存、包裹和玩家回执。 |
| double-chest、vault-input、opaque-input | 实际从大箱子、Create 物品仓库和漏斗打包，分别核对定点存盘和分批扫描路径。 |
| race、partial、short | 供货与下单维度能同时进入 tick。两个工作线程抢最后一件货，只出一个包。按订单号检查在线玩家的缺货、部分打包和成功回执。 |
| display | 库存终端查询经 Create 原生响应包编码和解码，客户端库存模型从一件更新到零件。 |
| controller-factory、controller-main | 额外传入 `--controller <Create Factory Controller JAR>`。控制台虚拟配方从另一强加载工厂请求一件铁锭，核对实际扣货、包裹内容和承诺；分别在工厂和主世界运行。 |
| controller-link-parallel、controller-link-serial、controller-link-control | A 供铁，B 请求，C 只有一个同频空仓储链接。先验证第一包，再卸载 C，提高请求目标、原位重建 B 的控制台、重新加载 C。control 全程保留 C，serial 关闭维度并行。需传入 `--controller`。 |
| controller-link-idle、controller-link-two | idle 撤去无人 C 的区块加载票，观测链接随区块自然卸载。two 把备用链接放在 A 的远端区块，卸载并重新加载 A，只恢复真实供货区块，最后单独加载备用区块。 |
| controller-link-devices | 同一网络中缺失一个空链接期间，分别检查控制台配方、Create 普通配方仪表与库存终端的手动请求，核对原料、承诺数与玩家订单回执。 |
| controller-link-same-control、controller-link-same-restart | 供货箱、控制台和备用链接都在同一座工厂。control 全程加载全部链接。restart 重开同一存档，只加载供货区，观察网络等待状态，再单独加载备用链接，核对第二次实际扣货。可传入 `--stock-diagnostic <诊断模组.jar>` 核对仪表和库存链接的命令输出。 |
| ab-stock-same-recipe、ab-stock-same-recipe-serial、ab-stock-same-shared、ab-stock-same-recipe-refill | 在一个工厂运行普通配方仪表、共享箱子与手动混合订单。refill 让物品仓库先耗尽，再通过物品接口向末槽补货，检查原仪表能否继续出包。可传入 `--tick-controller <Create Tick Controller.jar>` 做兼容性对照。 |
| ab-stock-aligned、ab-stock-offset、ab-stock-aligned-serial | 两个工厂持续强加载，用新的测试目录只运行 ab-stock 系列，初始存档只创建 A、B。A 供铁，B 供铜。比较容器在各自维度同坐标与错开一格时，仪表读数、六次铁铜混合订单、收货数与回执。探针将实际包裹从出包槽交给收货打包机。 |
| ab-stock-recipe-aligned、ab-stock-recipe-offset、ab-stock-recipe-aligned-serial | 全部端点在启动配方前接好。A 放 32 铁 1 铜，B 放 1 铁 32 铜，普通配方仪表目标 8，每次需要 1 铁 1 铜。运行至第 3600 tick，记录容器标识、网络在线数、实际剩余、仪表读数与收货数。 |
| ab-stock-recipe-rebuild | 第 1500 tick 原位拆掉仪表，重新安装空白仪表，设回相同的过滤物、配方与目标数。两座工厂的供货端始终在线。 |
| ab-stock-shared | A 中两台打包机共享同一个箱子，B 的箱子与它同坐标。检查库存只计两个箱子、七份订单完整出包，以及同箱与跨维度的库存排除判断。 |
| ab-stock-upgrade | 传入 `--previous-mod <.8 JAR>`。旧版同坐标配方停单后正常关服，换新版重开同一存档，验证原仪表自动发齐 8 组。 |
| ab-stock-same-snapshot | 同维度仪表先读取空箱，再向箱内加入 64 个铜锭。逐 tick 比较普通仪表和精确查询，记录两者开始分歧以及自行恢复的时间。 |
| split-display | 同一网络的普通摘要缺少石灰岩，精确摘要含 1,048,576 个石灰岩，两份摘要都有 64 个红石。验证终端响应包能同时显示两种物品。 |
| idle-display | 两个工厂保持强加载，延长供货链接的刷新间隔，让 Create 的成员缓存自然过期。验证远端库存、红石禁用、重新启用、实际出包和拆除。 |
| forwarded | 转寄原有包裹时，包裹本身记一件，里面的铜锭保持在原包裹中。 |
| redstone、redstone-full | 红石请求器按实际出包量和“允许部分”设置报告结果。 |
| gauge、restock | 配料不足时不记承诺。工厂仪表与补货仪表记录实际出包结果。 |
| gauge-recovery | 仪表打包中强停，重启同一存档后保留待核对订单。原仪表按当前缺口重新下单，核对实际出包和库存。可用 `--previous-mod` 指定强停前的版本。 |
| duplex-owner、duplex-owner-stale | 一个工作线程，A 和 B 同刻互相下单。探针在实际提取路径检查线程和供货维度队列，两边各收到一件。stale 在请求入队后暂时禁止供货，检查原物品保留，并验证重新启用后只打一个包。 |
| ab-stock-same-recipe-owner、ab-stock-recipe-owner | 一个工作线程运行同工厂和跨工厂配方，在实际出包调用中断言供货线程，核对八份配方的铁、铜及剩余库存。 |
| ice-restock-drawer-upgrade | 用 `--previous-mod` 提供 .9 和现场 FXNT Storage 等兼容模组。蓝冰抽屉供货 31,743 个，先补齐 30 组，取走 64 个后带着真实待核对记录存盘。换新版后只加载原仪表，核对只补 64 个、保留旧记录。 |
| clean-stop、queued、accepted | 正常停服、订单写入后强停、玩家收到受理提示后强停，重启后处理同一订单。 |
| packing、extracted、boxed、checkpoint | 在开始打包、真实提取、形成内存包裹和写入待核对凭据后强停，核对账本和两个区块。 |
| verified、packed | 包裹回读成功和最终回执写入后分别强停，两次重启检查数量和终态。 |
| torn-input、torn-output | 对同一笔回执只还原供货箱或打包机所在的区域文件，模拟互相矛盾的存档世代。两次重启都必须保留待核对状态。 |

`without_create.py <上述测试的seed目录> <新测试目录> <java可执行文件>` 单独验证只装工厂模组时能完成开服、存盘和停服。
