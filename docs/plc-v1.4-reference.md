# MI 工业计算 v1.4 合并技术表

配合[实施计划](plc-v1.4-plan.md)使用。**两稿冲突时按 M6 修订稿执行**。冻结稿只补充沿用条目。两稿未给出完整定义的项目见[首版开发约定](plc-isa-v1.md)。汇编器、解码器和[指令手册](plc-opcodes-v1.md)共用同一份编码表。

| 输入文档 | SHA-256 |
|---|---|
| 修订稿 `MI-PLC-v1.4-M6.md` | `47ccfc1014bf13f68500ca3ef7072e9272cd5a0fbe0b00e0e0e389ada1016954` |
| 冻结稿《ModernIndustry 工业计算与 PLC 体系架构冻结定稿 v1.4》 | `585f93199c89a81f38f605a229cd27c19e30388aed3ca9caf3dc9340bd8c43b5` |

## 1. 影响兼容性的裁决

| 交界处 | 采用的约定 | 最小回归用例 |
|---|---|---|
| 修订稿 §1–2、§7 | 正式 PLC 仅执行目标机器码，保留游戏内编辑。旧 VM 限迁移测试 | 旧源程序可重新编译，失败留诊断和安全输出。正式包无旧执行入口 |
| §3 硬件 | 首条 SRAM 提供低区。两片 ROM 独立，启动映射所选镜像 | 一条 16 KiB 只有低区。更换启动片后重新 POST |
| §4 指令 | RISC 增加 0x31–33。CISC 0x0F 专用前缀，0x60–6B 按新表 | 单独 0x0F 截断报错，0x60 解 ADC，寄存器 RM=4 不读 SIB |
| §4–5 链接 | FAT 分架构查目标重叠，全部段统一查文件重叠 | 两份 TEXT 同址可行，同载荷偏移拒绝。低模式不可放扩展区 |
| §5.1 主头 | bit6 必置，bit4 必清，bit5 限声明的可写用户数据 | 分别翻转布局位并重算 CRC，验证格式检查拒绝 |
| §6 周期 | 每项只计一次，BL 已含 LR，STOSD 每元素只写 | 见第 4 节推导向量 |
| §6 中断 | 两个 Timer 共用 #7，状态分开锁存 | 同时到期，清 STATUS0 后 STATUS1 仍置位 |

阶段以修订稿 §8 为准。冻结稿 M1-A 拆到 IC-1 的模块边界、IC-2 的总线和 IC-3 的 CPU 状态。M1-B 对应 IC-2，M1-C 至 F 对应 IC-3，M1-G 对应 IC-5。M1-H 的汇编与链接前移到 IC-2，CLI 与编辑器归 IC-6。IC-4 负责高级语言、任务与型号。工厂蓝图和无人值守分别走 M7、M8。

## 2. MI-RISC

IC-2 已把缺少的字段、操作数与执行费补充为[首版开发约定](plc-isa-v1.md)。[逐操作码手册](plc-opcodes-v1.md)由 RISC 和 CISC 编码表生成，保留原稿未给定值的来源说明。

按冻结稿 §2–4 和修订稿 §4 合并。指令定长 4 B，PC 按 4 B 对齐。普通 ALU 取型号位宽 W（8、16、32），低 W 位回绕后零扩展。PC、SP、LR 独立执行 24 位范围检查。

| 寄存器 | 语义 |
|---|---|
| R0～R12 | 32-bit 数据寄存器容器 |
| R13 / SP | 24-bit 物理栈指针 |
| R14 / LR | 24-bit 返回地址 |
| R15 / PC | 24-bit 程序计数器 |
| CPSR | N / Z / C / V / I |

### 格式及条件

| 格式 | 位字段 |
|---|---|
| A | `COND:4 \| OP:6 \| S:1 \| RD:4 \| RN:4 \| RM:4 \| SH_T:2 \| SH_I:5 \| RES:2` |
| B | `COND:4 \| OP:6 \| S:1 \| RD:4 \| RN:4 \| IMM13` |
| C | `COND:4 \| OP:6 \| RD:4 \| IMM16 \| RES:2` |
| D | `COND:4 \| OP:6 \| OFFSET22` |
| E | `COND:4 \| OP:6 \| RN:4 \| W:1 \| REGLIST:16 \| RES:1` |

