<h1 align="center">Parallel Factory Dimension</h1>

<p align="center">
  <img src="src/main/resources/dimparallel_factory-logo.png" alt="Parallel Factory Dimension 模组图标">
</p>

---

<h2 align="center">把生产线从主线程搬离，真正解放服务器的生产力！</h2>

<p align="center">
<a href="LICENSE"><img src="https://img.shields.io/badge/NeoForge-21.3.30+-orange" alt="NeoForge-21.3.30+"></a>
&ensp;
<a href="LICENSE"><img src="https://img.shields.io/badge/Minecraft-1.21.1-green" alt="Minecraft 1.21.1"></a>
&ensp;
<a href="LICENSE"><img src="https://img.shields.io/badge/Compatible-Create 6.X-blue" alt="Compatible: Create 6.X"></a>
&ensp;
<a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue" alt="License: GPL-3.0-only"></a>
</p>

---

## 工厂与协作

本Mod为每位玩家提供数座 **256 × 256** 的私人工厂。私人工厂以单独维度的形式存在，工厂维度单独设立于工作线程中，与其他工厂维度完全并行，有效缓解服务器大规模工厂带来的卡顿！

工厂维度提供平坦的草地和固定的白昼环境，并可自定义是否允许生物生成，专为重度生产力玩家打造，适合服务器玩家铺开大型生产线。

工厂支持多人共同经营。工厂主可以把生产线交给朋友打理，也可以通过权限组分别管理访客和成员。建造、容器访问和货运终端绑定都有独立权限。

<p align="center">
  <img src="docs/images/factory-console.png" alt="工厂控制台展示强加载区块数、每 tick 计算耗时和负载条">
</p>

## 跨维度物流

工厂维度生产的物资除了以玩家自身带出维度方式之外，同样支持原版/机械动力兼容的发送与接收终端，该终端可接收漏斗输入，也可接入机械动力（Create）的漏斗和传送带。原料可以从主世界仓库送往工厂，成品也可以作为带地址的包裹进入主世界的分拣线。跨维度运输会保留包裹的地址和内容。

线路暂停时，终端保存在途货物并暂停接收新货；两端重新加载后，配送会继续。货运本身无需让工厂常驻加载。

从 `.46-orders.8` 起，升级时旧版待复核的终端运单会自动排队，按原线路重送。接收端保存新运单的收货序号和剩余数量。异常停服后，缺少收货记录的运单会再次投递，因此已经被下游取走的物品可能重复到货。原线路已删除的运单保留给管理员处理。

<p align="center">
  <img src="docs/images/freight-terminals.png" alt="游戏内思索场景展示两端的货运终端和传送带">
</p>

## 机械动力（Create）兼容

管理员仍可用 `config/dimparallel_factory.properties` 的 `mainThreadDimensions` 固定指定维度在主线程运行，多个 ID 用英文逗号分隔。这个选项默认留空。以前为物流手动填过 ID 的服务器，可以移除对应 ID 再重启，让这些维度使用工作线程。沿用旧配置文件的服务器请编辑 `config/dimparallel.properties`。

### 本Mod在原版环境可用，但在安装机械动力 Mod后，将解锁更好的体验：

- **配方与外观**：时空齿轮和货运终端的合成用到了黄铜板、玫瑰石英等 Create 材料。终端也沿用黄铜机壳、玫瑰石英灯和传送带的材质，能与现有生产线融为一体。
- **机械手权限**：工厂会按机械手记录的所有者检查操作权限。玩家能否在这座工厂放置或破坏方块，也决定了其名下的机械手能否执行相应操作。
- **游戏内思索**：发送终端、接收终端和维度纠缠链共享两段思索动画，分别展示纠缠链如何配对两端，以及货物如何经漏斗和传送带完成跨维度运输。

## 维度并行与负载（WARNING: NOT VANILLA!!!)

本mod除了引入工厂维度外，大幅度对原版的维度也进行了修改：主世界仍在服务器主线程运行，并在每个tick开始时运算其逻辑，该部分与Minecraft原版一致，因此可保证如红石时序等行为近乎与原版相同，
但对于其余已加载维度（包括下界，末地和即将到来的筛界等原版维度），运算均转移至单独的工作线程并行计算，这意味着，这些原版维度的行为可能与原版不同，可能会损坏一些跨维度工作的机器，敬请注意。
并行化使得多座工厂同时生产时，各维度的计算可以重叠，且位于下界，末地等原版维度的机器也会一并参与运算，缩短它们在同一 tick 内依次排队的时间。

控制台按工厂显示每 tick 的计算耗时和强加载区块数，便于定位负载来自哪座工厂。持续过载会触发预警、降速或过热锁定。工厂按需加载，默认最多同时加载 **20 座**，空闲工厂卸载后会释放名额。

启用工厂功能后，服务端对走原版爆炸流程的工厂爆炸限制单次计算量。爆炸半径最多 32 格，方块破坏射线最多延伸 64 格，合计最多采样 65,536 步。实体伤害与击退按方块碰撞形状计算遮挡；同一实体和包围盒可复用本次遮挡结果。单次爆炸至多检查 2,048 条遮挡射线，单条最长 96 格，累计方格遍历预算为 65,536。超长、非法或超预算的遮挡查询按遮住处理。预算按单次爆炸计算。

## 许可与上游项目致谢

Parallel Factory Dimension 采用 **GNU 通用公共许可证第 3 版（`GPL-3.0-only`）**。[许可证全文](LICENSE) · [各部分的许可与署名](LICENSING.md)

与此同时，本项目的实现参考了以下部分项目，在此也对他们的贡献提出感谢，同时基于本项目二次开发时，可能需要特别注意以下项目的版权信息与协议要求：
- 本项目的多维度并行调度参考**MiaoTiao** 开发的维度并行模组 [minecraft-multicore-mod](https://github.com/miaotiao-lin/minecraft-multicore-mod)。本项目参考部分的协议沿用的上游代码保留原 MIT 许可和版权声明。
- 工厂权限的分类、部分方块与实体交互规则及英文说明参考自 **zly2006** 的 [Enclosure](https://github.com/zly2006/Enclosure)。
