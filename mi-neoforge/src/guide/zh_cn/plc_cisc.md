## arch mi:cisc_cpu_3 CISC 架构与内存模型
从零基础计算机底层原理（补码、小端序、IEEE 754 浮点）出发，全面掌握 MI-CISC 变长指令集、双代硬件与完整总线布局。

### basics mi:integrated_circuit 零基础汇编：补码、小端与浮点
直接驾驭 CPU 前，先打通四条硬件工程师的底层直觉：

- **取指—译码—执行**：CPU 从 `PC` 指向的 ROM/RAM 读出机器字节，译出操作码与寻址模式，在寄存器和 ALU 里算出结果，再把 `PC` 推进到下一条指令。汇编语言就是机器码一对一的人类可读助记符。
- **二进制补码（Two's Complement）**：负数用「按位取反再加 1」编码：求 `-1` 先把 `1`（`0x0001`）取反得 `0xFFFE` 再加 1 得 **`0xFFFF`**（32 位 **`0xFFFFFFFF`**）；8 位有符号范围 `-128`（`0x80`）到 `+127`（`0x7F`）。加减法电路无需区分正负即可一次算完！
- **小端字节序（Little-Endian）**：低位字节放在低地址。32 位数 `0x12345678` 在内存中从低到高依次排为 **`78 56 34 12`**（`addr+0=0x78, +1=0x56, +2=0x34, +3=0x12`）。所以 16 位 CISC II 读 32 位槽 `57344` 时，`[57344]` 是低 16 位、`[57346]` 是高 16 位。
- **IEEE 754 单精度浮点解剖**：32 位按 `1 位符号 | 8 位偏置指数(偏置127) | 23 位尾数` 排列。手算 `1.0f`：符号 `0`、指数 `0+127=127`（`01111111₂`）、尾数全 0 → `0011_1111_1000_0000...₂ =` **`0x3F800000`**！而 `+0.0` 是 `0x00000000`、`-0.0` 是 `0x80000000`，低 31 位全 0——这就是排水例程用 `AND EAX, 2147483647`（`0x7FFFFFFF`）1 周期判浮点零值的奥秘！

### models mi:high_speed_processor CISC II 与 CISC III 对比
MI-CISC 是面向高代码密度与硬件工业加速的变长指令架构（单条指令 1–7 字节），覆盖两档处理器：

| 指标 | 高速数据处理器（`cisc_2`） | CISC CPU III（`cisc_3`） |
|---|---|---|
| 原生位宽 / 默认模式 | 16 位（`CR0 = 1`） | 32 位（`CR0 = 2`） |
| 通用寄存器 | `AX..DI`（16 位）、`AL..BH`（8 位） | `EAX..EDI`（32 位）、`AL..BH`（8 位） |
| 普通指针地址空间 | 16 位（`0x0000–0xFFFF`） | 24 位扁平总线（`0x000000–0xFFFFFF`） |
| 硬件 FPU（`0F10–0F18`） | 无（执行触发非法指令） | 有（单精度 IEEE 754） |
| 默认周期（PLC / 中控） | 8,192 / 32,768 | 32,768 / 131,072 |
| 动态选频上限 | 4 MHz | 16 MHz |

两款 CPU 共享全部工业硬件扩展：**硬件 RLO 梯形指令**（`0F80–0F8D`）、**16 条硬件功能块**（`0F90–0F9F`）、**原子数组块**（`61–63`）与 **双字串指令**（`REP MOVSD`/`REP STOSD`），书末「CISC 指令」分类收录了全部 **204 条**机器编码。

### regs mi:integrated_circuit 寄存器、控制字与标志位
MI-CISC 拥有 8 个编号为 `0..7` 的通用寄存器：

| 编号 | 32 位 | 16 位 | 显式 8 位（`r8`） | 8 位模式低字节 | 常用角色 |
|---:|---|---|---|---|---|
| 0 | `EAX` | `AX` | `AL` | `AL` | 累加器、返回值、`REP STOSD` 填充值 |
| 1 | `ECX` | `CX` | `CL` | `CL` | `LOOP` 与 `REP` 计数器 |
| 2 | `EDX` | `DX` | `DL` | `DL` | CISC II 32 位返回值高半字 |
| 3 | `EBX` | `BX` | `BL` | `BL` | 通用基址、被调者保存 |
| 4 | `ESP` | `SP` | `AH` | `SPL` | 堆栈指针（向下生长，不可作 SIB 变址） |
| 5 | `EBP` | `BP` | `CH` | `BPL` | 栈帧指针、被调者保存 |
| 6 | `ESI` | `SI` | `DH` | `SIL` | 源址指针、数组块描述符指针 |
| 7 | `EDI` | `DI` | `BH` | `DIL` | 目标指针、`REP` 目的地址 |