COND 从 0 到 15 依次为 EQ、NE、CS、CC、MI、PL、VS、VC、HI、LS、GE、LT、GT、LE、AL、NV。RES 位必须为零。保留编码及非法格式走 `FAULT_ILLEGAL_INSTRUCTION`。

### 操作码

| OP | 指令 | 格式 |
|---:|---|---|
| 0x00 | NOP | A |
| 0x01 | MOV | A |
| 0x02 | MVN | A |
| 0x03 | ADD | A |
| 0x04 | ADC | A |
| 0x05 | SUB | A |
| 0x06 | SBC | A |
| 0x07 | AND | A |
| 0x08 | ORR | A |
| 0x09 | EOR | A |
| 0x0A | BIC | A |
| 0x0B | CMP | A |
| 0x0C | CMN | A |
| 0x0D | TST | A |
| 0x0E | TEQ | A |
| 0x0F | MUL | A |
| 0x10 | SDIV | A |
| 0x11 | UDIV | A |
| 0x12 | LSL | A |
| 0x13 | LSR | A |
| 0x14 | ASR | A |
| 0x15 | ROR | A |
| 0x16 | LDRB | B |
| 0x17 | LDRSB | B |
| 0x18 | LDRH | B |
| 0x19 | LDRSH | B |
| 0x1A | LDR | B |
| 0x1B | STRB | B |
| 0x1C | STRH | B |
| 0x1D | STR | B |
| 0x1E | MOVW | C |
| 0x1F | MOVT | C |
| 0x20 | B | D |
| 0x21 | BL | D |
| 0x22 | PUSH | E |
| 0x23 | POP | E |
| 0x24 | SVC | B |
| 0x25 | TRAP | B |
| 0x26 | WFI | A |
| 0x27 | HLT | A |
| 0x28 | FADD | A |
| 0x29 | FSUB | A |
| 0x2A | FMUL | A |
| 0x2B | FDIV | A |
| 0x2C | FSQRT | A |
| 0x2D | FCMP | A |
| 0x2E | I2F | A |
| 0x2F | F2I | A |
| 0x30 | FROUND | A |
| 0x31 | IRET | A |
| 0x32 | ADDA，24 位地址加，越界故障 | A |
| 0x33 | SUBA，24 位地址减，越界故障 | A |
| 0x34～0x3E | Reserved | — |
| 0x3F | PROBE | B |

### 访存与展开

| 指令 | 宽度 | 扩展行为 |
|---|---:|---|
| LDRB | 8-bit | 零扩展 |
| LDRSB | 8-bit | 符号扩展 |
| LDRH | 16-bit | 零扩展 |
| LDRSH | 16-bit | 符号扩展 |
| LDR | 32-bit | 完整读取 |
| STRB | 8-bit | 只写低字节 |
| STRH | 16-bit | 只写低半字 |
| STR | 32-bit | 完整写入 |

- LDR / STR 系列使用有符号 13 位字节偏移。PUSH / POP 按寄存器列表顺序，每项 4 B。
- B / BL 的目标为 `PC + 4 + signExtend(OFFSET22) × 4`。BL 写 LR，嵌套调用先保存 LR。RET 展开为 `MOV PC,LR`。
- MOVW 写低半字，MOVT 写高半字，各自保留另一半。装入 32 位立即数依次用 MOVW、MOVT。比较立即数用显式临时寄存器，不得破坏活值。CMP、CMN、TST、TEQ 只更新标志。
- III 级支持 FPU，缺少能力时执行硬件浮点指令触发故障。工业运算经 BL 调 2 KiB Mask ROM，放不下的库代码链接进用户 TEXT。

## 3. MI-CISC 与调用约定

指令 1–7 B。相对分支从下一条指令起按字节计。超长编码在链接前显式拆分或报错。上电 Mode 0，由 BIOS 按能力升级。EIP、ESP 在低模式按 16 位寻址，Mode 2 检查 24 位上限及 CR_LIMIT。

