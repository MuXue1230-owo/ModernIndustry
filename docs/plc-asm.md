# PLC 汇编指令速查

[CPU 选型](plc.md) · [RISC 排水示例](../mi-plc/examples/drain.mrasm) · [CISC II 排水示例](../mi-plc/examples/drain.mcasm) · [CISC III 排水示例](../mi-plc/examples/drain32.mcasm)

从 `.global main` 和 `main:` 开始，每次扫描用 `HLT` 结束。输入、输出各有 512 个 4 字节槽。第 n 个输入地址是 `0xE000 + 4 × n`，输出是 `0xE800 + 4 × n`。在文件头用 `#@input 0 rig.FLOODED REAL` 和 `#@output 0 drain.RUN BOOL` 绑定示例中的第 0 号槽。

编码一列用十六进制表示。

执行费以周期计，取指、数据传输、外设等待和扩展另计。W 为当前位宽，N 为元素数。条件不成立收取指和 1 周期。故障列标出额外检查，所有指令仍受取指权限、保留位、地址范围及预算限制。

## RISC

常用寄存器为 R0–R12，R13 是 SP，R14 是 LR，R15 是 PC。加 .S 更新条件标志，加 .EQ 或 .NE 按相等或不等执行。每条占 4 B，分支数字是相对下一条的字位移。

