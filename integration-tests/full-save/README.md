# 强制保存回归测试

测试模组会故意在区域文件写入时抛出一次 IOException。仅在独立的空白测试目录中运行，不要使用正式存档。

1. 使用 JDK 21，在本目录下准备全新的 `run` 测试服目录和 `run/mods`，放入已构建的工厂模组。可加入 Create、Lithium、Sable 和 ByePregen 做兼容测试。使用本地测试服的 EULA 配置，在 `server.properties` 中设置 `server-ip=127.0.0.1` 和 `server-port=0`。
2. 从仓库根目录执行 `gradlew.bat --offline -p integration-tests/full-save runServer`。首次解析依赖时可去掉 `--offline`。检查输出中的 `FLUSH_PASS`，不要仅根据 Gradle 退出码判断。
3. 再次运行同一命令，确认出现 `FLUSH_REOPEN_PASS`。要重复首轮测试，请另备空白的测试目录。

探针给主世界、下界和工厂各一个区块的写入增加 180 ms 延迟。关闭优化时应只有一个写入在途，开启时应至少有两个重叠。测试还会检查写入次数、写入失败后的脏标记、再次保存与重启后的方块。延迟用于验证并发关系，不能用来推算正式服的刷盘耗时。
