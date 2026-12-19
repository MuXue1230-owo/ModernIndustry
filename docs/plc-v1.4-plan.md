# MI 工业计算 v1.4 实施计划

**状态**　M6 后的开发计划。IC-1 至 IC-3 已完成离线验收。IC-4 正在实施。IC-5、IC-6、M7 和 M8 待实施。v1.4 仅表示设计规格，模组、公开 API、存档和镜像分别管理版本。

**版本优先级**　以 `MI-PLC-v1.4-M6.md`（修订稿）为准。《ModernIndustry 工业计算与 PLC 体系架构冻结定稿 v1.4》（冻结稿）补充未被修订的细节。两稿冲突时直接采用修订稿。指令、周期、寄存器及版本差异见[合并技术表](plc-v1.4-reference.md)。下文按本地 M6 代码拆分，标为“建议”的内容需要通过夹具或评审确认。

**第一项交付**　先固定旧世界数据和逐扫描行为，再拆前端。首个可玩目标是同一份采掘排水 ST 在 RISC II 和 CISC II 上分别编译、烧录、运行，断电、拔库、重载和复制机箱后仍能解释每次输出和每件物品的去向。M7 可以同步做测绘与施工，M8 的正式长测等硬件、工厂蓝图和迁移路径稳定后执行。

## 1. 从哪些代码开始

下表的 Java 路径省略 `src/main/java/io/github/muxue1230/mi/`。测试从对应模块的 `src/test` 或 `mi-neoforge` 的 `neoforge/gametest` 进入。

| 现状与依据 | 对应改动 | 用什么验证 |
|---|---|---|
| [根构建](../build.gradle) 让 [mi-plc](../mi-plc/build.gradle) 单独运行 Java 21，其他通用模块接入 NeoForm。[平台打包](../mi-neoforge/build.gradle) 手列 commonProjects | 保持开发加载、合并 JAR 和 CI 模块矩阵一致。mi-core 不引用 mi-plc | 不带 Minecraft 的 JVM 能编译并运行样例。发布 JAR 能启动且不依赖测试类 |
| [PlcLexer](../mi-plc/src/main/java/io/github/muxue1230/mi/plc/frontend/PlcLexer.java)、[ParsedProgram](../mi-plc/src/main/java/io/github/muxue1230/mi/plc/frontend/ParsedProgram.java) 和 [ProgramText](../mi-plc/src/main/java/io/github/muxue1230/mi/plc/frontend/ProgramText.java) 位于 mi-plc | 游戏入口 [PlcProgram](../mi-machines/src/main/java/io/github/muxue1230/mi/machines/control/plc/PlcProgram.java) 适配 MiText，设备识别、资源重载及 PlcDiagram 序列化留在宿主 | 无头文本、中文、错误定位、库缺失、绑定次序和参数覆盖逐项对照 |
| [PlcVm](../mi-machines/src/main/java/io/github/muxue1230/mi/machines/control/plc/PlcVm.java) 执行 PlcCompiler 生成的栈字节码。M5e 区分周期和展开权重。基础控制器另走 ControlProgram.run | 双后端分别生成机器码。基础控制器规则也降到同一 IR，由内置硬件执行。旧 AST 解释器 LegacyPlcVm 与 M6 栈 VM 分别留作测试参考 | PlcBytecodeParityTest、ControlProgramTest、PlcSubroutineTest、PlcBackgroundTaskTest 和独立参考向量 |
| [PlcHardware](../mi-machines/src/main/java/io/github/muxue1230/mi/machines/control/plc/PlcHardware.java) 用条数和格数计容量，PlcCpuProfiles 同时维护 byId 和 byIsa，按 ISA 查表时 RISC/CISC 默认选 II | 改为按具体型号和版本锁定同一份不可变 profile。条数、格数、周期和字节分开记录 | 同 ISA 的 II、III 分别重载，整批坏表回退，扫描中途换表或换 CPU 不混用 |
| [PlcBlock.PlcBlockEntity](../mi-machines/src/main/java/io/github/muxue1230/mi/machines/control/plc/PlcBlock.java) 在 tick 中调用 vm.scan，WorldIo 直接读写设备、执行命令，断连可返回 NaN。[PlcContext](../mi-api/src/main/java/io/github/muxue1230/mi/api/plc/PlcContext.java) 暴露 ServerLevel 和 CompoundTag | 由服务器主线程冻结输入、授权及提交。断连状态独立于数值。旧 PlcContext 只在主线程构造，禁止传入计算线程 | 同一输入用直跑、并行、乱序完成三种方式回放，比较输出、故障、订单和物品 |
| [MiConfigurable](../mi-core/src/main/java/io/github/muxue1230/mi/core/config/MiConfigurable.java) 由复制器、原版模板采集和 Create 共用。M6 源码和 ROM 已分流 | M7 只读写配置，IC-5 扩展无源码提示、缺库暂存和本地授权。已编程 ROM 不得被覆盖 | ConfigSafetyGameTests、CreateGameTests、ProgramSharingGameTests 叠加源设备、物品栏及落地设备的数量核对 |

