# Parallel Factory Dimension · NeoForge 移植版许可

`.37` 计划于 2026 年 12 月 10 日发布。本项目基于 MiaoTiao 的 `minecraft-multicore-mod` 修改，移植至 NeoForge 1.21.1 并加入工厂维度功能。此版本的修改声明更新于 2026 年 12 月 3 日。

本发行版的模组 ID 为 `dimparallel_factory`，Java 根包为 `cn.disy920.dimparallel_factory`。

本 NeoForge 移植版作为整体按 GNU 通用公共许可证第 3 版（`GPL-3.0-only`）发布。发布者有权授权的原创代码与美术资源适用同一许可。接收者可以按 GPLv3 使用、修改和再分发本版本，包括商业使用。[GPLv3 全文](LICENSE)

## 上游来源与署名

- 维度并行代码源自 MiaoTiao 的 minecraft-multicore-mod，Copyright (c) 2026 MiaoTiao。从 v1.7.0 延续的 Java 文件在文件头标明来源。沿用的上游代码采用 MIT；含本分支改动的文件另标明 NeoForge 移植改动采用 GPLv3。[上游 v1.7.0](https://github.com/miaotiao-lin/minecraft-multicore-mod/tree/v1.7.0) · [MIT 原文](src/main/resources/META-INF/MIT-LICENSE.txt)
- 工厂权限的移植参考 disymayufei/Enclosure 0.4.8.1（提交 `1541dac`），该快照列名的作者包括 zly2006 和 The Land of StarLight Team。根据维护者确认取得的另行授权，本移植版中来自 Enclosure 的部分亦按 GPLv3 提供。随包保留 Enclosure 上游许可作为来源记录，其中的非商业条件不作为本版本 GPLv3 授权的附加条款。[上游许可原文](src/main/resources/META-INF/ENCLOSURE-LICENSE.txt)

Enclosure 的上游版权声明为 “Copyright (c) 2022-2024, zly2006 & contributors”。权限目录、方块及实体交互分类、下落方块边界规则、权限测试快照和网页预览目录在各自的文件头标明所参考的内容。英文权限文案的来源见[随资源附带的署名](src/main/resources/assets/dimparallel_factory/lang/en_us.json.license)。

本声明适用于本模组。单独取得的 Minecraft、NeoForge、Create 等第三方软件及其资源适用各自条款。

## 发行包与源码

通过下载页分发运行包时，请在同一页面提供对应版本的完整源码下载，包括用于构建该版本的脚本、配置和可修改形式的资源。项目的源码仓库标签、提交或源码归档均可用于定位对应版本。常规 `-sources.jar` 供阅读和调试，完整构建文件在源码仓库或项目源码归档中。

运行包和源码 JAR 的 `META-INF/` 目录随附 `GPL-3.0.txt`、`MIT-LICENSE.txt`、`ENCLOSURE-LICENSE.txt` 及本说明。