| 模式 | 数据宽度 | 栈宽度 | 可寻址物理范围 |
|---|---:|---:|---|
| Mode 0 | 8-bit | 16-bit | 0x000000～0x00FFFF |
| Mode 1 | 16-bit | 16-bit | 0x000000～0x00FFFF |
| Mode 2 | 32-bit | 32-bit | 0x000000～0xFFFFFF |

| 寄存器 | 子寄存器 |
|---|---|
| EAX | AX / AH / AL |
| EBX | BX / BH / BL |
| ECX | CX / CH / CL |
| EDX | DX / DH / DL |
| ESI | SI / SIL |
| EDI | DI / DIL |
| EBP | BP / BPL |
| ESP | SP / SPL |
| EIP | IP |
| EFLAGS | 包含条件标志和 RLO |

容器 32 位，写子寄存器保留其他位。显式 r8 的编号 4–7 选择 AH、CH、DH、BH，Mode 0 的 rW 同编号选择 SPL、BPL、SIL、DIL。ModR/M 依次为 `MOD:2 REG:3 RM:3`。MOD 为二进制 00 时无位移或绝对寻址，01、10 分别加有符号 8、16 位位移。11 直接选寄存器，即使 RM=4 也不读 SIB。仅内存形式 RM=4 读取 `SCALE:2 INDEX:3 BASE:3`，有效地址为基址加索引乘 1、2、4 或 8，再加位移。Mode 2 绝对地址编码占 24 位。

### ALU 组与操作数

| 范围 | 操作 |
|---|---|
| 0x00～0x07 | ADD |
| 0x08～0x0E | ADC |
| 0x10～0x17 | SUB |
| 0x18～0x1F | SBB |
| 0x20～0x27 | AND |
| 0x28～0x2F | OR |
| 0x30～0x37 | XOR |
| 0x38～0x3F | CMP |

| 偏移 | 操作数 |
|---:|---|
| 0 | r/m8, r8 |
| 1 | r/mW, rW |
| 2 | r8, r/m8 |
| 3 | rW, r/mW |
| 4 | AL, imm8 |
| 5 | AccW, immW |
| 6 | r8, imm8，仅允许寄存器形式 |
| 7 | rW, immW，仅允许寄存器形式 |

通常以组首加偏移。ADC 偏移 7 单独编码为 0x60，仍为寄存器立即数形式。0x0F 一律读扩展字节。

### 其他单字节主操作码

| 编码 | 指令 |
|---|---|
| 0x40～0x47 | INC r |
| 0x48～0x4F | DEC r |
| 0x50～0x57 | PUSH r |
| 0x58～0x5F | POP r |
| 0x60 | ADC rW,immW，仅寄存器 |
| 0x61 | ARR_SUM |
| 0x62 | ARR_FIND |
| 0x63 | ARR_COPY |
| 0x64 | MMIO 读 32 位 |
| 0x65 | MMIO 写 32 位 |
| 0x66 | MUL rW,r/mW |
| 0x67 | SDIV rW,r/mW |
| 0x68 | UDIV rW,r/mW |
| 0x69 | SHL rW,r/mW |
| 0x6A | SHR rW,r/mW |
| 0x6B | SAR rW,r/mW |
| 0x70～0x7F | Jcc rel8 |
| 0x86 | XCHG r/m8,r8 |
| 0x87 | XCHG r/mW,rW |
| 0x88 | MOV r/m8,r8 |
| 0x89 | MOV r/mW,rW |
| 0x8A | MOV r8,r/m8 |
| 0x8B | MOV rW,r/mW |
| 0x8C | LEA rW,m |
| 0x8D | MOV rW,immW，寄存器形式 |
| 0xC2 | RET imm16 |
| 0xC3 | RET |
| 0xC4 | CALL rel16 |
| 0xC5 | CALL r/mW |
| 0xC6 | JMP rel8 |
| 0xC7 | JMP rel16 |
| 0xC8 | JMP r/mW |
| 0xC9 | LOOP rel8 |
| 0xCA | INT imm8 |
| 0xCB | IRET |
| 0xCC | TRAP |
| 0xCD | SVC imm8 |
| 0xCE | WFI |
| 0xCF | Reserved |
| 0xF4 | HLT |

