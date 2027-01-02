# 维度调度复测

运行项目构建后，在项目根目录用 JDK 21 执行下面的 PowerShell 命令。两个程序仅调用维度调度器，不加载世界，也不需要联网。

```powershell
New-Item -ItemType Directory -Force build/scheduling | Out-Null
javac -proc:none -cp build/classes/java/main -d build/scheduling tools/scheduling/ScheduleBench.java tools/scheduling/ScheduleStress.java
java -cp 'build/scheduling;build/classes/java/main' cn.disy920.dimparallel_factory.core.ScheduleBench
java -cp 'build/scheduling;build/classes/java/main' cn.disy920.dimparallel_factory.core.ScheduleStress
```

ScheduleBench 模拟两个线程、十个 1 ms 任务和最后一个 10 ms 任务，预热后交替运行 31 轮，记录整轮完成耗时和重任务开始等待时间的中位数。它给调度器提供已知的稳定估值，以固定时间忙等模拟负载。结果受操作系统调度影响，无法预测首次加载、世界生成、共享锁等待或线上 TPS。

ScheduleStress 分别启用 1、2、4、16 个线程，每种跑 250 轮，每轮 100 个维度。通过随机生成的共享访问集合检查每个维度是否按序独占、任务是否全部完成。故障传播、前置任务解锁多个并发任务和耗时估值收敛另见 DimensionWorkScheduleTest。
