# MI PLC 离线编译器

用 Java 21 在游戏外编译程序、查看目标汇编、测试设备信号。示例都以本目录为工作目录。
从源码构建时，在仓库根目录执行 `./gradlew :mi-plc:cliJar`，然后进入 `mi-plc`。Windows 使用 `gradlew.bat`。

## 测试一个排水联锁

[ST](examples/drain.st)、[C](examples/drain.c)、[RISC ASM](examples/drain.mrasm) 和 [CISC ASM](examples/drain.mcasm) 四份程序做同一件事。采掘机组报告涌水时打开水泵，涌水消失时关闭。测试只检查控制信号。

```sh
java -jar build/libs/mi-plc-cli.jar build examples/drain.st --cpu "risc_2,cisc_2" -o drain.mirm
java -jar build/libs/mi-plc-cli.jar test drain.mirm --input rig.FLOODED=1 --expect drain.RUN=1
java -jar build/libs/mi-plc-cli.jar test drain.mirm --input rig.FLOODED=0 --expect drain.RUN=0
```

`drain.mirm` 是可以独立执行的二进制镜像。上面的命令把两份不同的机器码放进一个文件，RISC II 启动时选 `TEXT_RISC`，CISC II 选 `TEXT_CISC`。`test` 会在两边分别检查水泵输出。编译失败时原镜像保留。

只用一种[处理器](../docs/plc.md)时，单独指定它的型号可省下另一架构占用的 ROM 空间。若要给两条产线分别备片，可用不同的输出名。

```sh
java -jar build/libs/mi-plc-cli.jar build examples/drain.c --cpu risc_2 -o pump-risc.mirm
java -jar build/libs/mi-plc-cli.jar build examples/drain.c --cpu cisc_2 -o pump-cisc.mirm
```

把单架构镜像插到另一架构的控制器，开机自检会报 `POST_04_ARCH_MISMATCH`。要比较两套程序的周期和功率，运行 `simulate examples/drain.c --cpu risc_2,cisc_2 --input rig.FLOODED=1`。

## 看编译结果

```sh
java -jar build/libs/mi-plc-cli.jar asm examples/drain.st --cpu risc_2
java -jar build/libs/mi-plc-cli.jar build examples/drain.mrasm -o pump-r.mirm
java -jar build/libs/mi-plc-cli.jar build examples/drain.mcasm -o pump-c.mirm
java -jar build/libs/mi-plc-cli.jar disasm pump-c.mirm
java -jar build/libs/mi-plc-cli.jar simulate pump-r.mirm --scans 2 --input rig.FLOODED=1
```

- `MIRM` 是完整镜像的大小，选 ROM 时看这个数。`TEXT` 包含当前机型的全部可执行代码。`user` 排除共享库，与游戏编辑器里的「用户代码」对应。
- `cycles` 显示扫描用量和上限。`missing` 列出读过但没有提供的输入。若泵没开，先查这里，再核对 `writes`。
- `--input` 和 `--expect` 保留设备标签的大小写。`rig.flooded` 与 `rig.FLOODED` 指同一点，`Rig` 与 `rig` 是不同设备。同一方向的同一个点只填一次。
- `check` 只做检查。`verify` 校验镜像。`--help` 列出链接、参数、库和容量选项。

支持混合源码 `.mipl`、梯形图 `.ld`、功能块图 `.fbd`、顺序功能图 `.sfc`、结构化文本 `.st`、基础控制器规则 `.rules`、C `.c` 和[两种汇编](../docs/plc-asm.md)。

## 编译 C 程序

