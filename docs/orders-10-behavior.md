# Parallel Factory Dimension 的行为改动

适用版本为 Minecraft 1.21.1、NeoForge、`1.7.0-neoforge.46-orders.10`。本文按这个版本的成品 JAR 和源码整理，描述已实现的行为。JAR 的清单有 81 个通用 Mixin 条目和 2 个客户端条目，其中包含只用来读取字段的访问器和需要相应模组才起作用的补丁。模组还通过 NeoForge 事件、网络包、物品和数据文件实现功能。[装载清单](../src/v1_21a/resources/dimparallel_factory.mixins.json) · [事件和内容注册](../src/main/java/cn/disy920/dimparallel_factory/DimParallelMod.java)

## 配置实际控制什么

| 条件 | 实际作用 |
|---|---|
| 专用服务器 | 默认启用服务端功能。安装 Create 时，会打开订单日志并恢复未结订单。主世界、下界和其他维度的普通 Create 仪表都可能受影响。 |
| `enabled=false` | 关闭维度并行。专用服上的工厂管理、Create 订单日志、仪表锁和货运终端仍可工作。当前配置没有单独关闭 Create 订单接管的开关。 |
| 单人存档 | `enabledInSingleplayer=false` 是默认值，默认关闭受服务端功能开关控制的行为。注册物品、资源、配方，以及部分加载时兼容补丁有各自的生效条件。 |
| `mainThreadDimensions` | 可指定额外维度在主线程运行。此项不恢复 Create 原有的发单流程。 |

实现见[服务端与并行开关](../src/main/java/cn/disy920/dimparallel_factory/core/DimensionTickCoordinator.java)、[完整配置项](../src/main/java/cn/disy920/dimparallel_factory/config/DimParallelConfig.java)和[订单启动入口](../src/main/java/cn/disy920/dimparallel_factory/logistics/CreateOrders.java)。

## 一、改写现有 Create 设备的行为

| 设备或路径 | 装模组后的变化 |
|---|---|
| 普通工厂仪表，含配方和补货模式 | 拦截活动仪表的服务端 tick，在延后处理阶段重新运行。发请求前先查订单状态，再找打包机、计算供货计划、登记订单、执行打包和核对数量。部分成功反馈推迟到订单提交后。主世界的仪表也进入此流程。 |
| 仪表防重与恢复 | 模组把维度、方块坐标、面板格位和物流网络 UUID 拼成标识。旧单处于待核对状态时，同一标识会被拦住；服务器重启会恢复记录。原位同格同频拆放仍是同一标识。日志写入繁忙、正在核验等条件也会暂缓其他请求。 |
| 玩家库存终端、红石请求器 | 拦截相应的 Create 请求入口，增加受理、排队、再次核库、打包、存盘和回执。玩家看到“已受理”时仍可能尚未出包。玩家积压订单还有受理容量限制。 |
| 打包后的存盘 | 核对供货容器、打包机输出和相关存盘结果。能识别来源时缩小检查范围；部分第三方容器会走较广的区块检查。结果不确定可进入待核对。`orders.10` 增加了对特定 FXNT 普通单槽储物箱接口的识别，避免这条路径因无关区块变化误锁。旧待核对单仍保留。 |
| 库存数量与去重 | 给服务端 Create 库存标识补上维度，避免两维度相同坐标的容器被当成同一仓库。补货查询会排除接收打包机自己的目标库存，因此库存终端显示的总量可以高于仪表实际可调入量。 |
| 同频端点与跨维度访问 | 额外跟踪物流链接、库存终端和面板的网络关系，处理初始化、换频、红石变化和卸载。查询可见供货端时补入仍有效的已登记链接。部分工作线程读取走库存快照；需要读写实际库存的请求在允许的执行阶段处理。工厂锁定等状态也会影响供货。 |
| Create Factory Controller 附属 | 单独适配控制器 tick、仪表请求、失效链接和外部需求查询。纯物品仪表尽量只转交需跨网络的工作；在工作线程上遇到流体或未识别的第三方组件等情况，会把该控制器整次 tick 延后到主线程。 |
| 机械手 | 在受保护工厂内，按机械手记录的所有者判断操作权限。普通打包机、仪表和控制器各有自己的处理路径。 |