## 2. 依赖、接口和提交边界

```text
游戏编辑器 / CLI / LSP
        │ 源码、库快照、机箱、CPU 型号
        ▼
mi-plc  frontend → 类型化 IR → RISC / CISC → 各自对象文件 → 链接 → MIRM
        汇编源 ───────────────→ 同目标汇编器 ────────┘          │
        Tier-0 ← MemoryBus ← BIOS / Loader ←───────────────────┘
        ▲ 输入快照与回执                 │ 输出、命令请求、诊断
        │                                ▼
mi-machines  Pre 采集 → 调度本次扫描 → Post 主线程校验及提交
        │ DataNetwork、硬件、LV、热量、世界存档、设备权限
mi-neoforge  游戏事件、物品组件适配、网络、界面、Create、GameTest
```

- **编译边界**　mi-plc 只依赖 mi-api 中可独立加载的纯 Java 类型。新增设备描述、端口方向与量程、扩展卡和诊断 DTO。现有 mi-api 仍有游戏类型，单独检查运行时依赖与类加载。不得把整个游戏类路径交给 CLI。现有编辑器和物品实现先保留在原模块，通过适配器接入。
- **建议接口**　`compile(source, libraries, target, profile) → object + diagnostics`，`link(objects, layout) → image + map`，`post(image, hardware, bindings) → bootPlan | fault`。每个阶段保留源码区间、符号及目标地址映射。烧录前完整回读，失败保留旧片。
- **扫描边界**　Pre 在 tick n 冻结 n−1 末输入、绑定、IRQ、型号和回执。每台机箱的 `scan(snapshot, committedState, budget, epoch)` 返回候选状态、输出影子、请求和指标。Post 按持久机箱 ID 排序，检查 epoch、镜像版本、设备存在性和写权限，再发布输出及新状态。其他 PLC 最早在 n+1 可见。直跑也遵守此规则，卸载期间不追算。
- **世界命令**　保留 `MiApi.plc().registerCall`，补参数模式、费用和副作用分类。库存、订单、维护等必须让出执行，主线程用机箱 ID、启动代次、单调序号去重。已提交结果持久化，下次扫描可见。结果未知的非幂等命令停在人工核对状态。WorldIo 调用额度独立按旧型号倍率计算，旧扩展默认收 8 周期。
- **版本切换**　整包校验 schema 2 的型号、每条指令费用、功率和预算，成功后在扫描边界原子替换。镜像、SKU、模式、FPU、profile 版本共同组成执行缓存键。变更编码、权限或缺项均拒绝，继续使用上一版。

## 3. 可独立提交的开发批次

### IC-1　冻结基线并拆前端

按下列顺序提交，每次保持 M6 可构建、可运行和可回退。

**1A 已落地**　[M6 样本清单与回放方法](../mi-machines/src/test/resources/plc/m6/README.md)覆盖六份内置示例、12 个基准、11 个边界程序和一个外部库。三种 M6 型号共 177 次扫描。四项 M6FixtureGameTests 读回八份真实 SNBT，分别检查运行状态、空片写入、库片拔出和模板物品数。

**1B、1C**　`:mi-plc:test` 校验编译及运行类路径，并用 JDK 的 jdeps 递归检查可达 API 类型。离线测试编译真实源码，宿主测试比较语法树、元数据、诊断和 M6 轨迹。主程序与库分别定位，行列从 1 起算，列为 UTF-16 偏移，结束列为排他上界。程序包仍按 M6 的版本读写，执行器切换留在后续批次。

**1D**　[兼容边界与格式版本](plc-compatibility.md)列出手算断言、变化项、不可迁移状态、开发约定和手工镜像样本。保留旧执行器用于现阶段回归。后续用相同输入验证两套机器码后端。

