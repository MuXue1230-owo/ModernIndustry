# PLC 兼容边界与格式版本

本页记录 IC-1D 用例和实现补充，和[合并技术表](plc-v1.4-reference.md)一起使用。修订稿给出的规则优先。下文明确标为开发约定的细节在发布前仍可调整，修改时同步更新读写器、独立字节样本和迁移报告。

## 保留的行为

| 条件 | 独立预期 | 检查位置 |
|---|---|---|
| 中文、无头文本、嵌套块注释、库与递归 | 去注释后保留旧任务摘要，错误范围指向原文。库只导入定义，不复制其主程序 | ParsedProgramTest、PlcSubroutineTest、ProgramPackageTest |
| 默认数组、声明数组 | 默认下标 0–63，显式 3–5 的 2 无效，越界报错 | PlcLanguageContractTest、ParsedProgramTest |
| AND、OR、梯形图串并联 | 四个右侧探针按源码顺序各读一次，即便前一项足以决定结果 | PlcLanguageContractTest |
| SEL、IF、MUX | 未选中的设备访问和越界下标均不执行，结果依次为 10、20、20 | PlcLanguageContractTest |
| SFC | 同一输入连续满足两个转移时，每扫描只走一步。先写旧步输出零，再写新步输出 | PlcLanguageContractTest |
| ST 与梯形图自定义 FB | 独立实例每扫描分别累加 2 和 3，互不覆盖 | PlcLanguageContractTest |
| 别名、参数 | 声明顺序保留，提示标签优先，唯一候选兜底，零覆盖值有效，未声明参数不进入常量表 | ParsedProgramTest、ProgramPackageTest、ProgramSharingGameTests |
| 模板和存档 | 源 PLC 有三件，模板落地零件，绑定、参数和待写程序保留。存档则能恢复挂起任务 | M6FixtureGameTests 和 [M6 清单](../mi-machines/src/test/resources/plc/m6/manifest.json) |

## 有意改变的行为

- 旧无类型值按 REAL/f32 导入。`0.1 + 0.2` 的目标位模式是 `0x3E99999A`，`16,777,217` 转 REAL 得 `16,777,216` 并报告精度损失。ID、订单句柄、索引和计数器保留独立的整数类型。相同输入作为订单句柄必须精确保持 `16,777,217`。测试见 ValueSemanticsTest。
- BOOL 仅接受 0/1，INT 采用有符号 32 位。地址用四字节容器，最大 `0xFFFFFF`。越界不得回绕。开发约定沿用 OrderBook 的有符号 int 表示订单编号，ID、计数器、索引也按 i32 存储。业务上的允许范围由具体设备再校验。LegacyNumbers 拒绝非有限值、超范围和隐式截断，报告原因并保留原始记录供迁移器处理。
- M6 同一扫描执行两次 `TON(IN := 1, PT := 0.4s)` 时 ET 可达 0.4 s。新计时参考 TimerBlock 在 DT=200 ms 时只推进至 200 ms，再次扫描才达到 400 ms。开发约定首次调用消费本次 DT，重复调用仍处理边沿与复位。未调用的扫描不补时。TON、TOF、TP 都有重复调用测试。
- M6 的 ROM 条数、RAM 格数、VM 费用和同步 CALL 时序只用于历史报告。固件目标使用字节、逻辑周期与跨扫描回执。新后端尚须按 IC-4、IC-5 在设备上验证这些差异。

## 不可直接迁移的状态

| 字段或状态 | 处理 |
|---|---|
| 旧 PC、任务帧、值栈和轮转位置 | 旧夹具须可回放。切换原生目标时丢弃执行现场，停机重新 POST |
| 强制量、暂存设备引用、旧预算、未确认的非幂等调用 | 不恢复强制输出或自动重发，保留诊断与待核对清单 |
| 未匹配的保持值和未知版本字段 | 稳定名、类型、长度、布局版本全匹配才允许导入，其他值原样归档 |
| 旧 program 与片上源码冲突、库缺失、非空目标片 | 保存双方和来源，禁止隐式覆盖或恢复盘补库 |
| 实物和世界身份 | 只能从原存档或实际消耗恢复。模板、程序包、程序卡均不能新增硬件或继承权限 |

## 格式开发约定

[Formats](../mi-plc/src/main/java/io/github/muxue1230/mi/plc/image/Formats.java) 将 ISA、内部 ABI、对象格式分开编号，首版均为 1。型号参数重载不能改变这些编号。对象读写器必须验证架构与三个版本，跨版本重建对象。MIRM 维持修订稿的 16 B 主头，用 flags.bit6 标识此版布局，bit4 清零。不得把版本号写进保留位。将来有不兼容的目标编码或 ABI 时应分配新布局标记，并保留显式离线转换路径。

- minRam16 取总 SRAM 最小字节数除以 16 向上取整。此单位可在 u16 中覆盖全部 656 KiB SRAM。需要 17 B 时编码为 2。
- RISC 的固定位宽必须相同，防止换机后算术回绕变化。CISC 允许能力足够的 CPU 进入目标低模式。FPU 能力独立检查。
- [三份手制镜像](../mi-plc/src/test/resources/image) 都只执行 HLT，最低内存填 1 单位。不含库、符号或额外数据。RISC II 的 44 B 样本 CRC 为 0x66F5，CISC II 的 41 B 样本为 0x3D45，FAT 的 61 B 样本为 0x6658。校验值来自 Python 标准库 `binascii.crc_hqx`，初值 65535。两种 TEXT 的物理地址均为 0x1000，FAT 的文件偏移分别为 56 和 60。FormatContractTest 直接读取这些原始字段。

主操作码按合并技术表逐项冻结。原稿未定义的编码、重定位及费用在 IC-2 单列开发约定和正反例。ISA 表变化必须通过解码唯一性、保留位、字节往返和费用覆盖检查。

## IC-2 镜像约定

[Mirm](../mi-plc/src/main/java/io/github/muxue1230/mi/plc/image/Mirm.java) 按段表顺序打包，各段起点补齐到 4 B。最后一个载荷按实际长度结束。读入时允许段表和载荷顺序不同，逐字节验证内部零填充及介质尾部的 FF。BSS 必须有正长度，空段统一省略。旧无标记镜像报 `UNMARKED_IMAGE`，只能显式离线转换。FAT 中两份 TEXT 分别和所有共享段核对物理地址。

[Loader](../mi-plc/src/main/java/io/github/muxue1230/mi/plc/image/Loader.java) 用已安装的芯片预检容量。低区 DATA 和 BSS 的最高结束地址向上对齐到栈槽宽度作为栈底，栈顶为 0xC000。每次成功装载产生独立总线，失败不改当前实例。绑定与库检查接收冻结的配置，安全输出由机箱提交。BIOS、IRQ 和运行时保持提交另见 IC-3、IC-5。

两稿没有给出 retainBytes 与非连续保持段的换算。开发约定从 0xC000 计到最后一段 RETAIN_INIT 的排他结束地址，段间空洞占用容量。PersistAll 继续按段表顺序紧排声明的 DATA_INIT 和 BSS，禁止包含栈、I/O、指令和寄存器。总长度写入 retainBytes，有保持数据须置 NeedNVRAM。恢复只读取实际声明的字段，保留区间的空洞不从旧快照导入。
