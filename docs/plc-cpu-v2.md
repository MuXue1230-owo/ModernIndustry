# PLC 处理器与周期表

标准 PLC 与中控使用同一组处理器。下表为内置默认值，机箱的两种预算均按每次扫描统计。M6 列用于旧程序回归，schema 2 列用于机器码执行。IC-4 期间，游戏机箱仍走 M6。新表已随数据包加载，可以在离线执行器上单独验证。

| 物品及新版数据文件 | 物理型号 | 位宽 | FPU | M6 标准 / 中控 | schema 2 标准 / 中控 | 待机 / 满载 W | 世界调用倍率 |
|---|---|---:|---|---:|---:|---:|---:|
| [通用 CPU I](../mi-machines/src/main/resources/data/mi/mi/plc_cpu/cpu_1.json) `cpu_1` | RISC I | 8 | 无 | 256 / 1,024 | 4,096 / 16,384 | 100 / 500 | 1 |
| [高速数据处理器](../mi-machines/src/main/resources/data/mi/mi/plc_cpu/high_speed_processor.json) `high_speed_processor` | CISC II | 16 | 无 | 512 / 2,048 | 8,192 / 32,768 | 400 / 2,000 | 2 |
| [RISC CPU II](../mi-machines/src/main/resources/data/mi/mi/plc_cpu/risc_cpu_2.json) `risc_cpu_2` | RISC II | 16 | 无 | 768 / 3,072 | 12,288 / 49,152 | 200 / 800 | 3 |
| [CISC CPU III](../mi-machines/src/main/resources/data/mi/mi/plc_cpu/cisc_cpu_3.json) `cisc_cpu_3` | CISC III | 32 | 有 | 2,048 / 8,192 | 32,768 / 131,072 | 1,200 / 8,000 | 8 |
| [RISC CPU III](../mi-machines/src/main/resources/data/mi/mi/plc_cpu/risc_cpu_3.json) `risc_cpu_3` | RISC III | 32 | 有 | 3,072 / 12,288 | 49,152 / 196,608 | 600 / 3,000 | 12 |

**型号和模式**　RISC 的指令占 4 B，固定数据位宽，地址宽 24 位。CISC 的指令占 1–7 B，从 8 位 Mode 0 复位，按固件允许的模式切换。8、16 位模式限低 64 KiB，32 位模式使用 24 位地址并受 CR_LIMIT 限制。CISC III 运行 16 位代码仍使用 III 型预算与功率，传输和按宽度定价的操作按当前模式计算。没有独立的 CISC I 物品。无 FPU 的目标可以链接[软件例程](plc-runtime-v1.md#无-fpu-的软件浮点)。

**性能和功率**　新预算初始化为旧值的 16 倍。代码生成和计费方式发生变化，比较选型要实测完成同一工作所需扫描数、代码体积和功率。用电功率随负载从待机线性增加到满载，比例为实际使用周期除以可用预算，限制在 0 到 1 之间。整扫描休眠取待机。每扫描的世界调用额度为服务器基础限额乘表中倍率，中控再乘 4。调整逻辑周期不会改变世界调用倍率。可寻址存储、调用深度和任务数还受实际安装的芯片约束，详见[硬件与槽位](plc-v1.4-plan.md#5a硬件供电和诊断)。

## 数据包

使用 `data/<命名空间>/mi/plc_cpu/<物品名>.json` 覆盖整份型号表。修改同一物品建议覆盖 mi 命名空间内对应文件。两个不同命名空间同时声明同一型号会拒绝整次更新。旧版的 `generic_1`、`risc_2`、`cisc_2`、`risc_3`、`cisc_3` 文件仍只影响 M6。

- `schema` 为整数 2。`isa`、`tier`、`bits` 和布尔值 `fpu` 必须与[物理型号](../mi-plc/src/main/java/io/github/muxue1230/mi/plc/profile/CpuModel.java)完全一致。
- `plc_budget` 和 `central_budget` 是正整数，`idle_watts` 和 `full_watts` 是非负整数，满载值不得小于待机值。数值均以十进制整数写入，最大为 2,147,483,647。
- `cycles` 的键是[操作码手册](plc-opcodes-v1.md)的两位或四位大写十六进制编码。每个 RISC 型号需 53 项，每个 CISC 型号需 204 项，包括当前型号受能力限制的指令。禁止添加未分配项、改编解码或绕过权限。
- 单个数表示执行费。MUL、SDIV 和 UDIV 的数表示每个数据字节的执行费，乘当前位宽除以 8。条件未满足的 RISC 指令固定收 1 执行周期。取指、数据传输、等待和扩展另计。

| 复合费用 | 写法示例 | 计算 |
|---|---|---|
| 条件跳转 | `{"base":1,"taken":2}` | 未跳转 1，跳转 2 |
| XCHG | `{"base":1,"memory":2}` | 寄存器形式 1，内存形式 2 |
| REP | `{"base":2,"per_element":1}` | 2 + N |
| 数组原语 | `{"base":2,"per_pair":1}` | 2 + ceil(N/2)，N 上限 256 |

## 重载和回放

内置版本为 0。重载后先逐份校验，再构造包含五款 CPU 的不可变表。任一项出错都保留旧版，诊断中列出资源或缺失型号。成功后版本递增，已经开始的扫描继续用原表。BIOS 携带型号表进入扫描时，按物理 CPU 选表并锁定版本。恢复进程内快照会恢复该扫描原本的费用。下一次扫描可采用新表。

[离线测试](../mi-plc/src/test/java/io/github/muxue1230/mi/plc/profile/CpuProfileTest.java)验证所有编码与扫描边界。[数据包测试](../mi-machines/src/test/java/io/github/muxue1230/mi/machines/control/plc/CpuProfileJsonTest.java)逐项比较内置表、拒绝非法输入。[游戏测试](../mi-neoforge/src/main/java/io/github/muxue1230/mi/neoforge/gametest/PlcIsaGameTests.java)检查实际加载版本和五个物品。