C 入口为 `void scan(void)` 或 `int main(void)`，每次扫描调用一次。默认每刻扫描，使用 `MI_SCAN(1)` 到 `MI_SCAN(20)` 设置间隔。控制库是 [miplcstd.h](include/miplcstd.h)。[设备读写与延时示例](../docs/plc.md#用-c-编写控制程序)说明了如何在游戏里使用。

```sh
java -jar build/libs/mi-plc-cli.jar build examples/drain.c --cpu "risc_2,cisc_2" -o drain.mirm
java -jar build/libs/mi-plc-cli.jar test drain.mirm --input rig.FLOODED=1 --expect drain.RUN=1
java -jar build/libs/mi-plc-cli.jar build examples/tank.c -I examples/include --pack ../mi-machines/src/main/resources --map tank.map -o tank.mirm
java -jar build/libs/mi-plc-cli.jar test tank.mirm --input tank.LEVEL=22 --expect pump.RUN=1
```

[tank.c](examples/tank.c) 同时用到三个来源。内置库随编译器提供。`-I` 添加本地目录，也可以用 `--header plant.h=examples/include/plant.h` 指定单个文件。`--pack` 接受含有 `data/` 的文件夹或 ZIP，服主可以直接给玩家同一份数据包。用 `--map` 查看实际引用的头文件及其 SHA-256。编译器将换行统一为 LF，并去掉 UTF-8 BOM。若出现差异，请先核对服务器「头文件 → 查看」显示的摘要前缀。

把 `tank.mirm` 和 `tank.map` 一起保存。在 PowerShell 里执行 `Get-FileHash tank.mirm, tank.map -Algorithm SHA256`，对照游戏中按 **F3 + H** 后程序 ROM 上的 `MIRM` 和 `MAP` 前 16 位。只有一项时，先找烧录时留下的符号表。仅改注释也可能改变行号。

遇到运行时故障，用十六进制 PC 查 `.map` 中的 `LINE`。例如 `LINE 001000 001008 8 15 28 program.c` 对应 `0x1000` 到 `0x1007`，从第 8 行第 15 列开始。若地址落在共享算术库，直接模拟原始源文件还可以看到调用它的表达式。

### C 类型和调用约定

这是面向 MI 控制器的独立运行环境。支持基本运算、分支、循环、函数与递归、数组、数据指针、枚举、结构体、联合体、`typedef` 和常用预处理指令。使用 `stdint.h`、`stdbool.h`、`stddef.h`、`limits.h`、`stdarg.h` 和 `math.h` 的内置定义。没有操作系统、动态堆或宿主标准库。请用 `float`，不支持 `double`、`long long`、变长数组及函数指针。

| 类型 | 大小及自然对齐 |
|---|---|
| `_Bool`、`char`、`signed char` | 1 字节，普通 `char` 无符号 |
| `short`、`unsigned short` | 2 字节 |
| `int`、`long`、枚举、`float`、指针 | 4 字节，浮点为 binary32，指针保存 24 位客户机总线地址 |

小端存储。结构体成员按自然边界排列，末尾补齐到最大成员对齐。联合体成员共享起点。指针仅能解引用 RAM 与保持区，CPU 实际可达范围仍取决于型号。已知长度的数组会检查下标。退化为指针后，调用者负责传递和校验元素个数。

### 从 C 调用汇编

用 `--module path/to/file.mrasm` 或 `--module path/to/file.mcasm` 追加同架构模块。模块用 `.global` 导出函数，在 C 里用同名原型声明。汇编也可调用同一源文件中的 C 函数。模块可有代码和只读常量，变量在 C 中分配并通过参数传递。此接口只链接 MI 目标代码。

- **RISC**　前四个参数用 R0–R3，其余从入口 SP 起按序排列。结果用 R0。保留 R4–R11 和 SP。嵌套调用前用 `PUSH {LR}` 保存返回地址，返回时用 `POP {PC}`。
- **CISC**　调用者从右向左压入参数并负责清栈。CISC II 的首参在入口 SP + 2，结果用 DX:AX。CISC III 的首参在 ESP + 4，结果用 EAX。保留 BP、SP 及其 32 位对应寄存器。
- **参数**　每个槽 4 字节，窄整数先扩展，浮点传原始位。传值的结构体或联合体由调用者复制后传地址。返回聚合值时第一个参数为调用者提供的结果地址。可变实参按标量提升后放进连续槽，固定参数之后追加槽首地址和个数。`va_arg` 按提升后的类型取值，浮点仍取 `float`。

## 试启动一片 BIOS

工厂中控的 B 槽可装自制固件。源码头写 `#@target bios`，入口在开机自检时运行。自制固件还可登记键鼠服务，在主片发起输入请求时再次运行入口。下面用 [boot.c](examples/boot.c) 生成双架构镜像，分两次给它不同的 SRAM。

```sh
java -jar build/libs/mi-plc-cli.jar build examples/boot.c --cpu "risc_2,cisc_2" --rom 16384 -o boot.mirm
java -jar build/libs/mi-plc-cli.jar test boot.mirm --ram 32768 --expect "@HOLD=64"
java -jar build/libs/mi-plc-cli.jar test boot.mirm --ram 65536 --expect "@HOLD=0"
```

第一轮应看到 `POST=HOLD`，第二轮应看到 `POST=HANDOFF`。这里的 `--rom` 指 B 片容量。要测试读取主片、恢复片，可以加上 `--main-rom drain.mirm` 和 `--rescue-rom backup.mirm`。主片默认用装得下文件的最小规格，也可用 `--main-capacity 65536` 指定容量。只指定容量可模拟一片空白主 ROM。所有容量以字节为单位。

原厂 BIOS 不提供键鼠驱动。试一下 [B 片改键例程](examples/boot-input.c)，看它能否在 X0 登记输入服务。`@INPUT_MASK` 为 1 表示 X0，2 表示 X1，3 表示两槽，0 表示未登记。离线 `hid` 只模拟未接入的卡，不接触电脑键鼠。进游戏后请按[接线和烧录步骤](../docs/plc.md#用键鼠控制中控)测试实际按键。

```sh
java -jar build/libs/mi-plc-cli.jar test examples/boot-input.c --cpu "risc_2,cisc_2" --x0 hid --expect "@INPUT_MASK=1"
```

用 `bios-example` 取得与游戏中「诊断示例」相同的源码。把型号换成实际装配的 CPU，RISC 使用 `.mrasm`，CISC 使用 `.mcasm`。用 UTF-8 保存输出。

```sh
java -jar build/libs/mi-plc-cli.jar bios-example risc_3 > console.mrasm
java -jar build/libs/mi-plc-cli.jar build console.mrasm --cpu risc_3 --rom 16384 -o console.mirm
java -jar build/libs/mi-plc-cli.jar test console.mirm --expect "@VIDEO=1" --expect "@HOLD=0"
```

`@VIDEO=1` 表示固件登记了自制显示入口。工具会分别试接和断开屏幕。`@TTY_BYTES` 可检查启动时输出的文本字节数。启动检查不执行主片中的控制程序。要看画面，在游戏里将 `console.mirm` 拖入[中控 BIOS 编辑器](../docs/plc.md#写自己的-bios)，在普通编辑器运行 [scroll.c](examples/scroll.c)。

要找启动超时的位置，运行 `simulate console.mrasm --cpu risc_3 --central --ram 65536`。保留源文件和引用的头文件时，诊断会带上文件、行、列和处理器停机时的 PC。直接运行无源码的 `.mirm` 时，用 PC 和原构建的符号表排查。

### 离线检查开机时的网卡和模拟量卡

按[双机启动练习](../docs/plc.md#在主程序启动前交换数据)准备的程序可以先离线测试。每次执行都会创建一块独立主板。下例用同一份双架构镜像检查 RISC II 和 CISC III 的断线处理。请在 `mi-plc` 目录执行。

```sh
java -jar build/libs/mi-plc-cli.jar build examples/boot-loader.c --cpu "risc_2,cisc_3" -o loader.mirm
java -jar build/libs/mi-plc-cli.jar build examples/boot-link.c --cpu "risc_2,cisc_3" --main-rom loader.mirm --lib-rom loader.mirm --x0 nic --x1 adc=15 -o link.mirm
java -jar build/libs/mi-plc-cli.jar test link.mirm --cpu "risc_2,cisc_3" --main-rom loader.mirm --lib-rom loader.mirm --x0 nic --x1 adc=15 --expect "@FRAMES=8" --expect "@HOLD=2"
```

构建检查遇到第一条实际发送时显示 `POST=WAIT_HARDWARE`。执行 `test` 或 `simulate` 才会给模拟卡时钟。这里没有另一台中控，甲的第 8 帧发送未交付，程序选择停在 2。把源码中的 `LOCAL 1` 改成 `LOCAL 2`，重新构建，改查 `@FRAMES=35` 和 `@HOLD=3`，就能验证乙轮询 32 次后的处理。真实互发请在游戏内接线。

- `--x0` 和 `--x1` 可填 `hid`、`nic`、`fast-nic` 或 `adc=0` 至 `adc=15`。省略表示空槽。模拟量卡按每级 273 采样，15 对应 4095。
- `@X0_PERIOD`、`@X0_DUTY` 检查 X0 模拟量卡的周期和占空值。检查另一槽时将 X0 换成 X1。
- `--lib-rom` 指定普通 LIB 镜像，`--rescue-rom` 指定恢复片。两者占同一个插槽，每次只能用其一。所有输入镜像都只读。

## 升级旧世界

先退出游戏或停服，保留一份完整备份。下面用 `Factory` 做只读预检，再把结果写到新目录 `Factory-v2`。第二条命令需要足够容纳整个世界的磁盘空间。

```sh
java -jar build/libs/mi-plc-cli.jar world-check "../saves/Factory"
java -jar build/libs/mi-plc-cli.jar migrate "../saves/Factory" -o "../saves/Factory-v2"
```

- 预检会列出机箱坐标、缺件、暂存程序和不能自动处理的 ROM。单独存放的旧程序片默认保留。确认它们都用同一型号时，才给两条命令加上例如 `--cpu risc_2`。机箱始终按实际 CPU 编译。数据包库可用 `--lib mi:math=math.mipl` 提供。
- 在新世界的 `.mi-upgrade/run-1/report.tsv` 里查找 `REVIEW`。同目录的 `original-*.nbt` 保留对应原件。程序冲突、缺库或容量不足时先解决问题，再手动烧录。
- 转换过的机箱停机等待检查。核对标签、单位、安全输出、库存预留和订单，再分区开机。旧任务从头开始。基础控制器需在规则编辑器重新编译。
- **回退请恢复完整备份。** 不要用旧版打开升级后的世界。新产量无法自动合并回旧存档。