数组操作由隐式参数指向已验证的描述符。32 位 MMIO 在窄模式也传输整个寄存器容器。描述符布局和隐式操作数见[首版开发约定](plc-isa-v1.md)，各条指令的标志更新掩码见[指令手册](plc-opcodes-v1.md)。

### 前缀与扩展

| 编码 | 用途 |
|---|---|
| 0xF3 0xA5 | REP MOVSD |
| 0xF3 0xAB | REP STOSD |
| 0x0F 0x01 | CR0 / CR_LIMIT 控制 |
| 0x0F 0x10 | FADD |
| 0x0F 0x11 | FSUB |
| 0x0F 0x12 | FMUL |
| 0x0F 0x13 | FDIV |
| 0x0F 0x14 | FSQRT |
| 0x0F 0x15 | FCMP |
| 0x0F 0x16 | I2F |
| 0x0F 0x17 | F2I |
| 0x0F 0x18 | FROUND |
| 0x0F 0x70～0x7F | Jcc rel16 |
| 0x0F 0x80 | RLO.LD |
| 0x0F 0x81 | RLO.LDN |
| 0x0F 0x82 | RLO.AND |
| 0x0F 0x83 | RLO.ANDN |
| 0x0F 0x84 | RLO.OR |
| 0x0F 0x85 | RLO.ORN |
| 0x0F 0x86 | RLO.ST |
| 0x0F 0x87 | RLO.SET |
| 0x0F 0x88 | RLO.RST |
| 0x0F 0x89 | RLO.PUSH |
| 0x0F 0x8A | RLO.POP |
| 0x0F 0x8B | SETcc RLO |
| 0x0F 0x8C | JR rel16 |
| 0x0F 0x8D | JNR rel16 |
| 0x0F 0x90 | HW.TRIGP |
| 0x0F 0x91 | HW.TRIGN |
| 0x0F 0x92 | HW.TON |
| 0x0F 0x93 | HW.TOF |
| 0x0F 0x94 | HW.TP |
| 0x0F 0x95 | HW.CTU |
| 0x0F 0x96 | HW.CTD |
| 0x0F 0x97 | HW.PID |
| 0x0F 0x98 | HW.ALARM |
| 0x0F 0x99 | HW.RAMP |
| 0x0F 0x9A | HW.AVG |
| 0x0F 0x9B | HW.SCALE |
| 0x0F 0x9C | HW.MBOX |
| 0x0F 0x9D | HW.CTUD |
| 0x0F 0x9E | HW.SR |
| 0x0F 0x9F | HW.RS |
| 0x0F 0xF0 | PROBE imm16 |

前缀本身不构成完整指令。工业组 0x0F 0x80–9F 中，0x8E、0x8F 未分配具体语义，不得据此接受整个区间。

### 内部 ABI

| 约定 | MI-RISC | MI-CISC |
|---|---|---|
| 传参与返回 | R0–R3，R0 返回 | 从右向左压栈，按宽度用 AL、AX、EAX 返回 |
| 调用者保存 | R0–R3、R12 | EAX、ECX、EDX |
| 被调者保存 | R4–R11 | EBX、ESI、EDI、EBP |
| 栈 | 向下、4 B 对齐，返回地址在 LR | 向下，Mode 0/1/2 对齐与返回地址分别为 2/2/4 B |
| 清参 | 调用者 | 默认调用者，显式 RET imm16 由被调者清理 |

## 4. 周期核算

冻结稿 §9 的表按修订稿 §6 拆分。令 B 为总线字节数，即 RISC 型号位宽或 CISC 当前模式位宽除以 8。每条指令总费用如下。

```text
取指 = ceil(指令字节数 / B)
传输 = 各次数据访问分别求 ceil(访问字节数 / B) 后累加
总费 = 取指 + 执行 + 传输 + 普通非对齐访问次数 + 外设等待 + 扩展费
```