| 顺序 | 交付 | 验收证据 |
|---|---|---|
| 1A | 在现有 GameTest 通过真实的物品组件、方块实体和模板保存路径采样，提取六份内置 `.mipl`、12 个基准和边界程序。建议放在 `mi-machines/src/test/resources/plc/m6/`，按用途分目录 | 清单记录生成提交、版本、输入、芯片、库、每扫描期望、物品计数和样本摘要。普通 PLC、中控、基础控制器、未成型控制器及无 ROM 均可读回 |
| 1B | 增加 `mi-plc`、纯 Java 测试、依赖检查。修改 settings.gradle、根构建、mi-machines 依赖、mi-neoforge 打包和 CI 的模块矩阵 | 在无 MC/NeoForge 的测试进程执行最小编译。单测、两套 GameTest 和 jar_link_check 仍通过 |
| 1C | 拆 ProgramPackage 的文本编解码与设备识别。抽取 PlcLexer、PlcProgram 的语言部分。用诊断码、行列范围和参数替代 MiText。游戏侧适配原签名，先保持执行器不变 | 同一文本从游戏、测试入口读出的 AST、元数据、库依赖和错误位置一致。CI 检查纯模块不依赖 mi-core、mi-machines、NBT 或 Level |
| 1D | 冻结类型、行为和格式样例。为旧语义、预期改变和不可迁移项分别建清单。定下 ISA 表、对象文件和镜像的版本管理方式 | 每一项差异有独立预期，旧 VM 双跑仅作参考。按合并技术表固定已分配编码，未指定的操作数细节单列测试向量 |

必须覆盖的语义包括中文符号、无头文本、块注释、默认 64 格与声明数组、索引越界、两种 FB 调法、递归与库 ROM。用故障分支或调用计数证明 AND/OR、梯形图串并联全求值，SEL/IF/MUX 只执行选中分支。SFC 按扫描初态判转移，清退出步非保持输出，再执行激活步。同一定时器每扫描最多推进一次。旧无类型值导入 REAL/f32，另测 BOOL/u8、INT/i32、24 位地址、非有限值、窄化及超过 2²⁴ 的订单句柄，ID 不经过浮点数。

### IC-2　双汇编、链接、MemoryBus 与 MIRM

**实现记录**　[补充约定](plc-isa-v1.md)和[自动生成手册](plc-opcodes-v1.md)覆盖 53 个 RISC、204 个 CISC 编码。两个汇编器 → [对象与链接](plc-object-v1.md) → [MIRM](plc-compatibility.md) → 逐段装载已接通。[七份回放文件](../mi-plc/src/test/resources/link/replay-v1.txt)由 `:mi-plc:test` 重建并比对，链接图生成在 `mi-plc/build/ic2-replay`。跨对象调用样例的 RISC II、CISC II TEXT 分别为 44 B、26 B，FAT 共 202 B。这里只记录编码和布局，运行周期和结果由 IC-3 验证。

1. 依据[合并技术表](plc-v1.4-reference.md)和第 6 节的逐指令验证项，建立可机器读取的编码表，同源生成汇编、解码和手册。分别测试 RISC 定长 4 B、PC+4 字偏移、24 位地址及伪指令，CISC 1–7 B、下一指令字节偏移、0x0F 扩展、0x60–6B 勘误、Mod=11 的 RM=4。核对两套传参、寄存器保存、返回、栈对齐和故障约定。
2. `.mrasm → .mrobj` 和 `.mcasm → .mcobj` 各自链接。拒跨 ISA 调用、重定位溢出、未定义符号、低模式越界。FAT 允许互斥 TEXT 共用目标地址，禁止文件载荷重叠。无法共享数据布局时输出两个单目标。
3. 实现 24 位小端稀疏总线和逐段装载。按合并技术表第 5 节建区间测试表，覆盖首尾字节、跨区、环绕、未安装介质、只读、不可执行和 MMIO 宽度与对齐。先验证整个访问再产生副作用。CISC Mode 0/1 不可访问扩展区。
4. 主头 bit6 必须为一，bit4 必须为零，bit5 仅覆盖声明的可写用户数据。TEXT 段 bit0 保留为零，非 TEXT 段 bit0 为 DeadbandEligible。段数 1–64，元数据长度 `24 + 16 × count` B。逐项验证十类段、BSS、元数据、FAT、入口和实际介质长度。CRC-16/CCITT-FALSE 在校验字段置零后覆盖 imageBytes，排除片尾填充。标准向量 `123456789 → 0x29B1`。用独立手制字节样本交叉验证读写，旧无标记镜像只允许显式离线转换。

**退出条件**　两种汇编均能往返，正反例逐条落盘，损坏镜像拒绝且内存、输出与原片不变。保留对象、链接图、最终镜像及诊断位置供 IC-3 回放。

### IC-3　Tier-0、启动及外设

**实现记录**　[执行与外设约定](plc-runtime-v1.md)列出 257 个编码的执行与计费、IC-2 镜像回放、BIOS 复位和服务、IRQ、设备、Mask ROM、九个软件浮点入口及中断现场恢复。两种 ISA 均执行真实汇编。IC-3 的快照用于进程内回放，正式机箱和世界存档的切换仍在 IC-5 之后。