- **控制寄存器**（`RDCR r32, CRx` / `WRCR CRx, r32`，编码 `0F 01`）：`CR0`（位宽模式 `0=8位 / 1=16位 / 2=32位`）与 `CR_LIMIT`（地址上限 ≤ `0xFFFFFF`）。注意 `RDCR`/`WRCR`、`MMIO.R32`/`W32` 与 FPU 指令始终使用 `EAX..EDI` 寄存器名。
- **状态标志**：`S`（符号）、`Z`（零）、`P`（低字节偶校验）、`C`（进位/减法借位）、`O`（有符号溢出），外加独立的 **1 位 `RLO`（梯形逻辑结果）**。
- **16 种条件码**：`O/NO`、`B/AE`（无符号 `<` / `≥`）、`E(Z)/NE(NZ)`、`BE/A`（无符号 `≤` / `>`）、`S/NS`、`P/NP`、`L/GE`（有符号 `<` / `≥`）、`LE/G`（有符号 `≤` / `>`）。

### memmap mi:ram_64m 总线布局与 I/O 映射槽
MI-CISC 统一编址内存与外设，所有标量均为小端字节序：

| 地址区间 | 用途 |
|---|---|
| `0x000000–0x00003F` | 中断向量表 IVT（16 个 4 B 入口；向量 4 访存异常、向量 5 同步服务） |
| `0x000040–0x000FFF` | BIOS（`0x0040`）与 Mask ROM（`0x0800`） |
| `0x001000–0x007FFF` | 主用户 ROM 代码与只读常量（扩展 ROM 位于 `0x0B0000–0x0FFFFF`） |
| `0x008000–0x00BFFF` | 低区 16 KiB SRAM；**栈自 `0xC000` 向下生长** |
| `0x00C000–0x00DFFF` | NVRAM 掉电保持区（最高 8 KiB） |
| `0x00E000–0x00E7FF` | **512 个输入槽**（第 `n` 槽为 `0xE000 + 4*n`，即 `57344 + 4*n`） |
| `0x00E800–0x00EFFF` | **512 个输出槽**（第 `n` 槽为 `0xE800 + 4*n`，即 `59392 + 4*n`） |
| `0x00F000–0x00F3FF` | SYS / MBOX / PROBE / GPIO / TIMER / UART / 主板桥（`0xF300`） |
| `0x00F400–0x00FBFF` | 工厂中控 SPI 扩展卡 `X0`（`0xF400`/`0xF500`）与 `X1`（`0xF800`/`0xF900`） |
| `0x010000–0x0AFFFF` | 传统 640 KiB 扩展 SRAM（仅 32 位可直寻，超出部分用 `0xF300` MMU 分页） |

## native mi:program_card 语法、寻址与排水对比
通过 16 位与 32 位双排水实战，掌握 MI-CISC 汇编段指令、后缀规则与 ModR/M / SIB 复杂寻址。

### cisc mi:water_pump 16 位与 32 位排水实战
编写独立汇编程序时，文件头声明 `#@language cisc_asm`、`#@isa cisc`，并用 `#@input <槽号> <测点> <类型>`、`#@output <槽号> <测点> <类型>` 绑定硬件槽位。程序从 `.global main` 与 `main:` 进入，每次扫描结束必须执行 **`HLT`**。

因为 `rig.FLOODED` 是 32 位 IEEE 754 浮点数（`+0.0` 与 `-0.0` 仅符号位不同，低 31 位全 0），下面两份排水程序分别展示 **CISC II（16 位 `AX` 分读两半字）** 与 **CISC III（32 位 `EAX` 一次掩码）** 如何用 `SETCC NE` + `RLO.ST AL` 驱动输出槽 `59392`（`0xE800`）：

@example drain.mcasm

@example drain32.mcasm