条件不成立只收取指和 1 周期。下表仅列执行项。BL 的 LR 写入已经计入，堆栈、寄存器列表和普通访存另按实际传输收费。

### RISC 执行费

| 指令类型 | 执行费用 |
|---|---:|
| NOP | 1 |
| MOV / MVN | 1 |
| 普通 ALU / CMP / TST | 1 |
| 移位 | 1 |
| MOVW / MOVT | 1 |
| MUL | `2 × ceil(W / 8)` |
| SDIV / UDIV | `4 × W / 8` |
| LDR / STR | 1 |
| B 未跳转 | 1 |
| B 已跳转 | 2 |
| BL | 2（含 LR 写入） |
| PUSH / POP | 2 |
| FADD / FSUB | 4 |
| FMUL | 5 |
| FDIV | 12 |
| FSQRT | 16 |
| FCMP | 4 |
| I2F / F2I / FROUND | 4 |
| SVC / TRAP | 4 |
| WFI / HLT | 1 |
| PROBE | 0 执行费用 |

### CISC 执行费

| 类型 | 执行费用 |
|---|---:|
| ALU 寄存器形式 | 1 |
| ALU 内存形式 | 1 |
| INC / DEC | 1 |
| MOV 寄存器形式 | 1 |
| MOV 内存形式 | 1 |
| LEA | 1 |
| XCHG 寄存器形式 | 1 |
| XCHG 内存形式 | 2 |
| Jcc 未跳转 | 1 |
| Jcc 已跳转 | 2 |
| CALL / RET | 2 |
| INT / SVC | 4 |
| IRET | 4 |
| WFI / HLT | 1 |
| REP MOVSD / STOSD，N = ECX | 2 + N |
| ARR_SUM / FIND / COPY，N ≤ 256 | 2 + ceil(N / 2) |

MOVSD 每元素读写各 4 B，STOSD 只写 4 B，ECX 为零时两者均无数据访问。数组按整块向上取整再加实际访存。先校验整个范围与预算，失败不提交部分结果。

**推导用例**　以下为无等待、无扩展费时的预期周期，供 IC-3 写断言。

| 输入 | 取指 | 执行 | 传输与非对齐 | 合计 |
|---|---:|---:|---:|---:|
| RISC II，BL 成立 | 2 | 2 | 0 | 4 |
| RISC II，BL 条件失败 | 2 | 1 | 0 | 3 |
| RISC II，LDR 32 位对齐 | 2 | 1 | 2 | 5 |
| RISC II，LDR 32 位普通内存非对齐 | 2 | 1 | 2 + 1 | 6 |
| CISC Mode 1，REP MOVSD，ECX=3，对齐 | 1 | 5 | 3 × 2 × 2 | 18 |
| CISC Mode 1，REP STOSD，ECX=3，对齐 | 1 | 5 | 3 × 2 | 12 |

schema=2 的 profile 须覆盖所有合法指令。RISC 0x31–33、CISC 工业组、浮点、MMIO、0x66–6B 等费用见[逐操作码手册](plc-opcodes-v1.md)。缺项拒绝加载，热重载失败继续用旧表。每次扫描锁定版本。旧 registerCall 的默认 8 周期仅适用于旧扩展调用。新调用显式声明命令、参数、结果、费用与副作用。WorldIo 继续独立限次，宿主耗时不换算为固件周期。

## 5. 物理地址与介质

冻结稿地址表按修订稿 §3、§5 校正。起止端点均包含在内。24 位小端，无 MMU。窗口权限还受具体段和寄存器约束。仅活动 TEXT、BIOS、Mask ROM 可取指。

