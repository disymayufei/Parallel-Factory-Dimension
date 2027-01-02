# 货运日志隔离测试

fix24 的 [七条 Create 线路世界测试](belts/README.md) 覆盖真实传送带、漏斗、终端、独立维度、落盘次数和异常恢复。下文的磁盘探针单独检查普通同步接口。

`FreightDiskProbe.java` 对比两个发行包中的实际货运类。测试使用临时目录、固定的合成物品和 Java Flight Recorder 的 `jdk.FileForce` 事件。它不读取游戏存档。Gradle 的 `test` 任务另有并发、回执、断写、校验损坏、关闭和恢复测试。

## 运行条件

在一次性工作目录中创建空文件 `.freight-probe-only`。把相同的 NeoForge 1.21.1 合并包及运行依赖放在 `libs` 中，把待比较的两份模组分别命名为 `A.jar` 与 `B.jar`。类路径中一次只放一份模组。以下命令使用 Linux 的类路径分隔符和 JDK 25，先将探针源文件复制到此目录。

```sh
javac -proc:none --release 21 -cp 'B.jar:libs/*' -d . FreightDiskProbe.java
java -Xms128m -Xmx512m -cp '.:A.jar:libs/*' cn.disy920.dimparallel_factory.freight.FreightDiskProbe measure A1 1 4
java -Xms128m -Xmx512m -cp '.:B.jar:libs/*' cn.disy920.dimparallel_factory.freight.FreightDiskProbe measure B1 1 4
```

每个进程先做单线程及四线程预热，各 84 笔。`1` 与 `4` 各测 700 笔，每个线程轮换七条独立线路。每七笔中六笔为 1 至 4 件，另一笔为 5 至 64 件。计时覆盖实际接单调用。线程间等待计入接单耗时。每笔接单后立即在内存中登记提取，未提交世界存档前重新读取，按运单 ID 和完整 NBT 核对所有记录。比较多轮时应交替版本和线程数顺序。

可将末尾的 `1 4` 替换为 `long` 测 3,000 笔连续发货。长测还会检查跨段恢复、完整存档后的清理结果和目录同步次数。输出中 `file` 包含 `meta` 和 `data` 两种文件同步，`dir` 是另外统计的目录同步。记录的是 JVM 发出的同步请求，不能据此推断磁盘设备内部操作次数。

## 异常中断与回退

下列命令只在一次性测试目录里运行。`cut` 故意让独立测试 JVM 以 63 退出，跳过关闭逻辑。每个用例使用新的目录名。可将首条命令的 `A.jar` 换成 `B.jar`，测试新版写入后恢复。

```sh
java -cp '.:A.jar:libs/*' cn.disy920.dimparallel_factory.freight.FreightDiskProbe cut casea
java -cp '.:B.jar:libs/*' cn.disy920.dimparallel_factory.freight.FreightDiskProbe replay casea
java -cp '.:A.jar:libs/*' cn.disy920.dimparallel_factory.freight.FreightDiskProbe export casea
```

前 14 笔已由成功的检查点覆盖。之后有 7 笔提取未经检查点确认，另有 7 笔在途。恢复进程必须只读出后 14 笔，确认提取后只导出最后 7 笔，旧包逐一核对导出的物品。

`limited` 单独用于将该测试子进程的单文件大小限制为 65,536 字节并忽略 `SIGXFSZ` 的 Linux 环境。它验证预填失败时转用旧格式，20 笔都可恢复。

## 批次落盘、回执与降级

将 `BeltJournalProbe.java` 与 `FreightDiskProbe.java` 一起编译，类路径须包含相应的 NeoForge 加载器、Netty 和服务端运行依赖。下例中 A 为 fix23，B 为 fix24。只在前述一次性目录内运行。写入进程会以 63 立即退出，模拟未正常关闭的进程。

```sh
javac -proc:none --release 21 -cp 'B.jar:libs/*' -d . FreightDiskProbe.java BeltJournalProbe.java
java -cp '.:B.jar:libs/*' cn.disy920.dimparallel_factory.freight.BeltJournalProbe write regular
java -cp '.:A.jar:libs/*' cn.disy920.dimparallel_factory.freight.BeltJournalProbe reject regular
java -cp '.:B.jar:libs/*' cn.disy920.dimparallel_factory.freight.BeltJournalProbe recover regular
java -cp '.:A.jar:libs/*' cn.disy920.dimparallel_factory.freight.BeltJournalProbe legacy regular
```

八个线程各写 128 批，每批七条独立线路，保留尚未完成存档的回执。旧读取器必须拒绝每个含新批次的日志段。随后逐条比对恢复出的 7,168 笔运单，确保旧副本存在时不能发布或清理，待源端核对后只导出最后 56 笔。Linux 可将 `regular` 换成 `small`，仅对写入子进程设置上述文件大小限制。这一组用 6 批共 42 笔检查无法预分配时的同步追加、异常恢复和导出。