### syntax mi:circuit_board 汇编指令、段与后缀规则
MI-CISC 汇编器支持以 `;` 开头行注释及标准伪指令：

- **段切换**：`.text`（代码）、`.rodata`（只读常量）、`.data`（初始化全局变量）、`.bss`（零初始化变量）、`.retain`（掉电保持区）、`.section <名>`。
- **符号与数据**：`.global <标签>` 导出入口或跨模块符号（**链接器铁律：`main:` 必须位于 `.text` 段 0 偏移处，辅助子程序一律写在 `main` 的 `HLT` 之后！**）；`.byte`（1 B）、`.short`（2 B）、`.word`（4 B 数值常量）、`.space <字节数>`、`.align 1|2|4`（硬件功能块实例前务必写 **`.align 4`**！）。
- **显式操作数后缀**：日常直接写 `ADD`、`MOV`、`CMP` 由汇编器按操作数自动选型；需要精确控码时可指定 `.M8` / `.MW`（内存/r/m 在左）、`.R8` / `.RW`（寄存器在左）、`.A8` / `.AW`（累加器+立即数）、`.I8` / `.IW`（寄存器+立即数）。
- **跳转别名**：`JZ` / `JNZ` 自动映射到 `JE` / `JNE`；符号跳转默认选 16 位长跳 `.L`，已知距离在 `-128..+127` 字节内时可显式加 `.S` 省空间。

### addressing mi:ram_1m ModR/M 与 SIB 寻址精通
MI-CISC 的寻址能力几乎覆盖所有数组与结构体访问模式，全部统一用方括号 `[...]` 书写：

| 寻址写法 | 示例 | 说明 |
|---|---|---|
| 绝对地址 / 符号 | `[57344]`、`[buf]` | CISC II 为 16 位，CISC III 为 24 位 |
| 寄存器间接 | `[ESI]`、`[BX]` | 零位移单字节 ModR/M（`BP`/`EBP` 自动带 8 位 0 位移） |
| 基址加位移 | `[EBP-8]`、`[SI+12]` | 自动选 8 位或 16 位有符号位移，可加 `:8`/`:16` 强制宽度 |
| **SIB 比例变址** | `[EBX+ECX*4+8]` | 比例因子支持 `1`、`2`、`4`、`8`；**`ESP`/`SP` 不可作变址**；可写 `[SIB:...]` 强制生成 SIB 字节 |
| 有效地址计算 | `LEA EAX, [EBX+ECX*4+16]` | 只算地址不访存，1 周期完成带偏移的乘加运算 |

单条 CISC 指令总长度不得超过 **7 字节**；注意 CISC 不支持 `[symbol+8]` 写法，访问结构体成员须先把符号地址装入寄存器（`MOV EBX, sym`）再用 `[EBX+8]`！另记住 **`LEA` 神技**：`LEA EAX, [EBX+EBX*4+10]` 仅耗 **1 周期**就算出 `5 × EBX + 10`（比 8 周期 `MUL` 快 8 倍！）。下面用 SIB 寻址 1 周期步进求和 4 个 32 位槽：

```cisc_3_asm
.global main
main:
    MOV EBX, 57344
    MOV ECX, 0
    MOV EAX, 0
loop_sum:
    ADD EAX, [EBX+ECX*4]
    INC ECX
    CMP ECX, 4
    JL.S loop_sum
    MOV [59392], EAX
    HLT
```

## flow mi:cisc_cpu_3 运算、控制流、栈帧与 FPU
系统掌握整数算术、移位、条件转移、CISC II/III 调用约定以及 CISC III 硬件浮点引擎。

### alu_flow mi:high_speed_processor 算术、移位、分支与 LOOP
- **基本算术与逻辑**：`ADD` / `ADC`（带进位）、`SUB` / `SBB`（带借位）、`AND`、`OR`、`XOR`、`CMP`、`INC`、`DEC`（`INC`/`DEC` 更新 `SZPO` 且**保留 `C` 标志**，非常适合多字加法循环！）。
- **乘除与移位**：`MUL`（`2 × W/8` 周期）、`SDIV` / `UDIV`（`4 × W/8` 周期，除零触发除零故障）；`SHL`、`SHR`（逻辑右移）、`SAR`（算术右移）均为 `RW` 形式（移位次数来自右侧寄存器或内存，不能写立即数）。
- **循环指令 `LOOP rel8`（`C9`）**：将 `CX`/`ECX` 减 1，若减后非零则短跳回循环头（不跳 1 周期、跳 2 周期，不改标志位）。