| 起始地址 | 结束地址 | 容量 | 区域 | 权限 |
|---|---|---:|---|---|
| 0x000000 | 0x00003F | 64 B | IVT（16 × 4 B） | 向量表 |
| 0x000040 | 0x0007FF | 1984 B | BIOS | R/X |
| 0x000800 | 0x000FFF | 2 KiB | Mask ROM | R/X |
| 0x001000 | 0x007FFF | 28 KiB | User ROM | R/X / R |
| 0x008000 | 0x00BFFF | 16 KiB | Low SRAM | R/W |
| 0x00C000 | 0x00DFFF | 8 KiB | NVRAM | R/W |
| 0x00E000 | 0x00E7FF | 2 KiB | IO_IN | R |
| 0x00E800 | 0x00EFFF | 2 KiB | IO_OUT | R/W |
| 0x00F000 | 0x00F0FF | 256 B | SYS | R/W |
| 0x00F100 | 0x00F1FF | 256 B | MBOX | R/W |
| 0x00F200 | 0x00F23F | 64 B | PROBE | W |
| 0x00F240 | 0x00F27F | 64 B | GPIO | R/W |
| 0x00F280 | 0x00F2BF | 64 B | Timer | R/W |
| 0x00F2C0 | 0x00F2FF | 64 B | UART | R/W |
| 0x00F300 | 0x00F3FF | 256 B | Reserved | 不可访问 |
| 0x00F400 | 0x00F7FF | 1 KiB | EXT_0 | R/W |
| 0x00F800 | 0x00FBFF | 1 KiB | EXT_1 | R/W |
| 0x00FC00 | 0x00FFFF | 1 KiB | Reserved | 不可访问 |
| 0x010000 | 0x0AFFFF | 640 KiB | Ext RAM | R/W |
| 0x0B0000 | 0x0FFFFF | 320 KiB | Ext ROM | R/X / R |
| 0x100000 | 0xFFFFFF | 15 MiB | Reserved | 不可访问 |

普通访问为 1、2、4 B。先验证完整区间与权限，再执行副作用。跨区、环绕、未装芯片、保留地址和违规访问拒绝，记录故障地址与 PC。MMIO 只允许声明宽度且自然对齐。输入与输出各 512 个 4 B 槽，输入只读，输出写影子表。IO_MAP 按槽保存安全值，默认零。

- 开机需要 CPU、主 ROM 和至少一条 SRAM。ROM 每片 16、32、64、128 或 256 KiB。低区和扩展区是映射上限。第二片按 LIBRARY 或 RESCUE 二选一，链接读取库，BIOS 服务访问备用片。缺库停机。
- SRAM 最多四条。首条前 16 KiB 作低区和默认栈区，余量与后续条按槽序映射到 Ext RAM。按 16、32、64、128、256 KiB 分档，调用深度分别为 8、16、32、64、128，后台任务上限分别为 1、2、4、8、16。多条按最高档给限制，容量相加。栈底由链接布局给出，另查调用深度。
- 边界样例为 256 + 256 + 128 + 16 KiB，恰好映射低区 16 KiB 和扩展区 640 KiB。四条 256 KiB 超限，POST 拒绝。CISC 低模式链接时另查低区可达性。
- NVRAM 最多四片，EEPROM、FRAM 每片 1、2、4 或 8 KiB，合计不超过 8 KiB。保持、寿命、掉电及迁移见实施计划 IC-5。

## 6. MIRM 与 POST

采用修订稿 §5.1，冻结稿 §7–8 补充段标志。表内偏移为十六进制，乘数 16 为十进制。小端紧排，无隐式填充。

| 偏移 | 内容 |
|---|---|
| 0x00 | magic[4] = MIRM，arch:u8，bits:u8，flags:u16 |
| 0x08 | minRam16:u16，entry:u32，crc:u16 |
| 0x10 | count:u16，retainBytes:u16 |
| 0x14 | count 项，每项 type:u8，flags:u8，zero:u16，romOff:u32，target:u32，memSize:u32 |
| 0x14 + 16 × count | imageBytes:u32，之后为 4 B 对齐的段数据 |

主头 flags 的 bit0–3 依次为 FPU、NVRAM、Mailbox、Probes。bit4 必须为 0，废止 LegacyPersist。bit5 PersistAll 仅涵盖声明的可写用户数据，容量不足拒绝。bit6 必须为 1，无标记镜像只走显式离线转换。bit7–15 清零。下表为 **TEXT 段** flags。