源码入口：[仪表拦截](../src/v1_21a/java/cn/disy920/dimparallel_factory/mixin/CreateGaugeOrdersMixin.java)、[计划和仪表标识](../src/main/java/cn/disy920/dimparallel_factory/logistics/GaugeOrders.java)、[订单执行及存盘](../src/main/java/cn/disy920/dimparallel_factory/logistics/CreateOrders.java)、[重启恢复规则](../src/main/java/cn/disy920/dimparallel_factory/freight/CreateOrderJournal.java)、[物流链接](../src/v1_21a/java/cn/disy920/dimparallel_factory/mixin/CreateLogisticsLinkMixin.java)、[库存标识](../src/v1_21a/java/cn/disy920/dimparallel_factory/mixin/CreateInventoryIdentityMixin.java)、[附属控制器](../src/v1_21a/java/cn/disy920/dimparallel_factory/mixin/FactoryControllerTickMixin.java)。

## 二、原版世界和其他模组也能观察到的改动

| 范围 | 行为 |
|---|---|
| 方块、流体、区块和方块实体读取 | 工作线程优先用已经可用的区块；区分本维度和获准访问的物流维度。不能安全访问时，按调用路径返回空值或占位空区块。在方块和流体状态读取中有限复用占位区块。对 Sable 的地块区块持有器另取可用的 ticking chunk。这会影响第三方机器如何观察未加载位置。 |
| 跨维度传送和实体 | 对传送门处理、区块票、建门、末地平台、跨维度添加实体及重置空闲计时做转交。部分操作到目标维度或主线程的安全阶段才执行；例如延后执行的 `addFreshEntity` 会先向调用方返回 `false`。 |
| 服务器更新时序与网络 | 并行路径重写维度更新循环，也安排维度时间同步、玩家和连接更新、区块发送与刷包。工作线程发包时抑制逐包 flush。还可覆盖链式邻居更新上限，默认配置为 1,000,000。 |
| 共享随机数 | 给原版具名随机序列注册表的访问、遍历、重置和保存加锁。并行开启时，取得的随机源也会包装以同步访问。 |
| Sable | 并行时串行化服务端子层容器 tick。发现匹配签名时给 Rapier 原生物理步进加 JVM 类锁，这一步在类加载时完成。服务端功能启用时，子层跟踪消息按玩家所在维度过滤；装 Sable 的客户端还包装方块动画随机源。这些改动可影响主世界飞艇。上次崩溃栈中的逐方块 `missingFullChunk` 查询来自单独的 Sable Chunk Guard。 |
| Lithium 和 C2ME | 在 NeoForge 元数据中要求 Lithium 关闭 `mixin.world.chunk_access` 与 `mixin.world.inline_block_access`。检测到 `c2me_fixes_general_threading_issues` 时关闭本模组的维度并行。 |

源码入口：[区块](../src/v1_21a/java/cn/disy920/dimparallel_factory/mixin/ServerChunkCacheMixin.java)、[实体转交](../src/common/java/cn/disy920/dimparallel_factory/mixin/ServerLevelMixin.java)、[服务器更新](../src/v1_21a/java/cn/disy920/dimparallel_factory/mixin/MinecraftServerMixin.java)、[随机序列](../src/v1_21a/java/cn/disy920/dimparallel_factory/mixin/RandomSequencesConcurrencyMixin.java)、[Rapier 类锁](../src/main/java/cn/disy920/dimparallel_factory/mixin/DimParallelMixinPlugin.java)、[Sable 跟踪](../src/v1_21a/java/cn/disy920/dimparallel_factory/mixin/SableTrackingDimensionMixin.java)、[Lithium 选项](../src/main/resources/META-INF/neoforge.mods.toml)。

## 三、工厂维度、保护和负载

