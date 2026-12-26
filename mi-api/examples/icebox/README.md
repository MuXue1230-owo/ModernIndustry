# 蓝冰仓储与 PLC 指令示例

这是一个可独立编译的 NeoForge 模组。它只在编译期依赖公开的 `mi-api:0.8.0`，运行时由 Industrial Continuum（`mod_id = mi`）提供接口实现。完整源码见 [Icebox.java](src/main/java/example/icebox/Icebox.java)。

## 先从零跑起来

需要 JDK 21。在 Core 仓库根目录执行以下命令。Windows PowerShell 请把 `./gradlew` 换成 `.\gradlew.bat`。

```sh
./gradlew -p mi-api/examples/icebox jar
./gradlew :mi-neoforge:runGameTestServer -Pmi_test_icebox_jar=mi-api/examples/icebox/build/libs/mi-icebox-1.0.0.jar
```

第一条命令使用此目录自己的 Gradle 设置，生成 `build/libs/mi-icebox-1.0.0.jar`。第二条命令在 Core 的隔离测试世界加载这个 JAR。检查日志出现两条 `[MI-COMPAT-RUN] IceboxGameTests.` 记录，并且所有必需测试通过。指定了示例却未加载时测试会失败。

复制整个 `icebox` 目录也能在其他工程中使用。独立构建可用 Gradle 9.2.1。要用示例工程启动开发客户端，传入本体游戏 JAR 的绝对路径，再运行 `runClient`。路径包含空格时为整个参数加引号。

```sh
./gradlew -p mi-api/examples/icebox runClient "-Pmi_core_jar=/absolute/path/to/industrial-continuum-neoforge-0.8.0.jar"
```

## 在游戏里验证

1. 把本体和 `mi-icebox-1.0.0.jar` 装入同一测试实例。多人游戏的服务端和客户端都要安装。不要额外安装 `mi-api`。
2. 放一个原版箱子，前三格分别放 13 块蓝冰、4 块浮冰、6 块蓝冰。在箱子正上方放一台配好 CPU、内存、主 ROM 与电源的工厂中控。保持停机。
3. 在中控的 ST 编辑器中输入下面两行，编译并烧录。单步一次发送请求，等一两刻再单步一次，观察 `ice`。

```st
r := CALL("mi_icebox:count");
ice := r.COUNT;
```

第一次扫描还没收到回执，初值是 0。第二次看到 19。浮冰不计入结果，指令不搬走任何物品。把第一格移走再等一次完整的请求和回执，结果应变为 6。诊断时先核对安装的模组、指令 ID 和箱子的位置。

## 改成自己的扩展

- `ColdChain` 在 `MiApi.storage()` 注册 `mi_icebox:cold_chain`。这个示例规定蓝冰只能进入有 `mi_storage:sealed` 特征且温度不高于 −18 °C 的库位。温度单位是 0.1 K，用 `Temperature.ofCelsius` 转换。普通箱子不会自动具备这些特征。测试使用显式的环境样本验证条件，没有模拟完整的库房。
- `CountBelow` 在 `MiApi.plc()` 注册只读指令。参数表为空，CPU 费用为 12 周期。世界侧另按槽位数收取扫描预算。预算暂时不足时返回 `PENDING`，超过整次扫描预算时返回 `FAILED`。成功时写入数值 `count`，程序用 `r.COUNT` 读取。
- 这两个扩展点彼此独立，不要求安装 Storage。接入自己的库存提供者时，对不负责的位置返回 null。若只提供 `InventoryView`，请明确告诉使用者该库存只支持查看。
- 复制后更换 mod ID、包名、依赖表、资源命名空间和示例程序中的指令名。只使用 [mi-api](../../README.md) 中的公开入口。不要复制 Core 的实现类或在衍生模组中改写其他提供者的注册状态。