| 位 | 含义 |
|---:|---|
| 0 | 保留，置零 |
| 1～2 | RequiredBits 编码为 01=8，10=16，11=32 |
| 3 | NeedFPU |
| 4～7 | 保留，置零 |

非 TEXT 段 bit0 为 DeadbandEligible，其余清零。count 为 1–64，元数据长 `24 + 16 × count` B，物理地址高八位清零。minRam16 暂按每单位 16 B 向上取整，依据见[格式开发约定](plc-compatibility.md)。

| type | 段 | 装载约定 |
|---|---|---|
| 1、2 | TEXT_RISC、TEXT_CISC | 按目标架构选择活动代码，映射为 R/X |
| 3 | RODATA | 映射为只读 |
| 4 | DATA_INIT | 拷贝到 SRAM |
| 5 | BSS | 无载荷，romOff=0，在 SRAM 按 memSize 清零 |
| 6 | RETAIN_INIT | 按保持规则初始化 NVRAM |
| 7 | IO_MAP | 初始化 IO 映像绑定 |
| 8 | MBOX_SYMTAB | 注册 MBOX ID |
| 9 | RETAIN_SYMTAB | 按稳定名称等条件匹配保持字段 |
| 10 | DEBUG_PROBES | 初始化探针表 |

类型 7–10 为元数据，target=0，不映射客户地址。除 BSS 外文件长度均为 memSize。romOff 与物理 target 分别验证。全文件载荷禁止重叠，目标区间只比较同时可见的段。

- 单目标 arch=1（RISC）或 2（CISC），入口等于唯一 TEXT 的起点。主头 bits 直接写 8、16 或 32，解码后与 TEXT 的位宽及 FPU 要求一致。
- FAT arch=3，主头 bits、entry、NeedFPU 均为零，两种 TEXT 各一份，各自声明能力。BIOS 从本机 TEXT 的 target 启动。两份程序共享数据布局，minRam16 取需求上界。不能共享就输出两个单目标。禁止跨架构重定位。
- 用实际介质长度约束表和载荷。CRC-16/CCITT-FALSE 采用 poly=0x1021、init=0xFFFF、不反射、xorout=0。将 0x0E–0x0F 置零，覆盖 `[0,imageBytes)`，内部填零，片尾填充 0xFF 排除，小端回填。ASCII `123456789` 得 0x29B1。
- POST 依次检查硬件、格式、校验、架构、容量、区间、绑定和库。全部通过才初始化 DATA、BSS、RETAIN、栈和 IRQ 并转入口。失败保留诊断并应用安全输出。下列编号仅标识故障，不决定检查顺序。

**保留的 POST 码**　`POST_01_NO_CPU`、`POST_02_NO_RAM`、`POST_03_NO_ROM`、`POST_04_ARCH_MISMATCH`、`POST_05_BIT_UNSUPPORTED`、`POST_06_RAM_INSUFFICIENT`、`POST_07_CRC_FAIL`、`POST_08_RETAIN_INSUFFICIENT`。

**运行故障**　`FAULT_WATCHDOG`、`FAULT_SEGFAULT`、`FAULT_OVERHEAT`、`FAULT_NVRAM_WORN`、`FAULT_WORKER_TIMEOUT`、`FAULT_ILLEGAL_INSTRUCTION`、`FAULT_DIVIDE_BY_ZERO`、`FAULT_STACK_OVERFLOW`、`FAULT_WORKER_OVERLOAD`。

### BIOS 服务号

| 服务号 | 功能 |
|---|---|
| 0x10 | 终端输出 |
| 0x11 | 蜂鸣器 |
| 0x13 | 读取备用 ROM |
| 0x15 | 硬件和 NVRAM 状态 |
| 0x1A | 时钟 |
| 0x21 | 数据网络收发和 OTA |

服务号沿用冻结稿 §14。OTA、网络启动和自定义 BIOS 的交付按实施计划后置。

## 7. IRQ 和 MMIO

沿用冻结稿的向量号和 §12 寄存器偏移，按修订稿 §6 确定投递和外设行为。SYS 的 IRQ_MASK 位于 0x00F020，IRQ_PENDING 位于 0x00F024。W1C 表示对相应位写 1 清除。