| 编码 | 助记符 | 格式 | 操作数 | 标志 | 执行费 | 额外检查 |
|---|---|---|---|---|---|---|
| 00 | NOP | A |  | — | 1 | — |
| 01 | MOV | A | Rd, Rm [, shift] | S:NZC | 1 | — |
| 02 | MVN | A | Rd, Rm [, shift] | S:NZC | 1 | — |
| 03 | ADD | A | Rd, Rn, Rm [, shift] | S:NZCV | 1 | — |
| 04 | ADC | A | Rd, Rn, Rm [, shift] | S:NZCV | 1 | — |
| 05 | SUB | A | Rd, Rn, Rm [, shift] | S:NZCV | 1 | — |
| 06 | SBC | A | Rd, Rn, Rm [, shift] | S:NZCV | 1 | — |
| 07 | AND | A | Rd, Rn, Rm [, shift] | S:NZC | 1 | — |
| 08 | ORR | A | Rd, Rn, Rm [, shift] | S:NZC | 1 | — |
| 09 | EOR | A | Rd, Rn, Rm [, shift] | S:NZC | 1 | — |
| 0A | BIC | A | Rd, Rn, Rm [, shift] | S:NZC | 1 | — |
| 0B | CMP | A | Rn, Rm [, shift] | NZCV | 1 | — |
| 0C | CMN | A | Rn, Rm [, shift] | NZCV | 1 | — |
| 0D | TST | A | Rn, Rm [, shift] | NZC | 1 | — |
| 0E | TEQ | A | Rn, Rm [, shift] | NZC | 1 | — |
| 0F | MUL | A | Rd, Rn, Rm | S:NZ | 2 × W/8 | — |
| 10 | SDIV | A | Rd, Rn, Rm | S:NZ | 4 × W/8 | divide |
| 11 | UDIV | A | Rd, Rn, Rm | S:NZ | 4 × W/8 | divide |
| 12 | LSL | A | Rd, Rn, Rm | S:NZC | 1 | — |
| 13 | LSR | A | Rd, Rn, Rm | S:NZC | 1 | — |
| 14 | ASR | A | Rd, Rn, Rm | S:NZC | 1 | — |
| 15 | ROR | A | Rd, Rn, Rm | S:NZC | 1 | — |
| 16 | LDRB | B | Rd, [Rn, #s13] | — | 1 | address |
| 17 | LDRSB | B | Rd, [Rn, #s13] | — | 1 | address |
| 18 | LDRH | B | Rd, [Rn, #s13] | — | 1 | address |
| 19 | LDRSH | B | Rd, [Rn, #s13] | — | 1 | address |
| 1A | LDR | B | Rd, [Rn, #s13] | — | 1 | address |
| 1B | STRB | B | Rd, [Rn, #s13] | — | 1 | address |
| 1C | STRH | B | Rd, [Rn, #s13] | — | 1 | address |
| 1D | STR | B | Rd, [Rn, #s13] | — | 1 | address |
| 1E | MOVW | C | Rd, #u16 | — | 1 | — |
| 1F | MOVT | C | Rd, #u16 | — | 1 | — |
| 20 | B | D | #s22 | — | 1 / 跳转 2 | address |
| 21 | BL | D | #s22 | — | 2 | address |
| 22 | PUSH | E | {reglist} | — | 2 | stack |
| 23 | POP | E | {reglist} | — | 2 | stack |
| 24 | SVC | B | #u13 | — | 4 | service |
| 25 | TRAP | B | #u13 | — | 4 | trap |
| 26 | WFI | A |  | — | 1 | — |
| 27 | HLT | A |  | — | 1 | — |
| 28 | FADD | A | Rd, Rn, Rm | — | 4 | fpu |
| 29 | FSUB | A | Rd, Rn, Rm | — | 4 | fpu |
| 2A | FMUL | A | Rd, Rn, Rm | — | 5 | fpu |
| 2B | FDIV | A | Rd, Rn, Rm | — | 12 | fpu |
| 2C | FSQRT | A | Rd, Rm | — | 16 | fpu |
| 2D | FCMP | A | Rn, Rm | NZCV | 4 | fpu |
| 2E | I2F | A | Rd, Rm | — | 4 | fpu |
| 2F | F2I | A | Rd, Rm | — | 4 | fpu |
| 30 | FROUND | A | Rd, Rm | — | 4 | fpu |
| 31 | IRET | A |  | restore | 4 | irq |
| 32 | ADDA | A | Rd, Rn, Rm | — | 1 | address |
| 33 | SUBA | A | Rd, Rn, Rm | — | 1 | address |
| 3F | PROBE | B | #u13 | — | 0 | — |

## CISC

显式后缀保留可选方向和宽度。M 为 r/m 在左，R 为寄存器在左，A 为累加器立即数，I 为寄存器立即数。短跳 .S、长跳 .L 的位移均按字节计。16 位模式用 AX、CX、DX、BX，32 位模式用 EAX、ECX、EDX、EBX。0F 01 的读写助记符分别为 RDCR 和 WRCR。

| 编码 | 助记符 | 格式 | 操作数 | 标志 | 执行费 | 额外检查 |
|---|---|---|---|---|---|---|
| 00 | ADD.M8 | M8 | r/m8, r8 | SZPCO | 1 | address |
| 01 | ADD.MW | MW | r/mW, rW | SZPCO | 1 | address |
| 02 | ADD.R8 | R8 | r8, r/m8 | SZPCO | 1 | address |
| 03 | ADD.RW | RW | rW, r/mW | SZPCO | 1 | address |
| 04 | ADD.A8 | A8 | AL, imm8 | SZPCO | 1 | — |
| 05 | ADD.AW | AW | AccW, immW | SZPCO | 1 | — |
| 06 | ADD.I8 | I8 | r8, imm8 | SZPCO | 1 | — |
| 07 | ADD.IW | IW | rW, immW | SZPCO | 1 | — |
| 08 | ADC.M8 | M8 | r/m8, r8 | SZPCO | 1 | address |
| 09 | ADC.MW | MW | r/mW, rW | SZPCO | 1 | address |
| 0A | ADC.R8 | R8 | r8, r/m8 | SZPCO | 1 | address |
| 0B | ADC.RW | RW | rW, r/mW | SZPCO | 1 | address |
| 0C | ADC.A8 | A8 | AL, imm8 | SZPCO | 1 | — |
| 0D | ADC.AW | AW | AccW, immW | SZPCO | 1 | — |
| 0E | ADC.I8 | I8 | r8, imm8 | SZPCO | 1 | — |
| 10 | SUB.M8 | M8 | r/m8, r8 | SZPCO | 1 | address |
| 11 | SUB.MW | MW | r/mW, rW | SZPCO | 1 | address |
| 12 | SUB.R8 | R8 | r8, r/m8 | SZPCO | 1 | address |
| 13 | SUB.RW | RW | rW, r/mW | SZPCO | 1 | address |
| 14 | SUB.A8 | A8 | AL, imm8 | SZPCO | 1 | — |
| 15 | SUB.AW | AW | AccW, immW | SZPCO | 1 | — |
| 16 | SUB.I8 | I8 | r8, imm8 | SZPCO | 1 | — |
| 17 | SUB.IW | IW | rW, immW | SZPCO | 1 | — |
| 18 | SBB.M8 | M8 | r/m8, r8 | SZPCO | 1 | address |
| 19 | SBB.MW | MW | r/mW, rW | SZPCO | 1 | address |
| 1A | SBB.R8 | R8 | r8, r/m8 | SZPCO | 1 | address |
| 1B | SBB.RW | RW | rW, r/mW | SZPCO | 1 | address |
| 1C | SBB.A8 | A8 | AL, imm8 | SZPCO | 1 | — |
| 1D | SBB.AW | AW | AccW, immW | SZPCO | 1 | — |
| 1E | SBB.I8 | I8 | r8, imm8 | SZPCO | 1 | — |
| 1F | SBB.IW | IW | rW, immW | SZPCO | 1 | — |
| 20 | AND.M8 | M8 | r/m8, r8 | SZPCO | 1 | address |
| 21 | AND.MW | MW | r/mW, rW | SZPCO | 1 | address |
| 22 | AND.R8 | R8 | r8, r/m8 | SZPCO | 1 | address |
| 23 | AND.RW | RW | rW, r/mW | SZPCO | 1 | address |
| 24 | AND.A8 | A8 | AL, imm8 | SZPCO | 1 | — |
| 25 | AND.AW | AW | AccW, immW | SZPCO | 1 | — |
| 26 | AND.I8 | I8 | r8, imm8 | SZPCO | 1 | — |
| 27 | AND.IW | IW | rW, immW | SZPCO | 1 | — |
| 28 | OR.M8 | M8 | r/m8, r8 | SZPCO | 1 | address |
| 29 | OR.MW | MW | r/mW, rW | SZPCO | 1 | address |
| 2A | OR.R8 | R8 | r8, r/m8 | SZPCO | 1 | address |
| 2B | OR.RW | RW | rW, r/mW | SZPCO | 1 | address |
| 2C | OR.A8 | A8 | AL, imm8 | SZPCO | 1 | — |
| 2D | OR.AW | AW | AccW, immW | SZPCO | 1 | — |
| 2E | OR.I8 | I8 | r8, imm8 | SZPCO | 1 | — |
| 2F | OR.IW | IW | rW, immW | SZPCO | 1 | — |
| 30 | XOR.M8 | M8 | r/m8, r8 | SZPCO | 1 | address |
| 31 | XOR.MW | MW | r/mW, rW | SZPCO | 1 | address |
| 32 | XOR.R8 | R8 | r8, r/m8 | SZPCO | 1 | address |
| 33 | XOR.RW | RW | rW, r/mW | SZPCO | 1 | address |
| 34 | XOR.A8 | A8 | AL, imm8 | SZPCO | 1 | — |
| 35 | XOR.AW | AW | AccW, immW | SZPCO | 1 | — |
| 36 | XOR.I8 | I8 | r8, imm8 | SZPCO | 1 | — |
| 37 | XOR.IW | IW | rW, immW | SZPCO | 1 | — |
| 38 | CMP.M8 | M8 | r/m8, r8 | SZPCO | 1 | address |
| 39 | CMP.MW | MW | r/mW, rW | SZPCO | 1 | address |
| 3A | CMP.R8 | R8 | r8, r/m8 | SZPCO | 1 | address |
| 3B | CMP.RW | RW | rW, r/mW | SZPCO | 1 | address |
| 3C | CMP.A8 | A8 | AL, imm8 | SZPCO | 1 | — |
| 3D | CMP.AW | AW | AccW, immW | SZPCO | 1 | — |
| 3E | CMP.I8 | I8 | r8, imm8 | SZPCO | 1 | — |
| 3F | CMP.IW | IW | rW, immW | SZPCO | 1 | — |
| 40 | INC | REG | rW | SZPO | 1 | — |
| 41 | INC | REG | rW | SZPO | 1 | — |
| 42 | INC | REG | rW | SZPO | 1 | — |
| 43 | INC | REG | rW | SZPO | 1 | — |
| 44 | INC | REG | rW | SZPO | 1 | — |
| 45 | INC | REG | rW | SZPO | 1 | — |
| 46 | INC | REG | rW | SZPO | 1 | — |
| 47 | INC | REG | rW | SZPO | 1 | — |
| 48 | DEC | REG | rW | SZPO | 1 | — |
| 49 | DEC | REG | rW | SZPO | 1 | — |
| 4A | DEC | REG | rW | SZPO | 1 | — |
| 4B | DEC | REG | rW | SZPO | 1 | — |
| 4C | DEC | REG | rW | SZPO | 1 | — |
| 4D | DEC | REG | rW | SZPO | 1 | — |
| 4E | DEC | REG | rW | SZPO | 1 | — |
| 4F | DEC | REG | rW | SZPO | 1 | — |
| 50 | PUSH | REG | rW | — | 1 | stack |
| 51 | PUSH | REG | rW | — | 1 | stack |
| 52 | PUSH | REG | rW | — | 1 | stack |
| 53 | PUSH | REG | rW | — | 1 | stack |
| 54 | PUSH | REG | rW | — | 1 | stack |
| 55 | PUSH | REG | rW | — | 1 | stack |
| 56 | PUSH | REG | rW | — | 1 | stack |
| 57 | PUSH | REG | rW | — | 1 | stack |
| 58 | POP | REG | rW | — | 1 | stack |
| 59 | POP | REG | rW | — | 1 | stack |
| 5A | POP | REG | rW | — | 1 | stack |
| 5B | POP | REG | rW | — | 1 | stack |
| 5C | POP | REG | rW | — | 1 | stack |
| 5D | POP | REG | rW | — | 1 | stack |
| 5E | POP | REG | rW | — | 1 | stack |
| 5F | POP | REG | rW | — | 1 | stack |
| 60 | ADC.IW | IW | rW, immW | SZPCO | 1 | — |
| 61 | ARR_SUM | NONE |  | — | 2 + ceil(N/2) | block |
| 62 | ARR_FIND | NONE |  | — | 2 + ceil(N/2) | block |
| 63 | ARR_COPY | NONE |  | — | 2 + ceil(N/2) | block |
| 64 | MMIO.R32 | MMIO_READ | r32, m | — | 1 | mmio |
| 65 | MMIO.W32 | MMIO_WRITE | m, r32 | — | 1 | mmio |
| 66 | MUL | RW | rW, r/mW | SZP | 2 × W/8 | address |
| 67 | SDIV | RW | rW, r/mW | SZP | 4 × W/8 | address,divide |
| 68 | UDIV | RW | rW, r/mW | SZP | 4 × W/8 | address,divide |
| 69 | SHL | RW | rW, r/mW | SZPC | 1 | address |
| 6A | SHR | RW | rW, r/mW | SZPC | 1 | address |
| 6B | SAR | RW | rW, r/mW | SZPC | 1 | address |
| 70 | JO.S | REL8 | rel8 | — | 1 / 跳转 2 | address |
| 71 | JNO.S | REL8 | rel8 | — | 1 / 跳转 2 | address |
| 72 | JB.S | REL8 | rel8 | — | 1 / 跳转 2 | address |
| 73 | JAE.S | REL8 | rel8 | — | 1 / 跳转 2 | address |
| 74 | JE.S | REL8 | rel8 | — | 1 / 跳转 2 | address |
| 75 | JNE.S | REL8 | rel8 | — | 1 / 跳转 2 | address |
| 76 | JBE.S | REL8 | rel8 | — | 1 / 跳转 2 | address |
| 77 | JA.S | REL8 | rel8 | — | 1 / 跳转 2 | address |
| 78 | JS.S | REL8 | rel8 | — | 1 / 跳转 2 | address |
| 79 | JNS.S | REL8 | rel8 | — | 1 / 跳转 2 | address |
| 7A | JP.S | REL8 | rel8 | — | 1 / 跳转 2 | address |
| 7B | JNP.S | REL8 | rel8 | — | 1 / 跳转 2 | address |
| 7C | JL.S | REL8 | rel8 | — | 1 / 跳转 2 | address |
| 7D | JGE.S | REL8 | rel8 | — | 1 / 跳转 2 | address |
| 7E | JLE.S | REL8 | rel8 | — | 1 / 跳转 2 | address |
| 7F | JG.S | REL8 | rel8 | — | 1 / 跳转 2 | address |
| 86 | XCHG.M8 | M8 | r/m8, r8 | — | 1 / 内存 2 | address |
| 87 | XCHG.MW | MW | r/mW, rW | — | 1 / 内存 2 | address |
| 88 | MOV.M8 | M8 | r/m8, r8 | — | 1 | address |
| 89 | MOV.MW | MW | r/mW, rW | — | 1 | address |
| 8A | MOV.R8 | R8 | r8, r/m8 | — | 1 | address |
| 8B | MOV.RW | RW | rW, r/mW | — | 1 | address |
| 8C | LEA | LEA | rW, m | — | 1 | address |
| 8D | MOV.IW | IW | rW, immW | — | 1 | address |
| C2 | RET | IMM16 | imm16 | — | 2 | stack |
| C3 | RET | NONE |  | — | 2 | stack |
| C4 | CALL | REL16 | rel16 | — | 2 | stack,address |
| C5 | CALL | RM | r/mW | — | 2 | stack,address |
| C6 | JMP.S | REL8 | rel8 | — | 2 | address |
| C7 | JMP.L | REL16 | rel16 | — | 2 | address |
| C8 | JMP | RM | r/mW | — | 2 | address |
| C9 | LOOP | REL8 | rel8 | — | 1 / 跳转 2 | address |
| CA | INT | IMM8 | imm8 | — | 4 | irq |
| CB | IRET | NONE |  | restore | 4 | irq |
| CC | TRAP | NONE |  | — | 4 | trap |
| CD | SVC | IMM8 | imm8 | — | 4 | service |
| CE | WFI | NONE |  | — | 1 | — |
| F4 | HLT | NONE |  | — | 1 | — |
| 0F01 | RDCR | CONTROL | r32, CRx / CRx, r32 | — | 2 | control |
| 0F10 | FADD | FLOAT | r32, r/m32 | — | 4 | address,fpu |
| 0F11 | FSUB | FLOAT | r32, r/m32 | — | 4 | address,fpu |
| 0F12 | FMUL | FLOAT | r32, r/m32 | — | 5 | address,fpu |
| 0F13 | FDIV | FLOAT | r32, r/m32 | — | 12 | address,fpu |
| 0F14 | FSQRT | FLOAT | r32, r/m32 | — | 16 | address,fpu |
| 0F15 | FCMP | FLOAT | r32, r/m32 | SZPCO | 4 | address,fpu |
| 0F16 | I2F | FLOAT | r32, r/m32 | — | 4 | address,fpu |
| 0F17 | F2I | FLOAT | r32, r/m32 | — | 4 | address,fpu |
| 0F18 | FROUND | FLOAT | r32, r/m32 | — | 4 | address,fpu |
| 0F70 | JO.L | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F71 | JNO.L | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F72 | JB.L | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F73 | JAE.L | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F74 | JE.L | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F75 | JNE.L | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F76 | JBE.L | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F77 | JA.L | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F78 | JS.L | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F79 | JNS.L | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F7A | JP.L | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F7B | JNP.L | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F7C | JL.L | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F7D | JGE.L | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F7E | JLE.L | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F7F | JG.L | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F80 | RLO.LD | BIT | r/m8 | RLO | 1 | address |
| 0F81 | RLO.LDN | BIT | r/m8 | RLO | 1 | address |
| 0F82 | RLO.AND | BIT | r/m8 | RLO | 1 | address |
| 0F83 | RLO.ANDN | BIT | r/m8 | RLO | 1 | address |
| 0F84 | RLO.OR | BIT | r/m8 | RLO | 1 | address |
| 0F85 | RLO.ORN | BIT | r/m8 | RLO | 1 | address |
| 0F86 | RLO.ST | BIT | r/m8 | — | 1 | address |
| 0F87 | RLO.SET | BIT | r/m8 | — | 1 | address |
| 0F88 | RLO.RST | BIT | r/m8 | — | 1 | address |
| 0F89 | RLO.PUSH | NONE |  | — | 2 | stack |
| 0F8A | RLO.POP | NONE |  | RLO | 2 | stack |
| 0F8B | SETCC | CONDITION | cc | RLO | 1 | — |
| 0F8C | JR | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F8D | JNR | REL16 | rel16 | — | 1 / 跳转 2 | address |
| 0F90 | HW.TRIGP | FB | m | RLO | 2 | instance |
| 0F91 | HW.TRIGN | FB | m | RLO | 2 | instance |
| 0F92 | HW.TON | FB | m | RLO | 4 | instance |
| 0F93 | HW.TOF | FB | m | RLO | 4 | instance |
| 0F94 | HW.TP | FB | m | RLO | 4 | instance |
| 0F95 | HW.CTU | FB | m | RLO | 4 | instance |
| 0F96 | HW.CTD | FB | m | RLO | 4 | instance |
| 0F97 | HW.PID | FB | m | RLO | 16 | instance |
| 0F98 | HW.ALARM | FB | m | RLO | 6 | instance |
| 0F99 | HW.RAMP | FB | m | RLO | 6 | instance |
| 0F9A | HW.AVG | FB | m | RLO | 8 | instance |
| 0F9B | HW.SCALE | FB | m | RLO | 6 | instance |
| 0F9C | HW.MBOX | FB | m | RLO | 4 | instance |
| 0F9D | HW.CTUD | FB | m | RLO | 4 | instance |
| 0F9E | HW.SR | FB | m | RLO | 2 | instance |
| 0F9F | HW.RS | FB | m | RLO | 2 | instance |
| 0FF0 | PROBE | IMM16 | imm16 | — | 0 | — |
| F3A5 | REP MOVSD | NONE |  | — | 2 + N | block |
| F3AB | REP STOSD | NONE |  | — | 2 + N | block |
