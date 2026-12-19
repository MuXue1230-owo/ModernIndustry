# MI 指令集首版开发约定

以[合并技术表](plc-v1.4-reference.md)列出的操作码、位宽、访存和调用约定为准。以下内容补全两稿未规定的位或行为。编码、ABI 和对象格式的独立修订号均为 1。测试目录中的字节向量单独列出预期，运行时不得依赖测试资源。

## RISC

- 右侧是最低位。所有未列出的操作数位置零。NOP、WFI、HLT、IRET 使用 A 且低 22 位为零。IRET 的操作码为 0x31，执行费 4。0x32 ADDA、0x33 SUBA 为 A 的三寄存器形式，S 和移位均为零，执行费 1。两个输入和结果均检查 24 位，越界产生地址故障。
- 普通二元 A 使用 RD、RN、RM。MOV、MVN 省 RN。CMP、CMN、TST、TEQ 省 RD，S 恒为 1。其余整数运算用后缀 .S 选择更新标志。MOV 全容器传送，其他普通运算使用 W 位。MOV 到 PC、SP、LR 及其他写入特殊寄存器均须验证地址和对齐。
- MOV 至 TEQ 的可选移位操作数为 LSL、LSR、ASR、ROR，SH_T 为 0、1、2、3，SH_I 是无符号 5 位。无移位填 LSL 0。独立移位指令用 RM 的低 5 位。普通逻辑和移位写 N、Z，有移出位时还写 C。加减写 N、Z、C、V，减法的 C 为无借位。乘除只写 N、Z，除零在写目标前故障。浮点为 f32 容器，单目使用 RD、RM，FCMP 只用 RN、RM 并写 NZCV，浮点的 S 位均为零。
- B 格式访存用 RD、RN 和有符号 13 位字节偏移，S 为零。SVC、TRAP、PROBE 仅用无符号 IMM13。C 格式 MOVW、MOVT 仅用 RD 与无符号 IMM16。D 格式是从下一条算起的有符号 22 位字位移。E 格式 RN 固定 SP，W 固定 1，列表非空且排除 SP。地址从新栈底到高处按寄存器编号升序，POP 对称恢复。
- 规范汇编将条件写成 .EQ 等后缀，AL 省略。分支接受 BGT 等连写。RET 展开 MOV PC, LR。MOV #imm32 始终展开 MOVW、MOVT，比较立即数须显式给出第三个临时寄存器，如 `CMP R1, #100, R12`。临时寄存器必须为 R0–R12 且与比较源不同。D 的数字操作数表示带符号的字位移，符号操作数由链接器计算。

## CISC

- 三位寄存器编号顺次为 EAX、ECX、EDX、EBX、ESP、EBP、ESI、EDI。rW 随模式取相应低 8、16、32 位，Mode 0 高四个编号对应 SPL、BPL、SIL、DIL。显式 r8 操作数高四个编号对应 AH、CH、DH、BH。Mod=11 直接取寄存器，不消费 SIB。
- 内存 Mod=00、RM=5 表示绝对地址，低模式 16 位，Mode 2 为 24 位。RM=4 使用 SIB，INDEX=4 表示无索引且 SCALE=0。BASE 按完整编号取基址，含 EBP。其他 Mod=00 为基址间接。01 和 10 分别加有符号 8、16 位移。地址按低模式 16 位或 Mode 2 整容器参与计算，再检查结果，不允许加法回绕。
- 单一 r/m、寄存器立即数用 ModR/M 的 RM，REG 固定 0。寄存器立即数强制 Mod=11。控制寄存器 0F 01 用 Mod=11，REG=0/1 读 CR0/CR_LIMIT，2/3 写 CR0/CR_LIMIT，RM 为 32 位容器。固件不得提升硬件能力。0x64 和 0x65 分别是 MMIO.R32 r32,m 与 MMIO.W32 m,r32，地址必须落在允许的外设寄存器。浮点指令使用 r32,r/m32。LEA 只接受内存地址。
- 条件编号 0–15 依次为 O、NO、B、AE、E、NE、BE、A、S、NS、P、NP、L、GE、LE、G。分支数字是相对下一条的有符号字节数。短跳和长跳分别标 .S 与 .L。ADD、ADC、SUB、SBB、CMP 写 SZPCO，减法 C 表示借位。AND、OR、XOR 同时清 C、O。INC、DEC 保留 C。乘除写 SZP，移位非零写 SZPC。P 为低字节偶校验。FCMP 写 SZPCO。其余指令保留算术标志。
- 0F 80–88 使用单一 r/m8，低位非零为真。0F 89/8A 保存和恢复 RLO。0F 8B 后接一个条件编号字节，写 RLO。JR、JNR 按 RLO 跳转。0F 8E、8F 保留。0F 90–9F 用单一内存操作数给出 FB 实例首地址，执行前检查整个实例。PROBE 后接 u16 ID。
- 0x61–63 隐式 ESI 指向 16 B 的普通内存描述符，依次为 u32 源地址、u32 目标地址或查找值、u32 元素数、u32 元素字节数。元素宽度限 1、2、4，数量 0–256。SUM 低 32 位和及 FIND 首个索引写入 EAX，未命中为 0xFFFFFFFF。COPY 按源快照处理重叠。REP 使用 ECX 次数、ESI 源、EDI 目标，STOSD 的值取 EAX。
- 缺省执行费补充如下。PUSH、POP、MMIO、普通移位和单步 RLO 为 1，JMP、RLO 栈、控制寄存器为 2，LOOP/JR/JNR 与 Jcc 相同。TRAP 为 4，PROBE 为 0。MUL、除法和浮点逐项沿用 RISC 同名算术的执行费。HW.TRIGP/TRIGN/SR/RS 为 2，TON/TOF/TP/CTU/CTD/CTUD 为 4，ALARM/RAMP/SCALE 为 6，AVG 为 8，PID 为 16，MBOX 为 4。以上均另计实际传输、等待和扩展费。块指令的执行公式及预算原子性沿用修订稿。

所有合法编码均有基础执行费。条件不成立只收取指和一个执行周期。指令超长、未分配编码、非零保留位和缺失后继字节必须拒绝。运行时从不可取指地址读取后继字节报告总线故障，离线解码截断字节串报告编码错误。
