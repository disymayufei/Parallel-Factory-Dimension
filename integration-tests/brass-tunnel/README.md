# 黄铜隧道回归测试

仅在独立的空白测试服运行。探针会创建三个工厂、搭建产线并在结束时停止测试服。每次对照都要使用全新的测试存档。

1. 在本目录下准备全新的 `run` 目录，使用测试服自己的 EULA 配置，设置 `server-ip=127.0.0.1`、`server-port=0`、`simulation-distance=2` 和 `view-distance=2`。
2. 将 Create 6.0.10 和工厂模组放入 `run/mods`。可加入 Lithium 0.15.1、Sable 2.0.6 和 ByePregen 做兼容测试。
3. 在仓库根目录执行 `gradlew.bat -p integration-tests/brass-tunnel runServer`。检查输出中的 `TUNNEL_PASS`，仅凭 Gradle 退出码无法判断结果。

三个服务端测试玩家通过 `FactoryTravel` 进出各自工厂。每个工厂在相同坐标搭四组有动力的 T 形隧道，覆盖区块内和跨区块侧口、普通物品和 Create 列表过滤器。测试使用隧道物品的放置逻辑和过滤槽的短按处理方法，未接入图形客户端。服务端自然管理区块票和维度寿命。测试不调用读档方法，不向隧道注入 NBT，不修改保存流程。

| 工厂 | 东侧直通口 | 南侧出口 |
| --- | --- | --- |
| 1 | 铁锭 | 煤 |
| 2 | 铜锭 | 红石粉 |
| 3 | 金锭 | 青金石 |

每轮从传送带输入端每 20 tick 交替投放一件物品。逐一检查 12 个隧道的过滤行为，以及每个出口落下的物品种类和数量。每个出口每轮应有 6 件。首轮通过后，测试玩家离开，分别等到区块自然卸载和整个工厂自然关闭再进入。返回时先确认方块实体已重建并检查过滤，再次投料。全程应共收回 432 件。

可以通过 `-PprobeDir=绝对路径` 指定独立目录。对照时只改测试服 `config/dimparallel_factory.properties` 的 `enabled`。加 `-PoffsetFirstBatch=true` 可以让三个工厂首轮分别延后 0、5、10 tick 开始供货，重载后恢复同一频率同时供货。记录服务端异常、`TUNNEL_FAIL` 和 `TUNNEL_PASS`。如出现 `BrassTunnelBlockEntity.distribute` 的并发异常，须与过滤槽本身读档失败区分记录。

加 `-PinFlight=true` 会在每次离场前 24 tick 和 4 tick 各多投一件物品。返回后每个出口应收到 7 件，全程应共收回 480 件。