```cisc_2_asm
.global main
main:
    MOV AX, [57344]
    MOV BX, 2
    SHL AX, BX
    MOV CX, 3
acc:
    ADD AX, 5
    LOOP acc
    MOV [59392], AX
    HLT
```

### traps mi:level_sensor 有符号与无符号跳转及多字运算
初学汇编最容易踩的坑，是混用**有符号条件跳转**与**无符号条件跳转**：`CMP A, B` 硬件永远只做一次减法 `A - B`，同一对数 `0xFFFF` 与 `0x0001`，当有符号数看是 `-1 < 1`（`JL` 成立），当无符号地址/计数看则是 `65535 > 1`（`JA` 成立）！

| 比较关系 | 有符号数（`int`） | 无符号数（地址、`uint`） |
|---|---|---|
| `<` / `≤` | `JL` / `JLE` | `JB` / `JBE` |
| `>` / `≥` | `JG` / `JGE` | `JA` / `JAE` |
| `=` / `≠` | `JE` (`JZ`) / `JNE` (`JNZ`) | `JE` (`JZ`) / `JNE` (`JNZ`) |

**16 位 CISC II 做 32 位高精度加法**：先用 `ADD` 算低 16 位产生进位 `C`，紧接着用 `ADC` 算高 16 位把进位加上（减法则用 `SUB` + `SBB`）：

```cisc_2_asm
.global main
main:
    MOV AX, [57344]
    MOV DX, [57346]
    ADD AX, [57348]
    ADC DX, [57350]
    MOV [59392], AX
    MOV [59394], DX
    HLT
```

### stack_abi mi:program_card 子程序、栈帧与 C 混编
MI-CISC 通过 `CALL`（`C4` 相对 / `C5` 间接）将返回地址压栈，子程序以 `RET`（`C3`）或带平栈字节数的 `RET imm16`（`C2`）返回。与 MI-C 混编时必须遵守标准调用约定：

- **硬件栈帧在 RAM 里的逐字节布局（以 CISC III 为例，栈自高地址向低地址生长）**：

```text
高地址  [EBP+12]  第 2 个参数 arg1
        [EBP+8]   第 1 个参数 arg0
        [EBP+4]   CALL 压入的返回地址
  EBP → [EBP+0]   被调方保存的旧 EBP
        [EBP-4]   第 1 个局部变量
低地址  [ESP]     当前栈顶
```

- **传参**：调用方按从右到左依次 `PUSH`，调用返回后由调用方清理参数栈（`CISC II` 每槽 2 字节，首参位于入口 `SP+2`；`CISC III` 每槽 4 字节，首参位于入口 `ESP+4`）。
- **返回值**：CISC III 放 `EAX`；CISC II 16 位放 `AX`，32 位放 `DX:AX`（`DX` 高半字、`AX` 低半字）。
- **寄存器保护**：`EAX`/`ECX`/`EDX`（`AX`/`CX`/`DX`）为调用者保存；`EBX`/`ESI`/`EDI`/`EBP`（`BX`/`SI`/`DI`/`BP`）与 `ESP`/`SP` 必须由被调者压栈保护。

```cisc_3_asm
.global main
main:
    MOV EAX, [57344]
    PUSH EAX
    CALL clamp_pos
    ADD ESP, 4
    MOV [59392], EAX
    HLT
clamp_pos:
    PUSH EBP
    MOV EBP, ESP
    MOV EAX, [EBP+8]
    CMP EAX, 0
    JGE.S done
    MOV EAX, 0
done:
    POP EBP
    RET
```

### fpu mi:cisc_cpu_3 CISC III 硬件浮点单元
仅 **CISC III** 配备硬件单精度 FPU（编码 `0F10–0F18`），直接操作 `EAX..EDI` 与 32 位内存单元中的 IEEE 754 binary32 比特位：