| 向量 | 事件 |
|---:|---|
| #0 | RESET |
| #1 | SCAN |
| #2 | ALARM |
| #3 | MBOX |
| #4 | FAULT |
| #5 | BIOS_SVC |
| #6 | GPIO |
| #7 | Timer 0 / 1 共享 |
| #8 | UART_RX |
| #9 | UART_TX |
| #10 | EXT_0 |
| #11 | EXT_1 |
| #12～15 | USER IRQ |

RESET、FAULT、同步 SVC 单独处理。普通优先级从高到低为 #2、#1、#3、#6、#7、#8、#9、#10 至 #15。可屏蔽事件按边沿锁存，同源合并，接收自动清位或 W1C。只在扫描入口、唤醒、回边、调用处投递，不嵌套。停机故障优先。IRET 恢复 PC、标志和中断使能。

### GPIO，基址 0x00F240

32 个引脚默认输入，输出初值零。

| 地址 | 名称 | 权限 | 说明 |
|---|---|---|---|
| +0x00 | GPIO_DIR | R/W | 0 输入，1 输出 |
| +0x04 | GPIO_IN | R | 当前输入映像 |
| +0x08 | GPIO_OUT | R/W | 输出值 |
| +0x0C | GPIO_SET | W | 写 1 置位 |
| +0x10 | GPIO_CLR | W | 写 1 清零 |
| +0x14 | GPIO_IRQ_EN | R/W | 引脚中断启用 |
| +0x18 | GPIO_IRQ_RISE | R/W | 上升沿配置 |
| +0x1C | GPIO_IRQ_FALL | R/W | 下降沿配置 |
| +0x20 | GPIO_IRQ_PENDING | R/W1C | 中断挂起 |
| +0x24～0x3F | Reserved | — | 保留 |

### Timer，基址 0x00F280

两列均以整个外设基址计算偏移。按已消耗的 CPU 逻辑周期递减。两路共用 #7，各自锁存状态。

| Timer 0 | Timer 1 | 语义 |
|---|---|---|
| +0x00 COUNT0 | +0x10 COUNT1 | 当前计数 |
| +0x04 RELOAD0 | +0x14 RELOAD1 | 重载值 |
| +0x08 CTRL0 | +0x18 CTRL1 | 启用、周期模式和 IRQ |
| +0x0C STATUS0 | +0x1C STATUS1 | 各自 W1C |

### UART，基址 0x00F2C0

RX、TX FIFO 各 16 B。默认关闭，分频最小 1，8N1 每帧 10 位。DATA 为 8 位，其他控制寄存器为 32 位。

| 偏移 | 名称 | 说明 |
|---|---|---|
| +0x00 | UART_DATA | 8-bit 收发数据 |
| +0x04 | UART_STATUS | RX/TX 状态 |
| +0x08 | UART_CTRL | 启用与工作模式 |
| +0x0C | UART_BAUD_DIV | 波特率周期分频 |
| +0x10 | UART_IRQ_EN | 中断启用 |
| +0x14 | UART_IRQ_STATUS | W1C 状态 |
| +0x18～0x3F | Reserved | 保留 |

两个扩展窗口只用 MMIO 和 IRQ，IC-1 至 IC-6 无 DMA。未列控制位、复位值、访问权限和等待周期须在 IC-3 逐项补齐。不能由窗口 R/W 推断保留地址可写。

## 8. 工具接口

冻结稿 §19 的语言标识用于 IC-6。CLI、游戏和 VS Code 共享前端与构建结果。

| 文件 | Language ID |
|---|---|
| `.mrasm` | `mi-risc-asm` |
| `.mcasm` | `mi-cisc-asm` |
| `.ld` | `mi-ladder` |
| `.fbd` | `mi-fbd` |
| `.sfc` | `mi-sfc` |
| `.st` | `mi-st` |

首版支持高亮、补全、诊断、符号跳转、查找引用、格式化、构建任务、项目模板、多目标编译和 MIRM 生成。联调时比较同一项目经三个入口构建的镜像、符号和诊断位置。C 语言服务及 DAP 后置。
