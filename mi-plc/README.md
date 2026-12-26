# MI PLC 离线编译器与仿真测试工具（CLI）

用 Java 21 在游戏外编译程序、反汇编、联调 64 台虚拟 PLC、试启动自制 BIOS、验证 16 MHz / 256 MiB 分页与 GBR888 彩显，以及迁移旧世界存档。示例均以本目录为工作目录。
从源码构建时，在仓库根目录执行 `./gradlew :mi-plc:cliJar`，然后进入 `mi-plc`。Windows 使用 `gradlew.bat`。

> **配套手册**：[PLC 编程全书](../docs/plc.md) · [MI-RISC / MI-CISC 指令速查表](../docs/plc-asm.md) · 游戏内安装 Patchouli 可阅读《PLC基础入门》、《PLC高阶控制指南》与《MI-C / MI-CISC / MI-RISC 语言精通》五册专著。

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

## 编译一份中文站名，在两种 CPU 上单步核对

从 [station.st](examples/station.st) 复制一份到当前目录。给它加上一个来自共享库的液位百分比。

1. 在 `FUNCTION Tag` 前一行写 `#@use mi:st/percent`。
2. 把 `n, pos : INT;` 改为 `n, pos, fill : INT;`。在程序末尾加一行 `fill := PercentOf(3, 4);`。
3. 把 `A-水泵` 保存为 UTF-8 文本 `expected.txt`，不要加字节序标记、引号或换行。从下面的命令构建镜像，再直接测试这个文件。

```sh
java -jar build/libs/mi-plc-cli.jar build station.st --cpu "risc_3,cisc_3" --pack ../mi-machines/src/main/resources -o station.mirm
java -jar build/libs/mi-plc-cli.jar test station.mirm --expect-text-file name=expected.txt --expect n=4 --expect pos=4 --expect fill=75
```

这里的 `--pack` 读取本体附带的两层 ST 库。只下载离线工具时，可以把 [percent.mipl](../mi-machines/src/main/resources/data/mi/mi/plc_library/st/percent.mipl) 和 [interval.mipl](../mi-machines/src/main/resources/data/mi/mi/plc_library/st/interval.mipl) 存到 `pack/data/mi/mi/plc_library/st/`，然后改用 `--pack pack`。也可以在项目目录用 `--expect-text name=A-01` 核对纯 ASCII 站名。某些 Windows 终端会在 Java 收到参数前替换中文字符，用文件可避免这个问题。

在装有 RISC III 或 CISC III、64 KiB ROM 和 64 KiB RAM 的 PLC 上停机。打开编辑器，拖入同一个 `station.mirm` 并确认写入。退出编辑器，点一次「单步」，翻到变量页。两个架构的 `name` 都应为 `A-水泵`，共 4 个字符，「泵」在第 4 位，`fill` 为 75。运行结果一致，两段机器码和周期数分别计算。保留源码以便以后修改。

## 一次联调 64 台 PLC

先在 `mi-plc` 目录运行下面的命令。示例 [rack.micluster](examples/rack.micluster) 会在本地启动 64 份独立的 CPU、RAM 和端口。它复用同目录的 [ST](examples/drain.st)、[C](examples/drain.c)、[CISC ASM](examples/drain.mcasm) 和 [RISC ASM](examples/drain.mrasm) 排水联锁。

```sh
java -jar build/libs/mi-plc-cli.jar cluster examples/rack.micluster
```

看输出中的 `tick` 和 `scan`。第 1 刻拉高传感器，ST 站每 4 刻扫一次，第 4 刻才写出 1。C 站每刻扫描，第 5 刻收到 1。两种汇编站等到第 8 刻才扫描到这个值。第 9 刻把输入改回 0，第 16 刻所有末端都应停止。末行应有 `stations=64 images=4 wires=63 ticks=16 scans=268 assertions=192`。

试着把 `expect 7 rack*.out:drain.RUN 0` 里的 7 改成 8。工具会列出这一刻与预期不符的站名、观察项、期望值和实测值。改回去后直接重跑即可。加载源码时，运行故障还可定位到对应文件的行列。使用单独的 `.mirm` 只能保证报告机器码位置。

### 缩成自己的测试

在 `examples` 里新建 `my-line.micluster`，和 `drain.st`、`drain.c`、`station.st` 放在一起。