| 编码 | 指令 | 周期 | 作用 |
|---|---|---:|---|
| `0F10` / `0F11` | `FADD` / `FSUB` | 4 | `r32 = r32 ± r/m32` |
| `0F12` / `0F13` | `FMUL` / `FDIV` | 5 / 12 | `r32 = r32 ×/÷ r/m32` |
| `0F14` | `FSQRT` | 16 | `r32 = sqrt(r/m32)` |
| `0F15` | `FCMP` | 4 | 比较浮点并设置 `SZPCO` 标志 |
| `0F16` / `0F17` / `0F18` | `I2F` / `F2I` / `FROUND` | 4 | 整数转浮点 / 截断转整 / 四舍五入 |

```cisc_3_asm
.global main
main:
    MOV EAX, [57344]
    I2F EBX, EAX
    MOV ECX, 2
    I2F EDX, ECX
    FDIV EBX, EDX
    FROUND EAX, EBX
    F2I EAX, EAX
    MOV [59392], EAX
    HLT
```

## industrial mi:sync_check_relay 工业硬件加速器（CISC 专属）
MI-CISC 的灵魂所在：单条指令直驱梯形 RLO 逻辑、16 种硬件工业功能块以及原子块搬运。

### rlo mi:level_sensor 硬件 RLO 梯形逻辑指令
编码 `0F80–0F8D` 让 CISC 处理器在硅片级直接执行 PLC 触点串并联，全部基于 1 位硬件标志 `RLO`：

- **读入与串并联**（`r/m8` 操作数，非零即 1）：`RLO.LD` / `RLO.LDN`（载入/取反）、`RLO.AND` / `RLO.ANDN`（与/与非）、`RLO.OR` / `RLO.ORN`（或/或非）。
- **输出与置复位**：`RLO.ST`（将 0/1 写回字节）、`RLO.SET`（`RLO=1` 时置 1）、`RLO.RST`（`RLO=1` 时清 0）。
- **分支嵌套与转移**：`RLO.PUSH` / `RLO.POP`（压/弹硬件 RLO 栈）、`SETCC <cc>`（把 16 种算术条件写入 RLO）、`JR rel16` / `JNR rel16`（按 `RLO=1` / `RLO=0` 跳转）。

```cisc_2_asm
.bss
start_btn: .space 1
stop_btn:  .space 1
motor_run: .space 1
.text
.global main
main:
    RLO.LD [start_btn]
    RLO.OR [motor_run]
    RLO.ANDN [stop_btn]
    RLO.ST [motor_run]
    HLT
```

### hw_fb1 mi:sync_check_relay 硬件功能块（一）定时计数
编码 `0F90–0F9F` 用**单条指令**在硬件内完成完整 PLC 功能块更新，并在结束时**自动把 `x[1] != 0` 写入 `RLO`**！所有实例必须放在 **4 字节对齐**（`.align 4`）的 SRAM 中（不对齐立即触发段错误），每字段占 1 个 32 位字（`x[0], x[1], ...`）：

| 指令（编码） | 字数 | 周期 | 32 位字布局 `x[0..n-1]` |
|---|---:|---:|---|
| `HW.TRIGP` (`0F90`) / `HW.TRIGN` (`0F91`) | 3 (12 B) | 2 | `0:IN`, `1:Q(脉冲)`, `2:prev` |
| `HW.SR` (`0F9E`) / `HW.RS` (`0F9F`) | 3 (12 B) | 2 | `0:S`, `1:Q`, `2:R`（`SR` 置位优先，`RS` 复位优先） |
| `HW.TON` (`0F92`) / `HW.TOF` (`0F93`) / `HW.TP` (`0F94`) | 7 (28 B) | 4 | `0:IN`, `1:Q`, `2:PT(毫秒)`, `3:ET(毫秒)`, `4:prev`, `5..6:64位扫描戳` |
| `HW.CTU` (`0F95`) / `HW.CTD` (`0F96`) / `HW.CTUD` (`0F9D`) | 10 (40 B) | 4 | `0:CU(CTD为CD)`, `1:Q`, `2:CD(CTUD)`, `3:R`, `4:LD`, `5:PV`, `6:CV`, `7:prevCU`, `8:prevCD`, `9:QD` |

```cisc_3_asm
.bss
.align 4
ton_box: .space 28
.text
.global main
main:
    MOV EBX, ton_box
    MOV EAX, [57344]
    MOV [EBX], EAX
    MOV EAX, 1000
    MOV [EBX+8], EAX
    HW.TON [EBX]
    MOV EAX, 0
    RLO.ST AL
    MOV [59392], EAX
    HLT
```