- 先用最小手写汇编验证两核的取指、分支、调用、返回、运算位宽与异常，再接 BIOS、Mask ROM 和软件浮点库。POST 依次检查硬件、格式、校验、架构、容量、区间、绑定、库，成功后初始化数据和中断。失败保持安全输出。
- 逐指令记录取指、执行、数据、等待、扩展费。数据传输按字节数除以总线字节宽度向上取整，非对齐普通访问加 1，MMIO 不允许非对齐。条件不成立照收取指和 1 周期，BL 写 LR 不重复计费。
- 实现 32 位 GPIO、两路 Timer、UART、两个扩展窗口及 IRQ。测试窄模式 32 位 MMIO、共享 #7 定时器分别清状态、UART 16 B 收发及 8N1、边沿合并、屏蔽、W1C、优先级、禁止嵌套、IRET 和故障优先。每个外设先用离线总线脚本验证。

**退出条件**　两核各自覆盖全部指令的解码、边界、标志、权限、栈和故障。两核能从 IC-2 镜像启动并回到主程序，相同输入的寄存器、访存、周期和 IRQ 轨迹可重放。

### IC-4　高层语言、后台任务和型号

**实现记录**　[五种物理 CPU 与 schema 2 周期表](plc-cpu-v2.md)已接入游戏数据包和离线执行器。新旧表都接受回归测试。程序以机器码下装前，机箱仍按 M6 运行。

**编译通路**　按后续确认的需求，编辑器增加 RISC ASM 和 CISC ASM 两项。原有 LD、FBD、SFC、ST、混写程序和基础规则经 MI-IR 转为目标汇编，手写汇编直接进入同一汇编器。两路都要汇编、链接、校验、装载后在目标 CPU 执行。编译输出为 MIRM 二进制，文件使用 `.mirm`，ROM 使用有界二进制字段。编辑源码、查看汇编、程序卡与分享包各走自己的通道。运行时不得用文本重编译替代镜像，不在校验失败时回退到 M6 解释器。旧文本只在明确的迁移或重新构建时转换。

**前端进度**　已用同一套解析器把四种程序和中英文基础规则转为类型化 MI-IR。29 份 M6 程序逐一检查重复构建与跳转目标。整数标识、静态实例、函数私有帧、保持字段、输入输出方向与量程都保留到此层。[后端与后台任务验收](plc-native.md)已覆盖单目标和双目标机器码、五款 CPU 的 295 帧 M6 业务对照、2,000 元素分片求和、多次存档恢复及同片冷启动。M6 执行器仍在游戏内使用，机箱切换和选型栏留在下一批。

- 编译 LD、FBD、SFC、ST 及基础规则到类型化 MI-IR。实现函数栈、静态 FB 实例、显式 RETAIN、窄核多字运算和无 FPU 软件库。IO_MAP 从设备描述生成，写只读 `.auto` 在编译期失败，保留 `.heat = -1` 自动模式。
- 为回边、YIELD、调用边界生成恢复点和最大费用。单段超过整扫描预算时拒绝下装。周期超限触发 WATCHDOG，后台 TIMEOUT 只故障本任务。保存任务标识、映像与库摘要、PC、SP、活寄存器、私有帧、等待请求和状态。恢复时刷新输入，保留局部量。
- CISC 块长最多 256，执行费 `2 + ceil(N/2)` 外加实际访存，预算差 1 周期时零写入。RISC 允许分扫描计算，一致性操作完成后一次发布。对 2,000 元素求和在多个恢复点存盘，最终结果和输出次数与连续运行一致。
- 接入五种 schema 2 型号和三个可选对比栏。撤销旧 `program.cost()` 与 `LOOP_CHARGE` 计费路径。核对 CPU 热更、功率、调用深度和任务数。

**退出条件**　M6 语言夹具经两套后端给出预期的业务结果及故障。语义变更逐条可解释。周期、长度和完成扫描数分开统计。

### IC-5　游戏集成、持久化与迁移

按 5A → 5B → 5C → 5D 合入。先在世界副本跑通迁移和安全启动，再切换正式机箱的执行入口。

#### 5A　硬件、供电和诊断

| 物品注册名 | 目标 | 原 PLC / 中控预算 | 新周期 / 扫描，PLC / 中控 | 待机至满载 |
|---|---|---:|---:|---:|
| cpu_1 | RISC I，8 位 | 256 / 1,024 | 4,096 / 16,384 | 100–500 W |
| high_speed_processor | CISC II，16 位 | 512 / 2,048 | 8,192 / 32,768 | 400–2,000 W |
| risc_cpu_2 | RISC II，16 位 | 768 / 3,072 | 12,288 / 49,152 | 200–800 W |
| cisc_cpu_3 | CISC III，32 位，FPU | 2,048 / 8,192 | 32,768 / 131,072 | 1,200–8,000 W |
| risc_cpu_3 | RISC III，32 位，FPU | 3,072 / 12,288 | 49,152 / 196,608 | 600–3,000 W |