```text
ticks 8
station pump risc_2 drain.st
station fan[1..2] cisc_2 drain.c
station label cisc_3 station.st
wire pump.drain.RUN fan*.rig.FLOODED
input 1 pump.rig.FLOODED 1
input 5 pump.rig.FLOODED off
expect 4 fan*.out:drain.RUN 0
expect 5 fan*.out:drain.RUN 1
expect 8 pump.in:rig.FLOODED off
watch 8 pump.out:drain.RUN
expect-text 8 label.name 'A-水泵'
```

运行 `java -jar build/libs/mi-plc-cli.jar cluster examples/my-line.micluster`。第 8 刻泵的输入应已断开，输出回到 0。末端要到第 9 刻才能收到这个 0。想试不同扫描周期，可以直接替换入口文件，或把已编译的 `.mirm` 放到同一目录。

| 指令 | 用法 |
| --- | --- |
| `ticks N` | 世界刻从 1 开始，最多 4096 刻。总扫描数上限为 65536，编辑器预览为 4096。 |
| `station 名称 CPU 文件` | 共 1 至 64 台。名称用英文字母、数字、下划线和连字符，首字符为字母或下划线。`fan[1..2]` 展开为 fan1 和 fan2。文件路径相对场景目录，用正斜线进入子目录。 |
| `module 站名 文件` | 给指定的 C 或汇编入口追加同架构汇编模块。可重复，最多 16 个。I/O 声明放在入口，已链接的镜像不能再加模块。 |
| `wire 发端.输出 收端.输入` | 每刻先采集所有上刻锁存的输出，再让本刻到期的 CPU 扫描。初值取安全输出。一个输入只有一个驱动源。 |
| `input 刻 站名.输入 值` | 从本刻开始保持，直到下一次改值。`off` 表示移除该输入信号，数值 0 仍是有效信号。 |
| `watch 刻 站名.观察项` | 在指定刻扫描结束后读变量、数组元素、字符串或端口。端口用 `in:` 或 `out:`。可用 `fan*` 选同前缀各站，`*` 选全部。 |
| `expect`、`expect-text` | 在观察项后加期望数值、输入的 `off` 或单引号包围的字符串。字符串内的单引号写两次。检查完整字符串，包括空格。 |

可用 `--pack` 加载数据包中的 ST 库和 C 头文件，用 `--lib`、`--external`、`--header` 和 `-I` 补充本地依赖。参数、内存配置和 `--central` 作用于全组。复用多个不同参数的镜像时，先分别构建，再从场景引用。