### hw_fb2 mi:temperature_sensor 硬件功能块（二）PID 与斜坡
其余 5 条模拟量与信箱硬件功能块同样遵循 4 字节对齐与 `x[1] → RLO` 约定（浮点字段直接存 IEEE 754 binary32 比特）：

| 指令（编码） | 字数 | 周期 | 32 位字布局 `x[0..n-1]` |
|---|---:|---:|---|
| `HW.PID` (`0F97`) | 15 (60 B) | 16 | `0:EN`, `1:OK`, `2:PV`, `3:SP`, `4:MIN`, `5:MAX`, `6:Kp`, `7:Ki`, `8:Kd`, `9:反向标志`, `10:误差e`, `11:积分和`, `12:上次e`, `13:已初始化`, `14:OUT` |
| `HW.ALARM` (`0F98`) | 6 (24 B) | 6 | `0:故障IN`, `1:激活`, `2:确认ACK`, `3:prev`, `4:已确认`, `5:未确认标志` |
| `HW.RAMP` (`0F99`) | 6 (24 B) | 6 | `0:EN`, `1:到达目标`, `2:TARGET`, `3:RATE(单位/秒)`, `4:OUT`, `5:保留` |
| `HW.AVG` (`0F9A`) | 6 (24 B) | 8 | `0:EN`, `1:EN`, `2:VALUE`, `3:时间常数T(秒)`, `4:OUT`, `5:已初始化` |
| `HW.SCALE` (`0F9B`) | 7 (28 B) | 6 | `0:IN`, `1:恒1`, `2:inLo`, `3:inHi`, `4:outLo`, `5:outHi`, `6:OUT` |
| `HW.MBOX` (`0F9C`) | 7 (28 B) | 4 | `0:REQ(自清)`, `1:DONE`, `2:命令`, `3:arg0`, `4:arg1`, `5:BUSY`, `6:结果` |

在仅 16 周期内执行完整防溢出 PID（`HW.PID`），比手写软浮点子程序节省上百周期！下面演示用 6 周期 `HW.ALARM` 实现带确认锁存的工业报警器（故障置位、确认清闪烁、故障消失且已确认才复位）：

```cisc_3_asm
.bss
.align 4
alm: .space 24
.text
.global main
main:
    MOV EBX, alm
    MOV EAX, [57344]
    MOV [EBX], EAX
    MOV EAX, [57348]
    MOV [EBX+8], EAX
    HW.ALARM [EBX]
    MOV EAX, 0
    RLO.ST AL
    MOV [59392], EAX
    HLT
```

### blocks mi:ram_1m 原子数组块与 REP 串指令
MI-CISC 提供两类高频数据搬运与批处理指令（均在首次写前预检完整边界与预算，**不可操作 MMIO 地址**）：

1. **原子数组块**：`ARR_SUM`（`61`）、`ARR_FIND`（`62`）、`ARR_COPY`（`63`），无操作数，执行费仅 **`2 + ceil(N/2)`** 周期。`ESI`/`SI` 指向 16 字节描述符：
   - `+0`：`src` 源地址（32 位）
   - `+4`：`ARR_FIND` 为查找值、`ARR_COPY` 为目标地址、`ARR_SUM` 忽略
   - `+8`：`N` 元素个数（`0..256`）
   - `+12`：`width` 元素字节宽（`1`、`2` 或 `4`）
   - `ARR_SUM` 将总和写进 `EAX`/`AX`；`ARR_FIND` 返回首个匹配下标（未找到返回 `-1`）；`ARR_COPY` 先暂存再写回，支持源目重叠！
2. **双字串指令**（执行费 **`2 + N`** 周期）：
   - `REP MOVSD`（`F3A5`）：从 `ESI`/`SI` 向 `EDI`/`DI` 拷贝 `ECX`/`CX` 个 32 位双字，并推进双指针、清零 `ECX`。
   - `REP STOSD`（`F3AB`）：用 `EAX` 填充 `EDI`/`DI` 起 `ECX`/`CX` 个双字。