初始预算取原型号的 16 倍。实际程序重新编译计费，禁止用该倍数推算程序耗时或提高世界命令额度。功率按 `idle + (full − idle) × clamp(used / budget, 0, 1)`，休眠取待机。覆盖 80% 电压边界及 UPS、85 °C 和 105 °C 两侧的降频与停机，先判停机。保留 `plc.requirePower`。数据点、编辑器、示例和迁移报告同步标注 ROM/RAM 为 B，扫描为 cycle，任务数和功率独立显示。

标准机 3 主槽、中控 5 主槽，中控第二 ROM 选择库或恢复盘。两片独立编址，只映射选定的主镜像。启动至少配 CPU、主 ROM 和一条 SRAM。旧 ROM I–IV 的 256/1,024/4,096/16,384 条映射为 16/32/64/128 KiB，新增 256 KiB。旧 RAM I–III 的 512/4,096/32,768 格映射为 16/64/256 KiB，补齐 32/128 KiB。最多四条 SRAM，首条的前 16 KiB 映射到低区，余量按槽序进入扩展区。扩展区超过 640 KiB 时 POST 失败。调用深度与任务数分别取已安装条中的最高档。NVRAM 最多四片且合计不超过 8 KiB。T6 预留 BIOS 与扩展插槽，自定义 BIOS 实现后置。

**5B　调度与设备**

先实现同样本的单线程 Pre/Post 参考路径，再加 Worker。预计批次低于 4,096 周期直跑。线程数 `clamp(核数 − 2, 1, 4)`，队列容量 `max(8, 4 × 线程数)`，Post 全批共用 5 ms 截止时间。取消检查到每条指令，块操作有上限。执行器只看快照和私有写集。CPU、ROM、RAM、库变更及卸载使运行代次失效，拒收迟到的结果。扫描间隔 1–20 tick，逻辑时间为间隔乘 50 ms。故障时主线程按 IO_MAP 为受影响的机箱逐槽切换安全输出，缺省值为零。截止前已通过校验的其他机箱可正常提交。

| 情况 | 运行时处理 | 必须留存的证据 |
|---|---|---|
| 库拔出、绑定失效、机箱变化 | 停止受影响机箱，按输出描述提交安全值。恢复盘不能补库 | 所需库及实际摘要、端口、启动代次、无额外写入 |
| 排队已满或全批超时 | 区分 OVERLOAD、TIMEOUT，隔离旧任务，退出前不可重启，退出后人工复位 | 批次起止、队深、机箱 ID、epoch、等待时长、取消确认。记录并重放调度事件 |
| 后台任务超限 | 本任务故障，周期程序继续。周期 WATCHDOG 走机箱故障 | 源码位置、PC、片段最大费、实际费和剩余预算 |
| 请求已扣料但结果未知 | 按回执查账，无法判断则暂停并提示核对，禁止自动重发 | 请求三元组、目标、操作前后物品计数与订单号 |
| 数据包重载失败 | 拒绝新版本，继续使用旧表 | 出错资源、字段、旧版本、有效版本及首次使用扫描号 |

**5C　四条数据通道**

| 通道 | M6 采样位置 | 新规则与反例 |
|---|---|---|
| 世界 | PlcBlock 的 `hw_v=1`、`Items`、`energy`、`memory`、`arrays`、`call_states`、`task_states`、`forced`、`orders`、`pending_program`、`pending_drop_fast_cpu` | 只持久化已提交边界。镜像、库、布局、CPU 匹配才能恢复新任务，旧 PC、旧栈及临时句柄失效 |
| ROM | PlcRomItem 的 `mi_rom_program`、`mi_rom_cost` 和元数据，主片与库片分别采样 | 保存固件、目标、依赖、许可证和可选源码。运行 RAM 不回写。库片与恢复片不可互代 |
| 分享和程序卡 | ProgramCardItem 的 `mi_program`、`mi_source`，MIPLC1、无头文本、ProgramTransferPayloads | 读旧写新，`#!MI-PLC 2` 和 MIPLC2 区分语言、ISA 和机箱。源码 ≤32,000 字符，解压 ≤128 KiB，LongTextNbt 每片 ≤16,000 UTF-8 字节。二进制单独限长分片，FacilitySyncPayload 只发摘要 |
| M6/M7 配置 | `mi_config_only`、`label`、`program`、`bindings`、`params`、`logic_cfg`、未成型 `pending_config` | 仅分享允许的源码、绑定、参数和需求。无源码只留需求摘要。缺库、缺片、目标不符或已编程时不烧录。落地后重新解析权限，拒绝库存、固件、运行态、回执和世界身份 |