| 范围 | 行为 |
|---|---|
| 维度和地形 | 为玩家建立和持久登记独立维度，每名主人最多 3 座。工厂水平范围为 256 × 256，从 −128 到 127；底部基岩、中间泥土、Y=63 草方块，范围外为空。使用独立边界、固定正午、工厂天空和天气处理。室内仍可能黑暗。 |
| 加载与卸载 | 按需创建、恢复和关闭工厂，默认最多同时加载 20 座。自动空闲卸载会检查玩家、强加载、Sable 票和未完成区块工作，并留出 600 tick 宽限。手动卸载走另一条路径：确认无人后挂起工厂、移除运行时票、排空区块工作、保存并关闭维度，保留持久票记录。还提供工厂区块强加载管理。 |
| 进入、返回、登录与重生 | 时空齿轮选目的地、蓄力进入，记录来处和工厂内上次位置。返回时找安全落点，必要时退到主世界出生区域，再尝试生成 3 × 3 黑曜石平台。玩家在工厂内退出后，登录要检查加载名额和准入；重生、床和传送门也有工厂规则。 |
| 管理和权限 | 所有者、成员、受邀玩家、受托管理员、权限组和公共权限分开保存。检查放置和破坏、容器、掉落与拾取、实体交互、攻击、红石、讲台、告示牌、载具、传送和终端绑定等行为。还限制流体、活塞、发射器和下落方块越界，并处理火、袭击、凋灵、幽匿扩散等环境行为。 |
| 刷怪和物理结构 | 敌对生物与其他生物各有自然生成开关。对 Sable 工具和 Simulated 的组装器、胶水、法杖、绳索、弹簧等操作做权限检查。工厂允许使用 Sable。 |
| 爆炸 | 工厂内走原版爆炸流程时，半径上限 32 格；破坏射线最远 64 格，总采样预算 65,536 步。实体伤害与击退遮挡另有限额，单次最多 2,048 条、每条最长 96 格、总遍历预算 65,536。异常或超预算的遮挡查询按遮住处理，极端爆炸的结果可能因此改变。 |
| 过热保护 | 记录各工厂更新耗时与排队耗时。持续 30 ms 达 10 秒预警；40 ms 达 5 秒警告、达 15 秒半速；50 ms 达 15 秒四分之一速、达 60 秒锁定。60 秒内出现 4 段超过 60 ms 且各持续超过 2 秒、窗口均值大于 35 ms，也会锁定。跳过模拟的刻会影响机器、非玩家实体、相关维度 tick 事件和货运。锁定后逐级试运行，全速连续 5 秒低于 35 ms 才解除。 |
| 矿脉兼容 | 安装 Create Ore Excavation 时，工厂矿脉分配、记录、开采和探测按工厂保存的数据处理；选择界面按服务器可用配方过滤。 |

源码入口：[地形与装卸](../src/main/java/cn/disy920/dimparallel_factory/factory/FactoryDimensionLoader.java)、[强加载区块](../src/main/java/cn/disy920/dimparallel_factory/factory/FactoryChunkPins.java)、[返回落点](../src/main/java/cn/disy920/dimparallel_factory/factory/travel/FactoryExitLanding.java)、[完整权限键](../src/main/java/cn/disy920/dimparallel_factory/factory/permission/FactoryPermissions.java)、[爆炸限制](../src/main/java/cn/disy920/dimparallel_factory/factory/performance/FactoryExplosionWork.java)、[过热规则](../src/main/java/cn/disy920/dimparallel_factory/factory/performance/FactoryHeat.java)、[矿脉查询](../src/main/java/cn/disy920/dimparallel_factory/factory/vein/FactoryVeinAccess.java)。

## 四、新增内容及其存档影响

- **跨维度货运终端。** 发送终端、接收终端和维度纠缠链是一套独立物流。配对要求恰好一端在绑定者拥有的工厂，且两端均通过权限检查。线路不能交付时保存货物并对新输入施加限制；恢复后核对接收端序号和余量，再继续配送。旧版待复核运单可按原线路重新排队，崩服后若缺少收货记录可能重复到货。这套重送规则与普通 Create 仪表的未结订单分别实现。管理入口为 `/dimfreight`。[货运网络](../src/main/java/cn/disy920/dimparallel_factory/freight/FreightNetwork.java) · [完整存盘与停服处理](../src/main/java/cn/disy920/dimparallel_factory/mixin/FreightSaveMixin.java)
- **玩家和管理员界面。** 普通齿轮有传送动画、目的地选择和工厂控制台，可查看负载、管理成员和邀请、命名、设置权限和权限组。创造时空齿轮供具备相应管理与创造权限的玩家查看加载中的工厂、按玩家管理和增设工厂。另有单人开关设置、工厂指南、配方和货运思索场景。[控制台](../src/main/java/cn/disy920/dimparallel_factory/client/FactoryConsoleScreen.java) · [创造齿轮](../src/main/java/cn/disy920/dimparallel_factory/client/CreativeGearScreen.java)
- **生物质胶囊。** 可收纳白名单动物和村民；实体资料存入服务端，物品携带对应凭据。释放限工厂，且检查权限；对交易、骑乘、拴绳等状态有额外限制。[胶囊实现](../src/main/java/cn/disy920/dimparallel_factory/item/BiomassCapsule.java)
- **新增持久数据。** 工厂所有权、权限、邀请、传送位置、矿脉、过热锁定、加载状态、胶囊实体、终端线路与在途货物各有保存逻辑。普通 Create 订单另外保存在 `<世界>/data/dimparallel_factory_create_orders/`，由 `/factoryorders` 查询。全服 `review` 列表只显示最近 10 笔。先前排障用的 `/factorystock` 来自单独的诊断 JAR。[工厂数据入口](../src/main/java/cn/disy920/dimparallel_factory/factory/FactoryRuntime.java) · [Create 订单存档](../src/main/java/cn/disy920/dimparallel_factory/freight/CreateOrderJournal.java)