```cisc_3_asm
.data
.align 4
vals: .word 10, 20, 30, 40
desc: .word 0, 0, 4, 4
.bss
.align 4
scratch: .space 16
.text
.global main
main:
    MOV EDI, scratch
    MOV ECX, 4
    MOV EAX, 0
    REP STOSD
    MOV EAX, vals
    MOV [desc], EAX
    MOV ESI, desc
    ARR_SUM
    MOV [59392], EAX
    HLT
```

## system mi:rom_3 系统指令、BIOS 与桥接访存
直驱中断、屏幕服务、主板 32 位桥寄存器以及性能审计。

### interrupts mi:dot_matrix_display 中断、SVC 与诊断屏幕
- **软中断与服务**：`INT imm8`（`CA`）与 `SVC imm8`（`CD`）均耗 4 周期。常用屏幕与硬件服务：`INT 16`（打印 `AX`/`EAX` 单字节）、`INT 18`（`AX,CX,DX,BX` 或 `EAX,ECX,EDX,EBX` 传命令与坐标画点/画线/清屏）、`INT 21`（查 SRAM/VRAM/外设）、`INT 24`（B 槽登记自定义显示入口）。
- **异常与休眠**：`IRET`（`CB`）恢复标志并返回中断前现场；`WFI`（`CE`）在常驻 BIOS 中挂起等待中断；`TRAP`（`CC`）触发调试陷阱；`PROBE imm16`（`0FF0`）零周期打硬件性能探针；`HLT`（`F4`）结束本轮扫描。

```cisc_2_asm
.global main
main:
    MOV AX, 79
    INT 16
    MOV AX, 75
    INT 16
    MOV AX, 10
    INT 16
    HLT
```

### fault_irq mi:plc_backplane 编写物理 IVT 异常与中断例程
在常驻 B 槽或系统固件中接管硬件中断与缺页异常（物理 IVT `0x10` 向量 4 为访存异常、`0x14` 向量 5 为同步服务，外设 IRQ 6–13 对应 `0x18..0x34`），必须遵守三条铁律：

1. **现场零破坏**：入口第一时间 `PUSH` 全部会改动的寄存器，退出前按严格相反顺序 `POP`，最后用 **`IRET`**（`CB`）同时恢复标志位并回到 `MI_EPC`。
2. **清除中断源（w1c）**：GPIO/Timer/UART/SPI 外设中断需向对应状态寄存器写 `1` 清挂起位，否则 `IRET` 后立刻重入死循环。
3. **缺页恢复**：读取 `MI_FAULT_ADDR`（`0xF350`）与 `MI_FAULT_INFO`（`0xF354`）修好页表项后再 `IRET`，硬件会自动重试出错指令。

```cisc_3_asm
.global main
main:
    MOV EAX, isr_stub
    MOV [28], EAX
    HLT
isr_stub:
    PUSH EAX
    MOV EAX, 1
    MOV [62092], EAX
    POP EAX
    IRET
```

### bridge mi:ram_64m MMIO.R32 与主板桥寄存器
- **CISC III 访桥**：`0xF300–0xF3AC` 的 32 位主板桥寄存器既可用 `MOV EAX, [0xF38C]` 直接读写，也可用显式 **`MMIO.R32 r32, m`**（`64`）与 **`MMIO.W32 m, r32`**（`65`）标明强顺序 MMIO 访问。
- **CISC II 访桥（16 位半字规则）**：写 `0xF300` 等 32 位控制寄存器时，必须**先写低 16 位地址（`addr`），紧接着写高 16 位地址（`addr+2`）完成原子提交**，两条写指令之间不得穿插其他桥写操作。
- **CISC III 直驱 0xF300 升频示例**：用 `MMIO.R32` 读 `MI_CPU_MAX`（`0xF384 = 62340`）并用 `MMIO.W32` 写入 `MI_CPU_HZ`（`0xF380 = 62336`）拉满 16 MHz：

```cisc_3_asm
.global main
main:
    MMIO.R32 EAX, [62340]
    MMIO.W32 [62336], EAX
    HLT
```

- **性能与 JIT 建议**：热点循环优先把指针放进 `EBX`/`ESI`/`EDI`，用 `LEA` 取代小常数乘法、用 `LOOP` 或 `REP`/`ARR_*` 批量处理；在「CISC 指令」附录的 204 条编码速查与 5 组实战自测里，可随时查核每条机器码的标志位、周期与故障检查条件。