EEPROM 保留字段按 16 B 页提交，每 20 tick 检查一次。先按字段选取差值绝对值大于 0.001 的浮点及变化的其他字节，再合并计页。验证同页整数变动不会带入死区内浮点，单页百万次寿命、最低页余量 ≤10% 告警和耗尽只读故障。FRAM 随扫描提交。正常卸载保留影子与已提交值，真实掉电丢弃 SRAM 和未提交 EEPROM，重新 POST。RETAIN 整实例只在稳定名称、类型、长度、布局版本均匹配时迁移。

**5D　副本转换与回退**

1. 离线只读枚举区块、库存、掉落物、程序卡、库片、暂存和蓝图引用。以维度、位置或物品归属与槽号做迁移索引。列出缺件、单位变化、精度损失、绑定和旧同步 CALL 的时序差异。
2. 保留完整原世界，仅转换副本。先记账再兑换，空槽原样保留。对无 `hw_v` 的 `fast_cpu` 和已迁移的 `pending_drop_fast_cpu` 联合去重，已有实物不可补发。旧程序与片上程序冲突则双份归档，未知 4c/4d/4e 字段保留原始值。
3. 按型号和库重编译，写临时介质，Loader 回读并核验容量后原子替换。失败保留旧片及源码。分别在兑换、写片、回执落盘前后中断再跑，第二遍迁移不得新增物品、重发订单或改变已迁入结果。
4. 全部迁入设备以 STOP 启动。核对安全输出、库存预留及未决订单，逐区试车。回退仅使用完整旧世界副本，不能用旧版本打开新格式。切换后的产量无法自动合并回旧世界。

**退出条件**　迁移两遍守恒，空片、非空片、缺库、无源码四类机箱在复制器、原版模板、Create 三条路径逐一通过。验证供电、热保护、拔库、重载、区块卸载、超时隔离、回执去重及掉电恢复。

### IC-6　工具、基准和切换

1. CLI、游戏和 VS Code LSP 复用解析、汇编、链接、装载及诊断。给定相同源码、库、目标、profile 与构建版本，跨入口比较镜像字节和符号表。编辑器展示行列、可执行字节、扫描周期、栈峰值、功耗与故障位置。CLI 补充反汇编、镜像校验、预算分析、离线模拟和测试。VS Code 的六个语言 ID、导航与构建功能见合并技术表。
2. 固定 [PlcIsaBenchmarkTest](../mi-machines/src/test/java/io/github/muxue1230/mi/machines/control/plc/PlcIsaBenchmarkTest.java) 的 12 份程序、输入和完成判据。旧测试给足 10,000 预算扫描一次，再比较 used/budget 和估算 ROM 条数。保留这份历史报告，另按同档真实预算，从相同初态比较完成同一工作所需扫描数。单扫描并列记平，故障或未完成单列，不可充当优势。
3. 单项降幅用 `1 − 本机扫描数 / 对方扫描数`。每架构至少 4 项达到 20%。CISC 的可执行 TEXT 节省按 12 项 `1 − CISC 字节 / RISC 字节` 的算术平均判定，目标 ≥25%，排除共享库和调试段。记录每项周期、功耗、摘要和输出。首轮实测后评估门槛，变更须单列。
4. 正式包仅保留机器码执行器。将旧 PlcVm、PlcBytecode、旧编译器和 LegacyPlcVm 限制在迁移测试中。检查 JAR 清单、内部链接、独立服务器启动和示例导入。发布说明写明不兼容变更、备份、预检与回退步骤。

**未来的 C 语言支持**　放在 IC-6 之后。先确定独立运行环境的 C 子集、整数宽度、指针范围、栈布局与完整 C ABI，接着将 C 前端接入同一套 MI-IR、目标汇编与 MIRM 输出。用同架构 C 与汇编互调、两种 CPU 的边界数值、函数递归、数组越界、I/O 权限、周期预算以及无源码冷启动做验收。实施前不在可用语言菜单中显示 C。

其他后置范围包括 DAP、Tier-1 JIT、DMA、更多外设、自定义 BIOS、微内核、显示卡与网络启动。上述项目不阻塞 IC-6。后续 JIT 每块最多 64 条客户指令或 1,200 B JVM 字节码，先到即止。至少 10,000 组随机程序与 Tier-0 逐位比较状态、周期、异常与输出，并用 JMH、分配分析和 Metaspace 回收检查验证性能。

## 4. 第一条端到端验收线

