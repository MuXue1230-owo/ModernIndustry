# MI PLC 离线编译器

用 Java 21 在游戏外编译程序、查看目标汇编、测试设备信号。示例都以本目录为工作目录。
从源码构建时，在仓库根目录执行 `./gradlew :mi-plc:cliJar`，然后进入 `mi-plc`。Windows 使用 `gradlew.bat`。

## 测试一个排水联锁

[ST](examples/drain.st)、[RISC ASM](examples/drain.mrasm) 和 [CISC ASM](examples/drain.mcasm) 三份程序做同一件事。采掘机组报告涌水时打开水泵，涌水消失时关闭。测试只检查控制信号。

```sh
java -jar build/libs/mi-plc-cli.jar build examples/drain.st --cpu "risc_2,cisc_2" -o drain.mirm
java -jar build/libs/mi-plc-cli.jar test drain.mirm --input rig.FLOODED=1 --expect drain.RUN=1
java -jar build/libs/mi-plc-cli.jar test drain.mirm --input rig.FLOODED=0 --expect drain.RUN=0
```

`drain.mirm` 是可以独立执行的二进制镜像。这里同时装入了两套机器码，每次测试都会分别执行两套。只用一款处理器时，把 `--cpu` 的值换成[对应型号](../docs/plc.md)。编译失败时原镜像保留。

## 看编译结果

```sh
java -jar build/libs/mi-plc-cli.jar asm examples/drain.st --cpu risc_2
java -jar build/libs/mi-plc-cli.jar build examples/drain.mrasm -o pump-r.mirm
java -jar build/libs/mi-plc-cli.jar build examples/drain.mcasm -o pump-c.mirm
java -jar build/libs/mi-plc-cli.jar disasm pump-c.mirm
java -jar build/libs/mi-plc-cli.jar simulate pump-r.mirm --scans 2 --input rig.FLOODED=1
```

- `MIRM` 决定 ROM 至少要多大。`TEXT` 是当前机型的可执行代码大小。
- `cycles` 显示扫描用量和上限。`missing` 列出读过但没有提供的输入。若泵没开，先查这里，再核对 `writes`。
- `check` 只做检查。`verify` 校验镜像。`--help` 列出链接、参数、库和容量选项。

支持混合源码 `.mipl`、梯形图 `.ld`、功能块图 `.fbd`、顺序功能图 `.sfc`、结构化文本 `.st`、基础控制器规则 `.rules`、[两种汇编](../docs/plc-asm.md)。C 语言在后续规划中，当前编译器不接受 `.c` 文件。