离线接线只传递标量端口。场景不会进入存档，也不会模拟物流事务、网卡链路或签发设备回执。需要世界执行的请求会结束测试。回到游戏，用[机房联调](../docs/plc.md#对照多台副机的同一帧)检查真实设备和授权。退出码 0 表示通过，1 表示配置或构建出错，2 表示运行或断言失败。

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

小端存储。结构体成员按自然边界排列，末尾补齐到最大成员对齐。联合体成员共享起点。可用指针访问 CPU 可达的内存和已装设备，访问寄存器时应加 volatile。CPU 仍须遵守有效映射，ROM 只读。已知长度的数组会检查下标。退化为指针后，调用者负责传递和校验元素个数。

### 复用汇编模块

多个入口可以调用同一个纯汇编模块。比如把下面的 RISC 函数存为 `state.mrasm`。

```asm
.global enabled
enabled:
    PUSH {LR}
    MOV R0, #1
    POP {PC}
```

再把以下入口存为 `switch.mrasm`。模块只提供函数，入口保留设备绑定和输出槽。

```asm
#!MI-PLC 2
#@bind drain : pump
#@output 0 drain.RUN BOOL
.global main
main:
    BL enabled
    MOV R1, #59392
    STR R0, [R1]
    HLT
```

执行 `java -jar build/libs/mi-plc-cli.jar test switch.mrasm --module state.mrasm --expect drain.RUN=1`。将 `test` 换成 `build` 并去掉 `--expect drain.RUN=1` 得到已链接的 `switch.mirm`。把这片镜像拖到游戏里的编辑器就能使用，在游戏内重新编译主文件前请保留外部模块。

### 从 C 调用汇编

用 `--module path/to/file.mrasm` 或 `--module path/to/file.mcasm` 追加同架构模块。模块用 `.global` 导出函数，在 C 里用同名原型声明。汇编也可调用同一源文件中的 C 函数。模块可有代码和只读常量，变量在 C 中分配并通过参数传递。此接口只链接 MI 目标代码。

- **RISC**　前四个参数用 R0–R3，其余从入口 SP 起按序排列。结果用 R0。保留 R4–R11 和 SP。嵌套调用前用 `PUSH {LR}` 保存返回地址，返回时用 `POP {PC}`。
- **CISC**　调用者从右向左压入参数并负责清栈。CISC II 的首参在入口 SP + 2，结果用 DX:AX。CISC III 的首参在 ESP + 4，结果用 EAX。保留 BP、SP 及其 32 位对应寄存器。
- **参数**　每个槽 4 字节，窄整数先扩展，浮点传原始位。传值的结构体或联合体由调用者复制后传地址。返回聚合值时第一个参数为调用者提供的结果地址。可变实参按标量提升后放进连续槽，固定参数之后追加槽首地址和个数。`va_arg` 按提升后的类型取值，浮点仍取 `float`。

## 调频、分页与显存

把 [clock-page.c](examples/clock-page.c) 烧进一台专用试验机的主片。它会覆盖页表地址 `0x9000` 和最后一个物理字，并将 `0xA000` 暂时映射到最后一页。先在离线环境验证两个档位，命令在 `mi-plc` 目录执行。

```sh
java -jar build/libs/mi-plc-cli.jar test examples/clock-page.c --cpu "risc_3,cisc_3" --ram 1048576 --scans 2 --expect "echo=2" --expect "ram_hz=4000000" --expect "cpu_hz=16000000"
java -jar build/libs/mi-plc-cli.jar test examples/clock-page.c --cpu "risc_3,cisc_3" --ram "67108864,67108864,67108864,67108864" --scans 2 --expect "echo=2" --expect "capacity=268435456" --expect "ram_hz=16000000"
```

`--ram` 可以填总字节数，也可用逗号分隔的 1 至 4 个实际芯片容量。混插时总线以最慢的芯片为准。第一次扫描选频后，第二次扫描应显示 `/800000` 的周期预算。写 `MI_CPU_HZ=0` 可恢复机型默认预算。

**给现有程序升频。** 主片需要按自己的初值启动时，使用 [boot-clock.c](examples/boot-clock.c)。它把 CPU 设为该型号的最高频率，只把时钟交给主片。用下面的命令试启动一片 RISC II 或 CISC II 固件。

```sh
java -jar build/libs/mi-plc-cli.jar test examples/boot-clock.c --cpu "risc_2,cisc_2" --expect "@CPU_HZ=4000000" --expect "@BOARD_CONTROL=4" --expect "@HOLD=0"
```

在游戏里先给备用机装上每两刻扫描一次的主片，记下周期上限和变量初值。停机，把上面的程序烧进 B 槽。两种 II 级 CPU 在正常温度下都应从第一轮起显示 400,000 周期，主片初值应保持不变。观察温度和负载，停机取出 B 片可恢复出厂预算。整板交接 `MI_KEEP_BOARD` 会覆盖主片的数据区，单纯选频请用 `MI_KEEP_CLOCK`。

原厂 BIOS 只输出单色。要试自制固件的彩色直出，运行以下命令。它用 B 片和 1 MiB SRAM 独立生成 640 × 360 的画面，无需主片。

```sh
java -jar build/libs/mi-plc-cli.jar test examples/boot-gbr.c --cpu risc_3 --ram 1048576 --scans 24 --expect "@RESIDENT=1" --expect "@VIDEO_FORMAT=2" --expect "@VIDEO_BASE=268500992"
```

`@VIDEO` 检查是否登记了自定义显示例程，`@VIDEO_FORMAT` 读取硬件格式。0 交给 BIOS，1 单色，2 每像素依次写绿、蓝、红，3 关闭。彩色帧占 691,200 字节。要核对实际颜色，请在游戏里烧录 [boot-gbr.c](examples/boot-gbr.c)，观察从左起的绿、蓝、红三条和下方灰阶。寄存器和中断用法见[固件教程](../docs/plc.md#对照寄存器检查页表和外设)。

## 试启动一片 BIOS

普通 PLC 和工厂中控的 B 槽都可装自制固件。源码头写 `#@target bios`，入口在开机自检时运行。自制固件还可登记键鼠服务，在主片发起输入请求时再次运行入口。下面用 [boot.c](examples/boot.c) 生成双架构镜像，分两次给它不同的 SRAM。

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

要检查固件执行位置，运行 `simulate console.mrasm --cpu risc_3 --central --ram 65536 --scans 8`。常驻程序会按通电刻数继续执行，用 `--scans` 控制观察长度，可通过 `@PC` 核对结束时的程序计数器。保留源文件和引用的头文件时，诊断会带上文件、行、列和处理器停机时的 PC。直接运行无源码的 `.mirm` 时，用 PC 和原构建的符号表排查。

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