从 [mining_rig_drain.mipl](../mi-neoforge/src/main/resources/packs/mi_examples/data/mi/mi/plc_library/tutorials/mining_rig_drain.mipl) 提取同一份 ST 输入。它已经会按 `rig.flooded` 写 `drain.run`，并检查截齿余量。现有样例没有库依赖，拔库测试需要另加带库调用的中控变体，标准 PLC 用数据包库验证。

**需要先补的设备行为**　[WaterPumpBlock](../mi-machines/src/main/java/io/github/muxue1230/mi/machines/power/WaterPumpBlock.java) 检测相邻水源并增加泵内储水，`run` 表示启用，不能证明已排干。[MiningRigLogic](../mi-machines/src/main/java/io/github/muxue1230/mi/machines/logic/MiningRigLogic.java) 会复查原坐标是否仍是源方块。[MiningGameTests](../mi-neoforge/src/main/java/io/github/muxue1230/mi/neoforge/gametest/MiningGameTests.java) 的 `floodedStopsAndResumesAfterDrain` 直接用空气替换水源。现有证据只覆盖排干后的复工。

建议在 IC-1 同期单列设备任务，先锁定旧取水行为，再给普通水泵设计显式矿坑排水模式或专用执行器。默认供水与海水泵维持原规则。排水需验证操作权限、目标区块、液体、实际可用能量和接收空间，提供可区分断连、启用、有效排水和受阻的反馈。拒绝操作时不得删水、增水或启动采掘。处理无限源回流、水浸方块与重复请求的策略需单独评审。先用脚本化输入验算联锁，再用实际方块验收。

| 顺序 | 施加条件 | 两个目标都要观察到 |
|---|---|---|
| 1 | NEW_OFF，泵反馈缺失，再接入有效零值 | 首帧不启动。断连有明确诊断，零值仍是有效输入。未确认联锁时不写采掘启动 |
| 2 | 加载同一版本源码、绑定及库，在矿石上方放有限水源 | 机组报 FLOODED，矿石未动。泵得电，水进入可检查的接收端，源格经游戏设备排干 |
| 3 | 封堵出口、恢复出口、再模拟水源回流 | 受阻时不复工。仅实际排干且反馈有效才允许复工，复流再次联锁 |
| 4 | 低备件、拔库、拔主 ROM、切断供电、重载区块 | 物料扣减可对账。程序随片离开，任务、SRAM、RETAIN 分别按事件恢复。普通卸载不冒充真实掉电 |
| 5 | 经复制器、Create 与原版模板放置，分别配置空片、占用片、缺库与无源码镜像 | 原片、库存、机箱和掉落物总数守恒。配置不携带权限或可启动镜像，重新绑定后才允许启动 |

每个案例记录输入时间线、源码与库摘要、两份镜像、扫描数、输出轨迹、故障及回执、逐槽物品差异。不同架构允许完成扫描数不同，按可观察业务事件和规定的延迟对齐。

## 5. 容量、性能和原计划衔接

以下是测试负载设计，尚无 v1.4 实测。以 1、5、10 台同时到期的中控为例，假定均为 RISC III、SCAN 1、每秒 20 游戏刻。每台双影子表 `2 × 512 × 4 = 4,096 B`。每台映射的用户存储上界按 `256 KiB 主 ROM + 16 KiB 低 SRAM + 640 KiB 扩展 RAM + 8 KiB NVRAM = 920 KiB` 计。以下不含库、备份、JVM 对象和调度开销。

| 同时到期机箱 | 每秒扫描 | 单 tick 周期预算上限 | 双影子表 | 映射用户存储上界 |
|---:|---:|---:|---:|---:|
| 1 | 20 | 196,608 | 4 KiB | 920 KiB |
| 5 | 100 | 983,040 | 20 KiB | 4,600 KiB |
| 10 | 200 | 1,966,080 | 40 KiB | 9,200 KiB |

这些是客机周期，不能换算为服务端实际耗时。先在本地测无 PLC 空载、M6 基线和新执行器，固定相同世界、硬件、预热与采样时段。记录 Pre、执行、Post、等待、总 MSPT 的均值和 P95/P99、最长等待、分配量、队列峰值、故障及超时次数。单批等待触及 5 ms 就按 5B 处理，不能据此宣称整服达标。计划使用现有游戏进程和本地测试进程，无新增托管服务。

- **M7 工厂蓝图**　可从 M6 并行开发测绘、几何变换、材料清单、缺件预检、真实扣料、失败退回。只通过 MiConfigurable 传递设备设置，沿用标签和绑定前缀规则。IC-5 完成后再接真实空片烧录、无源码需求提示与权限重验。中途取消、卸载、恢复和重复提交都要核对库存。
- **M8 无人值守**　真实矿床、采掘排水、破碎浮选、备件更换、炼钢、连铸轧制、订单、发电储能与区块加载，全部通过示例包和绑定接线。先跑 24,000 tick 冒烟，再跑 240,000 tick 正式长测。验收要求人工操作 MI 方块 0 次，每类启用耗损件至少自动更换 1 次，订单按期交付率 100%，平均 MSPT 相对空载增量 ≤5 ms。报告须有订单总数、启用部件清单、交互事件及原始计时样本，空订单或未启用磨损不计达标。

## 6. 编码前需要明确的事项

| 最晚阶段 | 待明确事项 | 建议处理 |
|---|---|---|
| IC-2 | RISC 0x31–33 已分配，位格式和执行费未列全。CISC 尚缺部分操作数、标志与费用 | 依据合并技术表逐项补足解码和费用向量，覆盖合法输入、保留位、截断前缀、越界及故障。不得用 M5e 权重或旧扩展 8 周期填空 |
| IC-2 | 两稿均未说明调试与符号表内部布局、对象文件重定位记录。minRam16 的开发约定为每单位 16 B | 明确记录格式与范围。按架构分别验证 FAT 目标地址，对文件载荷统一查重。CISC 低模式单独核对 28 KiB 低 ROM 与物理芯片容量 |
| IC-3 | GPIO、Timer、UART 主要偏移已齐，部分控制位、复位值、权限和等待周期仍缺 | 每个寄存器补齐访问和副作用测试，验证双 Timer 共用 #7、各自清状态，以及窄模式整宽 MMIO |
| IC-3 至 IC-4 | 软件浮点的舍入、非有限结果、除零及窄化诊断需要精确的参考结果。循环与递归片段的最坏费用需可判定 | 先定结果位模式、故障码、恢复点和不可切分调用的费用上限，再写后端。不可证明有界的片段给出源码诊断 |
| IC-5 | 多台 PLC 同写一个设备、稳定机箱 ID 分配与复制后的重新发号、各设备的安全值覆盖规则、断电与崩溃间回执一致性 | 建议默认拒绝多写者，设备覆盖值写入 IO_MAP。复制后发新身份，已有世界身份只由存档恢复。跨存储提交结果不确定时保留审计记录 |
| IC-5 | 80% 供电判定、UPS 保持时长及温升模型需要物理量来源 | 先定义供电采样和热模型。对照 5A 做阈值边界测试，区分掉电和正常卸载 |
| IC-6 | 12 个短程序可能在两台 CPU 上均一轮完成，无法分辨 20% 扫描差 | 保留原 12 例及并列结果。建议另外固定同等产量的批量工作，单独报告并评审阈值，不按结果反向调参 |

**P0 追踪**　01 位宽、02 编码、03 ABI 落在 IC-2/3，04 型号落在 IC-4/5，05 分区、06 总线、07 镜像、08 CRC 落在 IC-2，09 周期落在 IC-3/4，10 IRQ、13 MMIO 落在 IC-3，11 FB 落在 IC-1/4，12 EEPROM、14 Worker 落在 IC-5。

## 7. 开工时怎样复核基线

本地 M6 提交 `74322a8`。Java 21，Minecraft 1.21.1，NeoForge 21.1.268，Create 6.0.11。M6 基线的模组版本为 0.3.1，mi-api 0.7.0。IC-1B 起新增实验性诊断类型，mi-api 开发版本为 0.8.0。当前分支用 unitTest 一次调度各模块的 JUnit，回到历史提交时可按模块运行 `:模块名:test`。两套 GameTest 共用运行目录，顺序执行。

```powershell
.\gradlew.bat unitTest --continue
.\gradlew.bat :mi-neoforge:jar :mi-neoforge:runGameTestServer --console=plain
.\gradlew.bat :mi-neoforge:runGameTestServer -Pwith_create --console=plain
$version = ((Get-Content gradle.properties | Select-String '^mod_version=').Line -split '=', 2)[1]
python tools/jar_link_check.py "mi-neoforge/build/libs/modern-industry-neoforge-$version.jar"
```

两次日志分别核对 required tests 通过总数，第二次还要确认 Create 已初始化且 `mi-common.toml` 启用适配器。JAR 检查使用本次版本的确切文件名，避免混入旧构建。六项静态检查按 [CI 工作流](../.github/workflows/ci.yml) 执行。

M6 本地记录为 7 模块 117 项单测通过，默认与 Create 各 264 项必测通过，六项静态检查通过，713 个打包类的模组内引用完整。两套环境有 Yggdrasil 公钥请求超时，Create 单独加载时另有 6 条沉浸工程锌配方解析错误。未将这些启动日志计作已修复。此记录仅覆盖上述 M6 基线，合并其他分支后需重新采样。
