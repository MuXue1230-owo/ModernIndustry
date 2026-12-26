# 更新记录 / Changelog

## 0.8.0（2026-12-26）

**Minecraft Java 1.21.1 · NeoForge 21.1.268+ (1.21.1) · Java 21**

服务端和客户端都安装 `industrial-continuum-neoforge-0.8.0.jar`（原名 Modern Industry，保留 `mod_id = mi` 完整兼容旧存档与衍生模组）。无需其他前置模组。选装 Patchouli 可在游戏内查阅全新重写的七本中英双语手册，JEI 或 EMI 可查配方与 3D 结构。离线工具 `mi-plc-cli.jar` 请放在游戏目录外。

Install `industrial-continuum-neoforge-0.8.0.jar` on both client and server (formerly Modern Industry; `mod_id = mi` is preserved for full save and add-on compatibility). No other mods are required. Patchouli unlocks seven completely rewritten bilingual in-game books, and JEI or EMI displays recipes and 3D structures. Keep the optional `mi-plc-cli.jar` outside the game directory.

[中文玩家手册](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.8.0/docs/manual.md) · [English player manual](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.8.0/docs/manual.en.md) · [PLC 编程全书](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.8.0/docs/plc.md) · [MI-P 选材与质检](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.8.0/docs/mi-p.md) · [PLC examples](https://github.com/MuXue1230-owo/IndustrialContinuum/tree/v0.8.0/mi-plc/examples)

### 从 0.7.0 升级 / Upgrading from 0.7.0

先停服并完整备份世界，在副本上同步替换客户端和服务端 JAR（请先删掉旧的 `modern-industry-neoforge-*.jar`，避免双包冲突）。世界数据版本仍为 `1`，`mod_id` 保持 `mi`。旧存档未标记零件的电缆、热管与动力设备沿用原标称参数；已有 Patchouli 旧版手册保持兼容，四本全新 PLC 专精手册可在工作台直接合成。回退请恢复旧模组和整份备份。0.4.x 及更早版本的控制器存档请先跑[离线迁移预检](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.8.0/mi-plc/README.md#升级旧世界)。

Stop the server, back up the whole world and replace the mod JAR on both sides on a copy (remove the old `modern-industry-neoforge-*.jar` so both files are not loaded together). World data version stays at `1` and `mod_id` stays `mi`. Existing untagged cables, heat pipes, shafts and drives keep nominal ratings; existing Patchouli volumes remain compatible and the four new PLC specialty books can be crafted immediately. To roll back, restore the previous JAR and full backup. Worlds from 0.4.x or earlier should run the [offline migration checks](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.8.0/mi-plc/README.md#升级旧世界) first.

### 0.8.0 主要变化 / What’s new in 0.8.0

- **项目正式更名为 Industrial Continuum（InCon）。** GitHub / Gitee 主仓更名为 `IndustrialContinuum`，Modrinth 页面更名为 `Industrial Continuum`（`industrial-continuum`），发布包更名为 `industrial-continuum-neoforge-0.8.0.jar`；保留 `mod_id = mi` 与包名/API 契约以完整兼容既有存档与衍生模组。

  **Renamed to Industrial Continuum (InCon).** GitHub/Gitee repositories moved to `IndustrialContinuum`, Modrinth updated to `Industrial Continuum` (`industrial-continuum`), and the release JAR is now `industrial-continuum-neoforge-0.8.0.jar`, while preserving `mod_id = mi` and package/API contracts for full save and add-on compatibility.

- **高速内存总线、256 MiB 分页 SRAM、16 MHz 调频与超频温控。** 新增第 10 项实验室课题「内存总线」，分三档解锁 1 / 8 / 64 MiB 高速 SRAM（四槽满插 256 MiB）；`0xF300–0xF3AC` 主板桥提供 4 KiB CPU MMU、四域设备 IOMMU、DMA 引擎与动态调频（最高 16 MHz）；五档 CPU 引入架构专属额定频率（只读寄存器 `MI_CPU_RATED` `0xF398`）及超频压频功耗/散热建模，并在工作台与手册给出完整调频与散热指引。

  **High-speed memory bus, 256 MiB paged SRAM & rated/overclocked 16 MHz clocks.** The 10th R&D project (*Memory Bus*) unlocks 1 / 8 / 64 MiB SRAM (up to 256 MiB per board), a 4 KiB CPU MMU, four device IOMMUs, DMA, and dynamic clocking up to 16 MHz. Each CPU architecture now exposes its rated frequency (`MI_CPU_RATED` `0xF398`) with overclocking power and physical cooling/throttling modeling.

- **GBR888 真彩直出与常驻 / 链式引导 B 槽 BIOS。** 点阵显示器新增 640 × 360 GBR888 硬件真彩直出（691,200 B 物理 SRAM，`boot-gbr.c`）；B 槽固件支持 `MI_RESIDENT` 常驻运行、`MI_KEEP_CLOCK` 纯升频交接、`MI_KEEP_BOARD` 整板热交接、可执行 RAM 页链式加载与物理 IVT 异常/中断接管。

  **GBR888 true-color scanout & resident / chainloading B-slot BIOS.** Displays add 640 × 360 GBR888 hardware scanout (`boot-gbr.c`), and B-slot firmware gains `MI_RESIDENT`, `MI_KEEP_CLOCK`, `MI_KEEP_BOARD`, executable RAM chainloading, and physical IVT fault/service routing.

- **64 台满频 PLC 执行引擎优化与稀疏存档。** 深度编译优化 RISC / CISC 32 位热路径、帧预检、条件传送、栈帧与相邻标志位比较；支持在服务端启动期预链接调度类型、利用刻间间隙进行确定性本地扫描、对未触及的扩展 RAM 采用零页写时复制，并改用稀疏非零块快照大幅缩小 PLC 存档体积；新增 64 台同时 16 MHz 20 TPS 节奏压测参数（`-Pmi_plc_room -Pmi_plc_paced -Pmi_plc_prime`）。

  **64-board 16 MHz PLC engine optimizations & sparse snapshots.** Compiled RISC/CISC 32-bit hot paths, frame preflighting, predicated moves, stack frames, and adjacent flag comparisons; pre-linked dispatch types at startup; added inter-tick deterministic local scans, copy-on-write zero backing for unused extension RAM, sparse nonzero-block snapshots, and paced 64-board 16 MHz benchmarking (`-Pmi_plc_room -Pmi_plc_paced -Pmi_plc_prime`).

- **全设施独立位置音效与双语字幕。** 全面重做机器、传动、电力与实验室音效体系：电机、水泵、鼓风机、锅炉、火炬塔、熔炉、电弧炉、汽轮机/燃气轮机、轧机/锻压/飞剪、钻机/破碎/抽油机、加工中心/装配线、洁净室/化工反应釜、断路器与机械臂均按各自位置独立播放启停与运行轨，新增实验室校验与 PLC 烧录反馈音，并补齐完整中英双语字幕。

  **Position-aware industrial audio & bilingual subtitles.** Rebuilt machine, power, mechanical, and lab audio with independent per-machine start/run/stop tracks across motors, pumps, blowers, boilers, flares, furnaces, turbines, rolling/pressing/shearing, mining/crushing/oil pumps, machining/assembly, cleanrooms/chemical plants, breakers, robotic arms, lab trials, and confirmed PLC ROM writes—complete with bilingual subtitles.

- **MI-P 选材、换芯与实测损耗热回收。** 与支持 `mi_physics:service/v1` 的 MI-P 联动：五档电缆、热管、加热器、传动轴、齿轮箱（青铜轴套检修保轴）、电动机与透平叶片/线圈按实际材质、制造等级与温度结算电阻、I²R 发热、导热、扭矩与寿命，支持工作台装配、现场换芯、带磨损拆装与温差发电余热回收。

  **MI-P service assemblies & live re-coring.** With a `mi_physics:service/v1` MI-P build, cables, heat pipes, heaters, shafts, gearboxes (with bronze bushings protecting shafts), motors, and turbine spares compute real resistance, I²R heating, heat transfer, torque, and lifetime by material and grade, with live re-coring and thermoelectric waste-heat recovery.

- **全量文档重写与七本游戏内中英双语手册。** 全仓文档从零基础到软硬件工程师水准手写翻新，Patchouli 拆分为七本专题双语百科（首次进世界自动获赠绿皮并解锁全部配方）：《工业基础入门》（开局赠送）、《高级工程师指南》（书+燧石，55 座设施 3D 投影与 10 大研发）、《PLC基础入门》（书+红石粉）、《PLC高阶控制指南》（书+红石粉+中继器）、《PLC编程：MI-C语言精通》（书+红石粉+铜锭）、《PLC编程：MI-CISC语言精通》（书+红石粉+铁锭，204 条指令速查）、《PLC编程：MI-RISC语言精通》（书+红石粉+金锭，53 条指令速查）。

  **Full documentation rewrite & 7-book bilingual Patchouli encyclopedia.** Rewrote all repository documentation from zero-basis fundamentals to systems engineering, and expanded Patchouli into seven specialized bilingual books unlocked on first join: *Industrial Foundations* (starter gift), *Senior Engineer’s Guide*, *PLC Fundamentals*, *PLC Advanced Control*, *Mastering MI-C*, *Mastering MI-CISC* (204 opcodes), and *Mastering MI-RISC* (53 opcodes).

### 已知限制 / Known limits

离线连线只传标量信号，不模拟物流事务或真实网络。游戏里的单步会驱动实际输出，后续机器故障不会撤销先前的输出，建议先断开危险负载。实体键鼠、异地联机与独立 Storage 模组建议在测试副本中先行验收。

Offline wires carry scalar signals only. An in-game step actuates real machinery and later faults do not reverse earlier outputs—disconnect hazardous loads first. Physical HID peripherals, remote multiplayer, and the separate Storage mod should still be verified on a test copy first.

## 0.7.0（2026-12-22）

**Minecraft Java 1.21.1 · NeoForge 21.1.268+ (1.21.1) · Java 21**

服务端和客户端都安装 `modern-industry-neoforge-0.7.0.jar`。无需其他前置模组。选装 Patchouli 可读游戏内教程，JEI 或 EMI 可查配方。离线工具 `mi-plc-cli.jar` 放在游戏目录外。

Install `modern-industry-neoforge-0.7.0.jar` on both client and server. No other mods are required. Patchouli adds in-game guides. JEI or EMI can show recipes. Keep the optional `mi-plc-cli.jar` outside the game directory.

[中文玩家手册](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.7.0/docs/manual.md) · [English player manual](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.7.0/docs/manual.en.md) · [PLC 编程](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.7.0/docs/plc.md) · [PLC examples](https://github.com/MuXue1230-owo/IndustrialContinuum/tree/v0.7.0/mi-plc/examples)

### 首次游玩 / Getting started

先用煤把一份粗铁炼成铁锭。电网、PLC、BIOS 和逆向研发都可以留到以后。

Start with one iron ingot from raw iron and coal. You can leave power grids, PLCs, firmware and research for later.

1. **破碎。** 木棍放上排中央，燧石放正中，两侧和底排放圆石，合成手摇破碎台。上方留空，手持粗铁右击放入，空手右击 8 下，捡起碎铁矿。

   **Crush.** Craft a Hand Crusher with a stick at the top center, flint in the middle and cobblestone on either side and across the bottom. Leave space above it. Right-click with raw iron, then right-click 8 times with an empty hand and collect the crushed ore.

2. **成型。** 用原版熔炉先烧 4 个铁锭做扳手。用熔炉和 7 块红砖块做控制器，再用 24 块红砖块搭 3×3×3 炉体。底层铺满，控制器放在正面中央，中层和顶层中心留空。用扳手右击控制器。

   **Form the furnace.** Smelt 4 iron ingots for a wrench. Use a furnace and 7 brick blocks to craft the controller. Build a 3×3×3 shell with 24 more brick blocks. Fill the base, place the controller in the center of the front face and leave the middle of the upper two layers empty. Right-click the controller with the wrench.

3. **炼铁。** 燃料位放煤或木炭，进料位放碎铁矿。温度升到 1,100 °C 后再等约 10 秒，检查出料格。

   **Smelt.** Put coal or charcoal in the fuel slot and crushed iron ore in the input. Once the furnace reaches 1,100 °C, allow about 10 seconds for the ingot to appear.

### 从 0.6.0 升级 / Upgrading from 0.6.0

先停服并完整备份世界，在副本上同步更新两端。世界数据版本仍为 1。未分级的旧物品按 8 级处理，已有的无取样批次沿用原流程。装有质检扩展时，先为不同等级预留多个输出格。回退请恢复原模组和整份备份。

Stop the server, back up the whole world and update both sides on a copy. The world data version stays at 1. Existing ungraded items count as grade 8. Batches already running without a sample finish under the previous rules. Leave extra output slots for separate grades if you use a quality add-on. To roll back, restore the old mods and the complete backup.

保留 PLC 源码与 ROM。先用一台停机设备检查程序和接线，再对整组操作。0.4.x 及更早的控制器存档请先读[旧世界迁移步骤](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.7.0/mi-plc/README.md#升级旧世界)。

Keep your PLC sources and ROMs. Verify the program and wiring on one stopped controller before operating a group. For controller worlds from 0.4.x or earlier, run the [offline migration checks](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.7.0/mi-plc/README.md#升级旧世界) first.

### 0.7.0 主要变化 / What’s new in 0.7.0

- **工艺研发。** 在逆向工程实验室按 T 打开路线图。精密铸造、橡胶聚合、超导线稳定化和电弧炉烟尘回收可以分别立项。先看曲线找出瓶颈，免费调整原型，再投真料验证。标准验证后可选省料或提速。旧配方仍能做出全部样品。

  **Process research.** Press T at the reverse engineering workbench to explore four independent branches. Tune casting, rubber polymerization, superconducting wire or arc furnace dust recovery. Diagnose a failed test on the graph, revise the prototype for free and spend materials on physical trials. After qualification, try saving materials or improving throughput. Existing recipes still produce every sample.

- **材料与质检。** 在物品栏按住 Shift 查看材料性能。装有配套的可选 MI-P 时，矿石品位、工具磨损和工况会影响支持质检的产线。制造等级随产品传到下一道工序。[查看工序和出料规则](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.7.0/docs/mi-p.md)。

  **Materials and inspection.** Hold Shift over an item for its engineering properties. With a compatible optional MI-P build, ore grade, tool wear and operating conditions affect inspected processes. Product grades carry over to downstream production. MI-P is separate from this download.

- **ST 编程。** 函数支持提前返回、具名实参和默认值。用 `STRING[8]` 存中文站名，借助 `#@use` 共享带依赖的函数库。离线工具可以核对整段文本、编译 ST 与 C，并为对应 CPU 链接汇编模块。

  **ST programming.** Use early returns, named arguments and defaults. Store Unicode labels in bounded strings and import reusable libraries with `#@use`. The CLI can check exact text, build ST and C programs and link matching assembly modules for C or assembly entries.

- **机房联调。** 在中控观察已配对的副机，固定一帧比较读数，确认后给最多 16 台已停机的副机各执行一次扫描。用[离线场景](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.7.0/mi-plc/examples/rack.micluster)给 64 台虚拟 PLC 接线，逐刻验证输入、输出和变量。

  **PLC commissioning.** Compare live readings from paired controllers against one pinned sample. Confirm a single scan on up to 16 stopped stations. The included offline rack connects 64 virtual PLCs and checks their inputs, outputs and variables at specified ticks.

- **衍生模组。** Core 内置 mi-api 0.8.1，修复大库存计数和跨维度预留问题。[独立示例](https://github.com/MuXue1230-owo/IndustrialContinuum/tree/v0.7.0/mi-api/examples/icebox)使用公开的 0.8.0 编译，演示冷链条件和只读 PLC 指令。

  **Add-ons.** Core includes mi-api 0.8.1 with fixes for large inventories and cross-dimension reservations. The standalone example compiles against public 0.8.0 and registers a cold-storage rule and a read-only PLC command.

### 已知限制 / Known limits

离线连线只传标量信号，不模拟物流事务或真实网络。游戏里的单步会驱动实际输出，后续机器故障不会撤销先前的输出。建议先断开危险负载。实体键鼠、异地联机和独立 Storage 模组尚未完成本轮实测。

Offline wires carry scalar signals only. Use a test world for logistics transactions and real network behavior. An in-game step can actuate machinery. A later fault will not reverse earlier outputs. Disconnect hazardous loads before testing. Physical input devices, remote multiplayer and the separate Storage mod have not been verified in this round.

## 0.6.0（2026-12-22）

**Minecraft Java 1.21.1 · NeoForge 21.1.268+ (1.21.1) · Java 21**

客户端与服务端都安装同一份 `modern-industry-neoforge-0.6.0.jar`。无需其他前置模组。Patchouli 提供游戏内教程，JEI 或 EMI 可查配方。离线工具 `mi-plc-cli.jar` 请放在游戏目录外。

Install `modern-industry-neoforge-0.6.0.jar` on both client and server. No other mods are required. Patchouli adds in-game guides. JEI or EMI can show recipes. Keep the optional `mi-plc-cli.jar` outside the game directory.

[中文玩家手册](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.6.0/docs/manual.md) · [English player manual](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.6.0/docs/manual.en.md) · [PLC 接线与编程](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.6.0/docs/plc.md) · [PLC examples](https://github.com/MuXue1230-owo/IndustrialContinuum/tree/v0.6.0/mi-plc/examples)

### 首次游玩 / Getting started

先用手摇破碎台和砖砌熔炉把一份粗铁炼成铁锭。开局不用接电、编程或做研发。

Your first goal is one iron ingot from raw iron. You can do this without power, programming or research.

1. **破碎。** 木棍放上排中央，燧石放正中，两侧和底排放圆石。手摇破碎台上方留空。手持粗铁右击放入，空手再右击 8 下，捡起碎铁矿。

   **Crush.** Put a stick at the top center of the crafting grid, flint in the middle and cobblestone on either side and across the bottom. Leave room above the Hand Crusher. Right-click with raw iron, then right-click 8 times with an empty hand. Pick up the crushed ore.

2. **成型。** 先用原版熔炉烧 4 个铁锭做扳手。用熔炉和 7 块红砖块做控制器，再用 24 块红砖块搭 3×3×3 炉体。底层铺满，控制器放在正面中央，中层和顶层中心留空。用扳手右击控制器。

   **Build.** Smelt 4 iron ingots for a wrench. Craft a Brick Furnace controller with a furnace and 7 brick blocks. Build a 3×3×3 shell with 24 more brick blocks. Fill the base, center the controller on the front face and leave the middle of both upper layers open. Right-click the controller with the wrench.

3. **炼铁。** 燃料格放煤或木炭，原料格放碎铁矿。升到 1100 °C 后等约 10 秒，检查出料格。

   **Smelt.** Put coal or charcoal in the fuel slot and crushed iron ore in the input. Once the furnace reaches 1,100 °C, look for an ingot in the output after about 10 seconds.

### 从 0.5.0 升级 / Upgrading from 0.5.0

- **先停服或退出游戏，完整备份世界，在副本上升级。** 0.5.0 世界无需批量迁移。两端一起换包，勿留两份 MI。回退时恢复旧模组和完整备份。0.4.x 及更早版本的旧控制器请先按[离线迁移指南](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.6.0/mi-plc/README.md#升级旧世界)检查。

  **Stop the server or exit the game, back up the entire world and upgrade a copy first.** Worlds on 0.5.0 need no bulk conversion. Replace the old MI file on both ends. Restore the old mods and full backup to roll back. For controllers from 0.4.x or earlier, follow the [offline migration steps](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.6.0/mi-plc/README.md#升级旧世界).

- **首次远程刷写前，分别备份副机源码和 ROM。** 刷写会替换主片程序和源码附件，仅传编译后的镜像。副机保留本地绑定，写入后停机。先核对绑定、单步检查输出，再启动。

  **Save each station’s source and ROM before its first remote flash.** Flashing replaces the main program and its source attachment. Only the compiled image travels. Local bindings stay in place. The station stays stopped after a write. Check bindings and single-step the outputs before starting it.

### 0.6.0 主要变化 / What’s new in 0.6.0

- **PLC 机房。** 一台工厂中控可配对 64 台副机，分 8 组，每批最多 16 台。先手动试刷一台，再按需授权指定程序刷写或启停。基础数据线就能读状态和收回执。

  **PLC rooms.** Pair up to 64 stations with one Factory Controller, organize them into 8 groups and select up to 16 per batch. Try one manually before granting a specific program permission to flash or start and stop stations. A basic data cable supports status and receipts.

- **有线与无线网络。** 用基础网卡立项，调整流控和缓存，先解决出口拥塞，再应对无线衰落。基础链路每刻 1 KiB。研发解锁高速网卡、网口、交换机、光纤骨干和无线网桥。有线最高每刻 8 KiB，无线最高 4 KiB。共享链路会分摊带宽。

  **Wired and radio networks.** Take a basic network card to the lab. Tune flow control and buffering to handle congestion, then reuse the prototype to tackle radio fading. Upgrade the 1 KiB/tick path with faster cards, ports, switches, fiber and bridges. Wired links reach 8 KiB/tick and radio reaches 4. Transfers share busy links.

- **SPI 与自制 BIOS。** 中控 X0、X1 可装网卡、模拟量卡或键鼠卡。自制 BIOS 能在主程序启动前交换数据、读取启动介质、采样红石、输出脉冲并保留指定 SRAM 交给主程序。[双机冷启动示例](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.6.0/mi-plc/examples/boot-link.c) 演示断线时停机等待。

  **SPI and custom BIOS.** Fit network, ADC/PWM or keyboard and mouse cards in X0 and X1. Before MAIN starts, firmware can exchange packets, inspect ROMs, sample redstone, send pulses and pass a selected region of SRAM to the program. The [two-board boot example](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.6.0/mi-plc/examples/boot-link.c) shows how to hold on a lost link.

- **点阵屏输入。** 原厂 BIOS 不处理键鼠。先为 B 槽烧录[输入服务](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.6.0/mi-plc/examples/boot-input.c)，再从屏幕接入。按 **Ctrl+Alt+Z** 释放。切出窗口也会释放。服务器和固件能收到输入，请勿键入真实密码。

  **Display input.** The stock BIOS has no keyboard or mouse driver. Flash the [input service](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.6.0/mi-plc/examples/boot-input.c) to B, then connect from the display. Press **Ctrl+Alt+Z** or switch windows to release. The server and firmware receive input. Never type real passwords.

- **执行与检修。** 两种架构都会加速重复执行的指令块，减少扫描和存档时的复制。模拟 CPU 的周期预算保持不变。汽轮机检修示例会等停机后再换件，已烧录的旧程序需自行更新。

  **Execution and servicing.** Both CPU families accelerate frequently executed code and reduce copying during scans and saves. Simulated cycle budgets are unchanged. The turbine service example now waits for a stopped turbine before replacing parts. Update existing copies of the example yourself.

### 已知限制 / Known limits

- 断电、断线、换片、解除配对或重载世界会中断未完成的刷写。已写完的机器不会随整批取消而回滚。重连后请先看回执。

  Power loss, disconnection, a ROM swap, unpairing or reloading interrupts pending writes. Cancelling a batch does not undo completed writes. Check receipts before retrying.

- 系统可能先接管快捷键，可用屏幕上的组合键按钮。键鼠路径做过模拟输入检查，尚未实测实体键鼠和异地多人联机。高负载加速测试中曾出现扫描超时，建议先用一组副机试车。

  The OS may intercept shortcuts. Use the on-screen buttons to send them to the controller. Input checks used simulated events. Physical keyboard and mouse operation and multiplayer across separate sites remain unverified. Some accelerated load tests hit scan timeouts. Start with a small group of stations.

## 0.5.0（2026-12-20）

**Minecraft Java 1.21.1 · NeoForge 21.1.268+ (1.21.1) · Java 21**

客户端和服务端安装同一版 MI，无需其他前置模组。Patchouli 提供游戏内教程，JEI 或 EMI 可查配方，均为可选。

Install the same MI version on the client and server. No other mods are required. Patchouli adds in-game guides. JEI or EMI can show recipes.

[中文玩家手册](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/main/docs/manual.md) · [English player manual](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/main/docs/manual.en.md) · [砖砌熔炉](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/main/docs/manual-reference.md#砖砌熔炉) · [Brick Furnace](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/main/docs/manual-reference.en.md#brick-furnace)

### 首次游玩 / Getting Started

**第一条产线从粗铁开始。用手摇破碎台把粗铁磨成碎铁矿，再用砖砌熔炉炼出一锭铁。**

**Your first line turns raw iron into an ingot with a Hand Crusher and a Brick Furnace.**

1. **手摇出碎铁矿。** 工作台上排正中放木棍，中排放圆石、燧石、圆石，下排铺满圆石。放下手摇破碎台，顶上留空。手持 1 份粗铁右击放入，再空手右击 **8 下**，捡起顶部弹出的碎铁矿。第 2 份是额外收获。

   **Crush one raw iron.** Put a stick at the top center of a crafting table, flint in the middle, cobblestone on both sides of the flint and three more across the bottom. Place the Hand Crusher with space above it. Right-click with one raw iron, then right-click **8 times** with an empty hand. Pick up the Crushed Iron Ore. A second piece is a bonus.

2. **搭砖砌熔炉。** 先用原版熔炉烧 4 个铁锭做扳手。用 7 块红砖块和 1 座原版熔炉合成控制器，另备 24 块红砖块搭 3×3×3 炉体。底层铺满，中层正面中央放控制器，中层和顶层的中心留空。用扳手右击控制器成型。

   **Build the Brick Furnace.** Smelt 4 iron ingots in a vanilla furnace for an MI Wrench. Craft the controller with 7 brick blocks and a vanilla furnace. Use 24 more brick blocks for a 3×3×3 shell. Fill the base, put the controller in the middle of the front face and leave the center of the two upper layers empty. Right-click the controller with the wrench.

3. **烧出铁锭。** 燃料格放煤或木炭，原料格放 1 份碎铁矿。升到 **1100 °C** 后约 10 秒，检查出料格。拿到 1 个铁锭就成功了。下一炉选青铜配方，一起放入 3 份碎铜矿和 1 份破碎锡矿，试着炼出 4 个青铜锭。

   **Smelt the ore.** Put coal or charcoal in the fuel slot and one Crushed Iron Ore in the input. Once the furnace reaches **1,100 °C**, look for one iron ingot in the output after about 10 seconds. Next, select bronze and feed 3 Crushed Copper Ore and 1 Crushed Tin Ore together for 4 bronze ingots.

开局不用 PLC、自制 BIOS 或逆向研发。以后想让机器联动，再学 PLC 和 BIOS。量产部分高级部件才需要研发资料，做实验也能手动操作。

You can start without a PLC, custom BIOS or research. Explore programming later to automate the line. Certain advanced parts need research dossiers for production. You can run the experiments by hand.

### 从 0.4.0 升级 / Upgrading from 0.4.0

**第一次用 0.5.0 打开旧世界前，退出游戏或停服，完整备份世界。** 保留原存档和备份，另做一份工作副本。

**Before opening an old world in 0.5.0, quit the game or stop the server and back up the entire world.** Keep the original and backup intact. Work on a separate copy.

- 有旧 PLC 或基础控制器时，对副本运行 [离线工具](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/main/mi-plc/README.md#升级旧世界) 的 `world-check`。需要转换时，用 `migrate` 写入新目录。逐项处理报告里的 `REVIEW`，补齐缺少的库并检查 ROM 容量。

  For legacy PLCs or basic controllers, run `world-check` on the copy with the [offline tool](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/main/mi-plc/README.md#升级旧世界). If conversion is needed, use `migrate` with a new output folder. Resolve each `REVIEW` entry, supply missing libraries and check ROM capacity.

- 只打开迁移后的新副本。机箱会保持停机，基础控制器需重新编译。旧任务从头开始，开机前核对绑定、单位、安全输出、库存和订单。**回退要恢复旧版模组和完整备份，切勿用旧版打开已升级的世界。**

  Open only the migrated copy. Converted PLCs stay stopped. Recompile basic controllers. Old tasks start over, so check bindings, units, safe outputs, stock and orders before restarting. **To roll back, restore the old mods and the full backup. Never open an upgraded save in the old version.**

### 0.5.0 主要变化 / What’s new in 0.5.0

- **三本游戏内教程。** 安装 Patchouli 后，首次进世界会收到《现代工业入门手册》。书加木棍可补做，书加燧石做《现代工业工程师手册》，书加红石粉做《现代工业 PLC 设计手册》。

  **Three in-game guides.** With Patchouli, you receive the Starter Guide on first join. Craft another with a book and a stick. Pair a book with flint for the Engineer’s Manual or redstone dust for the PLC Design Manual.

- **矿井和维护。** 采掘机遇水停机。给水泵授权并接好储罐，等水排干后再启动采掘机。给维护口送入备件，设备会在满足停机、温度或转速要求后换件。

  **Mining and maintenance.** A flooded rig stops. Authorize a pump, connect a tank and interlock the rig so it restarts after drainage. Supply maintenance ports with spares for use when shutdown, temperature or speed requirements are met.

- **逆向研发。** 用 1 颗下界之星和 1 件完整样品立项。比较探针曲线，找出电芯压降、IGBT 时序、主轴干涉或处理器阻塞。虚拟试验不扣料，实体打样无论成败都消耗整批材料。通过后拿到可复用的量产资料，成品由产线制造。处理器 III 级沿用 II 级原型追加压力测试。

  **Reverse engineering.** Start with one Nether Star and one intact sample. Compare probe traces to diagnose voltage sag, IGBT timing, tool collisions or processor stalls. Virtual trials are free. Physical trials consume the whole batch even on failure. A pass gives you a reusable dossier. Make the part on the production line. Stress-test the tier II processor prototype to unlock tier III.

- **编程与调试。** 五款 CPU 支持各自的 RISC 或 CISC 固件。可写梯形图、功能块图、顺序功能图、结构化文本、MI C 或两种汇编。通过 `miplcstd.h`、本地头文件和服务器数据包共用代码。请把源码和 `.mirm` 固件分开保存。按 F8 可定位到源码或头文件里的故障。工厂中控的 B 槽可装自制 BIOS。

  **Programming and debugging.** Five CPUs run architecture-specific RISC or CISC firmware. Choose ladder logic, function blocks, SFC, Structured Text, MI C or either assembly language. Use `miplcstd.h`, local headers or server data packs. Keep editable source separate from `.mirm` firmware. Press F8 to locate a fault in source or a header. The factory controller accepts custom BIOS firmware in slot B.

- **复用布局。** 测绘图、配置复制器和 Create 原理图可转移布局或设置。施工机要消耗实际方块。库存、流体、电量、磨损和程序片留在原机。

  **Reusing layouts.** Survey a line and supply real blocks to the Factory Builder. Configuration copies and Create schematics leave stock, fluids, energy, wear and programmed chips behind.

- **衍生模组。** [mi-api 0.8.0](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/main/CHANGELOG-api.md) 增加维护口、PLC 调用回执、诊断和扩展卡寄存器。

  **Add-ons.** [mi-api 0.8.0](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/main/CHANGELOG-api.md) adds maintenance ports, PLC command receipts, diagnostics and expansion card registers.

### 已知限制 / Known limitations

- **Windows 路径。** 如果 Java 把中文显示成 `?`，将工具 JAR 放在纯英文路径下。在世界副本目录打开终端，用 `.` 作输入，用 `../Factory-050` 这样的新目录作输出。

  **Windows paths.** If Java turns characters into `?`, keep the tool JAR on an ASCII path. Open a terminal in the world copy, use `.` as input and choose a new sibling folder such as `../Factory-050` for output.

- **处理器速度。** RISC 和 CISC 都未达到 IC-6 在原 12 项负载上的扫描次数目标。CISC 指令区平均更小。换 CPU 前请在目标型号上复测周期预算、栈峰值和输出，尤其是 II 级机箱。

  **CPU speed.** Neither RISC nor CISC met the IC-6 scan-count target on the original 12 workloads. CISC code is smaller on average. Recheck the cycle budget, peak stack use and outputs on the target CPU, especially on tier II.

- **屏幕与程序共用内存。** 640 × 360 单色屏占用 28,800 字节 SRAM，栈越界写入这段内存会改变画面。关闭显示可释放这部分空间。

  **Shared display memory.** The 640 × 360 monochrome display uses 28,800 bytes of SRAM. A stack overwrite can change the picture. Switch the display off to reclaim the memory.

[PLC 示例 / PLC examples](https://github.com/MuXue1230-owo/IndustrialContinuum/tree/main/mi-plc/examples) · [联动版本 / Compatibility](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/main/docs/compat.md) · [问题反馈 / Report an issue](https://github.com/MuXue1230-owo/IndustrialContinuum/issues)

### 下载与验证 / Downloads and verification

只把 `modern-industry-neoforge-0.5.0.jar` 放进 `mods`。需要离线编译或迁移世界时，另从 [GitHub Release](https://github.com/MuXue1230-owo/IndustrialContinuum/releases/tag/v0.5.0) 下载 `mi-plc-cli.jar`，放在游戏目录外。两个 JAR 和 `SHA256SUMS` 均有 GitHub Actions 构建来源证明。[在 PowerShell 中核对工作流和提交](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.5.0/README.md#下载与验证)。

Install only `modern-industry-neoforge-0.5.0.jar` in `mods`. The separate `mi-plc-cli.jar` on GitHub is for offline compilation and world migration. Keep it outside the game folder. The release workflow attests both JARs and `SHA256SUMS`. To verify a download with the [GitHub CLI](https://cli.github.com/manual/gh_attestation_verify), run these commands in a Bash shell. Substitute the tool or manifest filename to check either of those downloads.

```bash
repo=MuXue1230-owo/ModernIndustry
sha=$(gh api "repos/$repo/git/ref/tags/v0.5.0" --jq '.object.sha') &&
  test "${#sha}" -eq 64 &&
  gh attestation verify modern-industry-neoforge-0.5.0.jar --repo "$repo" \
    --signer-workflow "$repo/.github/workflows/release.yml" --source-ref refs/heads/main \
    --source-digest "$sha" --signer-digest "$sha" --deny-self-hosted-runners
```

## 0.4.0（2026-12-17）

Minecraft 1.21.1，NeoForge 21.1.268 及以上。`mi-api` 仍是 0.6.0（可从 0.3.x 直接升级）。全面补齐 1.21.1 NeoForge 科技生态兼容、产物统一、防搬动保护与兼容自动化测试。

Minecraft 1.21.1, NeoForge 21.1.268 or newer. `mi-api` remains at 0.6.0 (direct upgrade from 0.3.x). Full 1.21.1 NeoForge tech-pack compatibility, data-driven output unification, multiblock relocation protection, and automated compat verification.

### 配方查看器与整合包工具 / Recipe viewers and pack tools

- **原生 EMI 插件**：新增独立 [`MiEmiPlugin`](mi-neoforge/src/main/java/io/github/muxue1230/mi/neoforge/compat/emi/MiEmiPlugin.java)，完整支持全部工艺分类、3D 多方块结构、工作站绑定、界面排除区域与统一物品隐藏；与 JEI 共装时自动去重。 / **Native EMI plugin**: standalone EMI integration with all process categories, 3D multiblock structures, workstation links, exclusion areas and unified item hiding; deduplicates cleanly alongside JEI.
- **KubeJS 2101 原生结构定义**：通过 `kubejs.plugins.txt` 注册 `mi:process` 类型化 `ProcessRecipeSchema`，提供完整字段提示与 Codec 值域校验。 / **KubeJS 2101 recipe schema**: typed `mi:process` recipe schema with field hints and codec validation.
- **数据驱动产物统一**：`data/mi/compat/unification.json` 支持整合包覆写与 `/reload` 双端同步，覆盖 10 种重名金属锭（锌、黄铜、钢、铅、锡、青铜、铝、镍、铂、钨），并支持 Create、Mekanism、Immersive Engineering、Create: Metallurgy、Oritech、All The Ores 与 FTB Materials 候选，附 34 条互斥 1:1 旧锭工作台转换配方与 Almost Unified 推荐配置（`docs/examples/almostunified-unify.json`）。 / **Data-driven output unification**: reloadable and synced `unification.json` covering 10 overlapping ingots (zinc, brass, steel, lead, tin, bronze, aluminum, nickel, platinum, tungsten) across Create, Mekanism, IE, Create: Metallurgy, Oritech, All The Ores and FTB Materials, plus 34 mutually-exclusive 1:1 conversion recipes and an Almost Unified example config.

### 模组互通与防搬动 / Mod interoperability and relocation protection

- **Refined Storage 2 只读库存**：传感器与 PLC 可经 `InventoryApi` 读取整座 RS2 存储网络库存（与 AE2 对称，仓储深度对接仍归 MI: Storage）。 / **Refined Storage 2 read-only inventory**: sensors and PLCs can read RS2 network contents via `InventoryApi` (parallel to AE2).
- **Mekanism 公开 API 与流体状态过滤**：彻底移除 `mekanism.common` 内部引用改用纯公开 `mekanism:chemical_handler` 能力，化学品对照表数据化（`data/mi/compat/mekanism_chemicals.json`）；仅放行默认温压纯度流体，防止经化学品管道绕过热力学/提纯工序。 / **Mekanism public API & fluid-state filter**: uses public `mekanism:chemical_handler` with data-driven `mekanism_chemicals.json`; non-default temperature/pressure/purity fluids are hidden from Mekanism to prevent thermal/purity bypasses.
- **五大油气衍生模组（C2）**：`ProcessRecipe.FluidInput` 支持 `fluid_tag`（JEI/EMI 多流体轮播），补齐 14 个标准 `c:` 油气流体标签与 19 条标签化石化配方，双向互通 **Immersive Petroleum**、**Create: Diesel Generators**、**Create: TFMG**、**PneumaticCraft: Repressurized** 与 **Create: Liquid Fuel**（条件内置数据包）。 / **Five petroleum & gas add-ons (C2)**: `fluid_tag` recipe support, 14 `c:` petroleum fluid tags and bidirectional interop for Immersive Petroleum, Create: Diesel Generators, Create: TFMG, PneumaticCraft: Repressurized and Create: Liquid Fuel.
- **非油气科技与冶金（C2）**：新增 **Create: Metallurgy**（160 mB 含冒口损耗铸造 ↔ 90 mB 连铸精确防套利互通、`c:coal_coke` / `slag`）、**Ender IO**（8 种矿物 SAG 磨粉、基础合金炉、石英砂、电容库 FE 与储罐组件保留）、**Industrial Foregoing**（单向 `c:plastics`/`c:rubbers` 与 `c:biofuel` 燃气轮机/锅炉）及 **Oritech** 材料/化工互通；补齐 25 个通用工业 `c:` 物品/流体标签（含 `c:coal_coke`、`c:plastics`、`c:rubbers`、`c:sulfuric_acid`、`c:steam`、`c:molten_*` 等）。 / **Non-oil tech & metallurgy (C2)**: Create: Metallurgy (160 mB casting ↔ 90 mB rolling line arbitrage-free interop), Ender IO (SAG milling, basic alloys, quartz sand), Industrial Foregoing (one-way `c:plastics` & `c:biofuel`) and Oritech material/chemical interop, backed by 25 common industrial `c:` tags.
- **多方块防搬动保护**：113 个 `#mi:multiblock_members` 同步加入 `PushReaction.BLOCK`、`#create:non_movable`、`#c:relocation_not_supported`（AE2 空间塔与 Mekanism 纸箱）、`#carryon:block_blacklist`（Carry On 2.2.6）与 `#buildinggadgets2:deny`（Building Gadgets 2）。 / **Multiblock relocation protection**: all 113 `#mi:multiblock_members` are protected against vanilla pistons, Create contraptions, AE2 Spatial IO, Mekanism Cardboard Box, Carry On and Building Gadgets 2.
- **C3 通用接口实测**：完成 Powah、Flux Networks、Create C&A、Create: New Age、Mekanism Generators、Extreme Reactors 2、NuclearCraft: Neoteric、Pipez（实测完整保留 450 °C / 10 bar / 电子级三项流体组件）、LaserIO、Integrated Dynamics/Tunnels、XNet、Modular Routers、Super Factory Manager、Functional Storage 与 Sophisticated Storage 的端到端 GameTest 实测（详见 [docs/compat.md](docs/compat.md)）。 / **C3 ecosystem verification**: end-to-end GameTests across FE mods, nuclear/steam generators, 6 logistics pipe mods (verifying Pipez preserves temperature/pressure/purity `DataComponent`s) and high-capacity storage read-only counting.

### 稳定性与工程质量 / Stability and engineering

- **适配器异常隔离与版本收紧**：`MiCompat` 区分 `C0–C3` 等级并包裹 `LinkageError` / `RuntimeException` 隔离；`CreateCompat` 方块注册与配置开关脱钩防止双端注册表不一致；移除空壳 `ae2_balanced`；修复 `native_sulfur_ore` 粉碎产物掉落与 3 处跨模组线性规划套利循环。 / **Adapter isolation & stability**: `MiCompat` isolates adapter failures with `C0–C3` levels, decouples `CreateCompat` block registration from config toggles, drops empty `ae2_balanced`, fixes `native_sulfur_ore` crushed output and closes 3 cross-mod arbitrage loops verified by linear programming.

## 0.3.1（2026-12-15）

Minecraft 1.21.1，NeoForge 21.1.268 及以上。`mi-api` 不变，仍是 0.6.0。只换外观、声音和说明文字，玩法、配方和存档都不变。

Minecraft 1.21.1, NeoForge 21.1.268 or newer. `mi-api` is unchanged at 0.6.0. Only looks, sounds and text change; gameplay, recipes and saves are the same.

### 外观 / Looks

- **手绘物品贴图**：119 个中间产物（矿物、精矿、冶金中间品、化工品、零件、芯片）换掉程序生成的色块，逐个手绘。 / **Hand-drawn item textures**: 119 intermediate products (minerals, concentrates, metallurgical intermediates, chemicals, parts, chips) replace the generated colour blobs, each drawn by hand.
- **控制器正面**：55 台设施的控制器各画自己的工艺画面，不再共用一块曲线屏模板；运行时有动画。 / **Controller faces**: each of the 55 facility controllers shows its own process instead of one shared chart template, animated while running.
- **矿石和材料形态**：14 种矿石按各自晶形画矿簇（品位越高矿簇越多），锭、板、棒、线、管、齿轮、粉、颗粒、废料 9 个形态模板重画。 / **Ores and material forms**: 14 ores have clusters drawn after their own crystal habit (more clusters at higher grades), and the 9 form templates (ingot, plate, rod, wire, pipe, gear, dust, granule, scrap) are redrawn.
- **传感器和断路器**：14 种传感器正面各有自己的图标，10 种断路器面板画了操作手柄、分合闸标记和交直流符号。 / **Sensors and breakers**: the 14 sensor faces each get their own icon, and the 10 breaker panels show the lever, on and off marks and an AC or DC symbol.

### 声音 / Sounds

- **19 个自制音效**：设施运行、电动机、鼓风机、水泵、断路器分合闸、手摇破碎等有了自己的声音，带字幕。 / **19 original sounds**: running facilities, electric motors, air blowers, pumps, breakers opening and closing, the hand crusher and more now have their own sounds, with subtitles.

### 说明 / Guides

- **手册**：55 座设施的简介和新手路线重新手写，修掉原始 ID 外漏。 / **Manual**: the 55 facility introductions and the beginner route are rewritten by hand, and raw IDs no longer leak into the text.
- **Ponder 搭建场景**：54 座设施的搭建演示各加一句它是做什么的；端口说明里的热量端口不再显示成英文 `heat`。 / **Ponder build scenes**: each of the 54 facility build scenes gains a line on what the facility does; heat ports in the port summary no longer show as raw `heat`.
- **物品说明**：117 个中间物品的提示框里，名称下面多了一两行灰字，说明它从哪来、拿去干什么。 / **Item notes**: 117 intermediate items show a line or two under their name saying where they come from and what they are for.

## 0.3.0（2026-12-14）

Minecraft 1.21.1，NeoForge 21.1.268 及以上。`mi-api` 升到 0.6.0（只有新增，0.5.0 的代码可以直接升级）。**0.2.0 装上就启动崩溃，请直接换成这个版本。**

Minecraft 1.21.1, NeoForge 21.1.268 or newer. `mi-api` goes to 0.6.0 (additions only; code written against 0.5.0 upgrades as is). **0.2.0 crashes on startup; please replace it with this version.**

### 修复 / Fixes

- **0.2.0 发布包启动即崩**（issue #4）：发布 jar 里没有游戏测试的夹具类，模组入口却直接调用它，装进普通的客户端或服务器在加载模组时就 `NoClassDefFoundError`。现在只在开发环境按名字调用；CI 新增两道检查，用打出来的 jar 真的启动一次服务器。 / **0.2.0 release jar crashed on startup** (issue #4): the mod entry point called a game test fixture class that is not in the release jar, so any normal client or server failed with `NoClassDefFoundError` while loading mods. It is now only looked up by name in development; CI gained two checks and starts a real server from the built jar.

- **铅锭、不合格合金锭图标**：原来画成一团圆块，改成和其他金属锭一样的锭形。 / **Lead ingot and off-spec alloy icons**: drawn as round lumps before, now the same ingot shape as every other metal ingot.

### 设施与工艺 / Facilities and processes

- **蒸汽时代的动力**：新增小型蒸汽机（3×2×3，低压或高压蒸汽 → 120 rpm、最大 20 kW 轴功，乏汽冷凝回水）、水车（单方块，垂直于轮轴的四面里每一面有顺着轮子切线流过的流水算 500 W，最多 2 kW，转向跟着水流；静水和顺着轮轴流的水不算）、大水车（3×3，轮周 8 格每格 750 W，最多 6 kW，轮周里有实心方块就卡住）和蒸汽锤（低压蒸汽把锭锻成板，不用电）。汽轮机组成型之前就能带直流发电机和颚式破碎机。 / **Steam-age power**: new small steam engine (3×2×3, low or high pressure steam → 120 rpm, up to 20 kW of shaft power, exhaust condenses back to water), water wheel (single block; each of the four faces around the axle whose flowing water runs along the wheel's rim adds 500 W, up to 2 kW, and the wheel turns with the flow; still water and water flowing along the axle do not count), large water wheel (3×3, 750 W per rim cell over 8 cells, up to 6 kW; a solid block in the rim jams it) and steam hammer (forges ingots into plates with low pressure steam, no electricity). DC generators and jaw crushers can run before the turbine set is built.
- **环境工程补齐**：水体污染轻度起区块里的水变浑（只改颜色）；尾矿库有了库容（4096 件，满了停收，沉淀固结每分钟腾出 12 件）；烟囱、排污口、环境监测仪有了界面。**已有存档**：尾矿库从 0 开始计库容。 / **Environmental engineering filled in**: water turns murky in chunks with mild or worse water pollution (colour only); tailings ponds have a capacity (4096 items, stop when full, settling frees 12 per minute); chimneys, outfalls and environment monitors have screens. **Existing worlds**: tailings ponds start counting from empty.
- **合金按配比投料**（主规格 2.5）：黄铜、青铜不再有固定配方。电弧炉没有别的配方可做时，按进料口里铜、锌、锡锭（或粉）的存量比例一炉取 9 件，按实际成分判定合金（黄铜铜 60–70%、青铜铜 85–92%）；偏离所有区间出带成分的不合格合金锭，只能和缺的金属一起回炉。**已有存档**：电弧炉里放着 6 铜 + 3 锌、8 铜 + 1 锡照旧出黄铜、青铜，其他比例会出不合格合金锭。 / **Alloys by charge ratio** (spec 2.5): brass and bronze no longer have fixed recipes. When the electric arc furnace has nothing else to run, it takes 9 items per heat from the copper, zinc and tin ingots (or dusts) in its input ports in proportion to their stock, and judges the alloy by the actual composition (brass 60–70% copper, bronze 85–92% copper); a ratio outside every range gives off-spec alloy ingots that carry their composition and can only be remelted with the missing metal. **Existing worlds**: 6 copper + 3 zinc and 8 copper + 1 tin still make brass and bronze; other ratios now give off-spec alloy.
- **流体纯度与精馏**（主规格 5.2）：流体带着纯度在管网里走，配方的流体原料可以限定纯度范围。三氯氢硅要先在石化装置的蒸馏塔里精馏到电子级（5 层以上塔节，1000 → 900 mB），才能进多晶硅反应；料不够纯时设施报「纯度不足」。**已有存档**：储罐、管道里现有的三氯氢硅都按工业级算，要过一遍蒸馏塔。 / **Fluid purity and rectification** (spec 5.2): fluids carry their purity through pipe networks, and recipes can restrict the purity of a fluid input. Trichlorosilane must be rectified to electronic grade in the petrochemical plant's distillation tower (5+ sections, 1000 → 900 mB) before it can make polysilicon; facilities report "purity too low" when it isn't. **Existing worlds**: trichlorosilane already in tanks and pipes counts as industrial grade and needs one pass through the tower.
- **退火、淬火、回火**（主规格 2.6）：热处理炉除了原来的清水淬火 + 回火（硬度等级 +2，寿命 ×1.5），还能用盐水急冷不回火（+3，偏脆，寿命 ×1.25，更快）和埋沙退火（−1，寿命 ×0.8，消除前一次热处理）；投什么料就做哪一种。件的悬停提示写着热处理状态、硬度等级和寿命倍数。已经淬火回火过的件不受影响。 / **Annealing, quenching and tempering** (spec 2.6): besides the water quench and temper (hardness grade +2, life ×1.5), the heat treatment furnace can brine-quench without tempering (+3, brittle, life ×1.25, faster) or anneal parts packed in sand (−1, life ×0.8, undoing an earlier treatment); what you feed picks the treatment. Part tooltips show the treatment, hardness grade and life multiplier. Parts already quenched and tempered are unchanged.
- **客户端配置**（主规格 8.5）：新的 `config/mi-client.toml`，温度可显示成 °C 或 K、压力可显示成 bar 或 kPa（界面、悬停提示、JEI、Jade 都跟着换），渲染细节分完整 / 精简 / 最简三档，水体变色可以关。 / **Client config** (spec 8.5): a new `config/mi-client.toml` with °C or K and bar or kPa display units (screens, tooltips, JEI and Jade), three render detail levels and a switch for water tinting.
- **PLC 单步和强制变量**（主规格 8.2）：PLC 停机时可以单步扫描，强制栏输入「名字=值」强制变量、数组元素或设备点，强制期间程序读写的都是强制值，界面标「强制」，随方块存盘。 / **PLC single step and forced variables** (spec 8.2): a stopped PLC can run one scan at a time, and the force field takes `name=value` to force a variable, array element or device point; while forced the program reads and writes only the forced value, the screen marks it, and forces are saved with the block.
- **桶里的流体带着状态**：从端口灌出来的现代工业流体桶（以及其他模组按 NeoForge 流体能力接的容器）记着温度、压力、纯度，倒回端口时原样带回；鼠标悬停能看到。只有偏离常态时才记，普通的流体照样能和别的模组里的同种流体合并。 / **Bucketed fluids keep their state**: Modern Industry fluid buckets filled from ports (and other mods' containers that use NeoForge fluid capabilities) remember temperature, pressure and purity and bring them back when emptied into a port; the tooltip shows them. Only values that differ from normal are recorded, so ordinary fluids still merge with the same fluid from other mods.

### 外观与动画 / Looks and animation

- **会动的机器**：水车、大水车、飞轮、电动机、创造马达 / 发电机、鼓风机、水泵、海水泵、齿轮箱（输入、输出轴各按自己的转速）、气体压缩机（曲轴 + 十字头）、直流发电机、手摇破碎机（每摇一下转一圈）改成实体模型，运转时转动部件跟着实际转速动。蒸汽锤的锤头在控制器后面那格慢提快落，蒸汽机结构背面多了一个大飞轮。车床、铣床、钻床、砂轮机和搅拌器模块改成机床本体模型，所在结构运行时卡盘、铣刀、钻头、砂轮、桨叶转。客户端配置里渲染细节选「最简」时都不动。 / **Moving machines**: the water wheel, large water wheel, flywheel, electric motor, creative motor / generator, air blower, water and seawater pumps, gearbox (input and output shafts at their own speeds), gas compressor (crankshaft and crosshead), DC generator and hand crusher (one turn per crank) are now real models whose moving parts follow the actual speed. The steam hammer's ram lifts slowly and drops fast in the cell behind the controller, and the steam engine has a large flywheel on its back face. The lathe, milling machine, drill press, grinder and agitator modules are now machine tool models whose chuck, cutter, drill, wheels or paddles turn while their structure runs. Nothing moves at the "minimal" render detail level.
- **汽轮机转子和观察窗**：汽轮机、燃气轮机的转子级改成一圈固定静叶加会转的转轴和动叶，机组运行时转（转轴在成型时自动对齐机组方向）。汽轮机叶片级两侧和顶上、机加工中心的侧墙和顶、反应釜模块旁边的外壳位置都可以换成工业玻璃当观察窗，看得见里面在转的转子、机床和桨叶；不换照样成型。 / **Turbine rotors and viewing windows**: steam and gas turbine rotor stages are now a ring of fixed stator vanes around a turning shaft and blade row that spins while the train runs (the shaft lines up with the train when it forms). The casing cells beside and above a steam turbine stage, the side walls and roof of the machining center and the casing next to the chemical reactor's module slots can now be industrial glass, so you can watch the rotors, machine tools and paddles at work; plain casing still forms.
- **水车、飞轮重做**：水车是木制桨叶轮，飞轮是带轴承座的钢盘（存的能越多转得越快），都可以按轴向放。 / **Water wheel and flywheel reworked**: the water wheel is a wooden paddle wheel and the flywheel a steel disc on bearing pedestals (spinning faster the more energy it stores); both can be placed along any axis.

### 多方块框架与 API / Multiblock framework and API

- **组合式与空间式结构 JSON**：结构定义里 `"kind": "composite"`（产线成员顺序，原 `mi/line/*.json` 仍可用）和 `"kind": "spatial"`（房间：控制器、墙体匹配器、体积 / 边长上限、每 tick 扫描格数、静态属性）都能用了，热轧线和洁净室改由这两种 JSON 定义。开着的门一律算漏气。 / **Composite and spatial structure JSON**: structure definitions now accept `"kind": "composite"` (line member order; `mi/line/*.json` still works) and `"kind": "spatial"` (rooms: controller, wall matcher, volume and edge limits, cells scanned per tick, static properties). The hot rolling line and the cleanroom are now defined this way. Open doors always count as leaks.
- **公开的房间框架**（`mi-api` 的 `room` 包，issue #3 P2）：衍生模组可以注册房间类型、用 `RoomScanner` 分帧泛洪、登记封闭的房间，并按格查询房间环境（洁净度、室温）。 / **Public room framework** (`room` package in `mi-api`, issue #3 P2): add-ons can register room types, flood-fill rooms over several ticks with `RoomScanner`, publish sealed rooms and query a block's room environment (cleanliness, temperature).

## 0.2.0（2026-12-13）

Minecraft 1.21.1，NeoForge 21.1.268 及以上。`mi-api` 升到 0.5.0（只有新增，0.4.0 的代码可以直接升级）。

Minecraft 1.21.1, NeoForge 21.1.268 or newer. `mi-api` goes to 0.5.0 (additions only; code written against 0.4.0 upgrades as is).

### 先看这里 / Read first

- **许可证改为 LGPL-3.0-only**：0.1.0 是「保留所有权利」，从这个版本起按 GNU 宽通用公共许可证第 3 版发布（仓库里有 LICENSE 与 COPYING 全文）。 / **License is now LGPL-3.0-only**: 0.1.0 was "All Rights Reserved"; from this version on the mod is released under the GNU Lesser General Public License v3 (full texts in LICENSE and COPYING).
- **已有存档**：可以直接升级，但有几处会变：不少控制器和芯片的配方变了；新矿床、深层矿石只在新生成的区块出现；读 600 °C 以上的普通温度传感器要换；海水泵开始长生物附着。下面各条里写了具体影响。 / **Existing worlds**: upgrade in place, but a few things change: many controller and chip recipes, new deposits and deepslate ores appear in new chunks only, plain temperature sensors reading above 600 °C need replacing, and seawater pumps start fouling. Each entry below says what it affects.

### 设施与工艺 / Facilities and processes

- **进出料口改为可选**：工艺设施的控制器自带存储（物品进、出各 9 格，流体进 2 罐、出 3 罐）。没有物品口时只能在界面里手动放取；没有流体口时流体进不来也出不去。有端口时照旧自动进出。 / **Optional item and fluid ports**: process facility controllers have internal storage (9 item slots in and out, 2 input and 3 output tanks). Without item ports items are moved by hand in the screen; without fluid ports fluids cannot get in or out. With ports everything flows automatically as before.
- **新材料与冶金**：六种新矿床（锡石、磁铁矿、赤铁矿、黄铜矿、烟煤、冰晶石）；砖砌熔炉炼锡和 T0 青铜；海水泵；热处理炉（刀具、颚板、拉拔模、轧辊淬火回火后寿命 ×1.5）；锻压机、拉拔机；废料撕碎、磁选与涡流分选回收；电弧炉烟尘回收锌；塑料热解。 / **New materials and metallurgy**: six new deposits (cassiterite, magnetite, hematite, chalcopyrite, bituminous coal, cryolite); tin and T0 bronze in the brick furnace; seawater pump; heat treatment furnace (tools, jaw plates, drawing dies and rolls last 1.5× longer once quenched and tempered); forge press and drawing bench; scrap shredding with magnetic and eddy-current separation; zinc recovery from arc furnace dust; plastic pyrolysis.
- **石化与加工**：基础石化装置加聚合段（有聚合催化剂时乙烯在厂内聚合成聚乙烯）；反应釜调制切削液，机加工中心加切削液后刀具寿命 ×2；新增碳素工具钢刀具；铜锌冶炼厂的钒钛渣钠化焙烧出五氧化二钒。 / **Petrochemicals and machining**: the basic petrochemical plant gains a polymerization stage (ethylene polymerizes to polyethylene in the plant when polymerization catalyst is supplied); cutting fluid from the chemical reactor doubles tool life in the machining center; new carbon tool steel tools; sodium roasting of vanadium-titanium slag gives vanadium pentoxide.
- **原版铁与主世界石英**：砖砌熔炉精炼生铁、转炉出熟铁，高炉粗铁产量翻倍；沙子在浮选机组磁选成石英砂，氧化铝精炼厂的高压釜用水热法长出石英，只用主世界材料也能做出比较器和各时代控制器。 / **Vanilla iron and Overworld quartz**: pig iron refining in the brick furnace, wrought iron from the converter, doubled pig iron from the blast furnace; sand becomes quartz sand by magnetic separation, and the alumina refinery autoclave grows quartz hydrothermally, so comparators and every era's controllers can be made from Overworld materials alone.
- **补齐配方**：新增 132 个配方，所有物品都有获取途径并能在 JEI 查到（连铸轧制线各工序、锭粉互转、粒、齿轮、废料重熔等）。手册改用书 + 燧石合成。 / **Recipes filled in**: 132 new recipes so every item can be obtained and looked up in JEI (rolling line steps, ingot ⇄ dust, nuggets, gears, scrap remelting and more). The manual is now crafted from a book and flint.
- **世界生成**：深层矿石变体（品位高一档、要铁镐），矿石按硬度分石镐 / 铁镐 / 钻石镐；下界硫矿床（自然硫烧二氧化硫）、末地铂族矿床（砷铂矿）。**只在新生成的区块里出现**，已有存档里已经生成的区块不变。
- **World generation**: deepslate ore variants (one grade richer, iron pickaxe), mining tiers by hardness (stone / iron / diamond); Nether sulfur deposits (native sulfur burns to sulfur dioxide) and End platinum-group deposits (sperrylite). **New chunks only**: chunks already generated in existing worlds are unchanged.
- **副产物回流**：炉渣 → 矿渣水泥 → 混凝土粉，钢渣 → 骨粉，赤泥 → 砖块，尾矿 → 沙，石英砂 → 玻璃，丙烯 → 聚丙烯 → 线，方铅精矿 → 铅锭（铅酸电池让储能站 T1 可建），镓渣 → 镓，镀锌钢板、青铜轴瓦，钢制铁轨 / 矿车 / 桶；压力、液位、流量传感器改用黄铜。 / **Byproducts back into use**: slag → slag cement → concrete powder, steel slag → bone meal, red mud → bricks, tailings → sand, quartz sand → glass, propylene → polypropylene → string, galena → lead ingots (lead-acid batteries make the battery bank buildable in T1), gallium slag → gallium, galvanized steel plate, bronze bushing, steel rails / minecarts / buckets; pressure, level and flow sensors now use brass.
- **原版材料进 Core 时代**：玄武岩 → 岩棉（高压变电站、直接还原竖炉、余热锅炉要用），下界石英 → 石英坩埚（单晶炉每根硅棒耗 1 个），钻石 → 金刚石粉 → 金刚石线锯（晶圆切片耗 1 根），金锭 → 金键合线（集成电路耗 1 根），砷铂矿 → 铂、铑、铱 → 铂铑热电偶（燃气轮机、精密铸造线要用），新设施六面顶压机：石墨 + 铁镍触媒 → 工业金刚石 → 拉拔模。**已有存档里这些控制器和芯片的配方变了。** / **Vanilla materials in the Core era**: basalt → rock wool (needed by the HV substation, direct reduction furnace and heat recovery boiler), Nether quartz → quartz crucible (1 per boule in the crystal puller), diamond → diamond dust → diamond wire saw (1 per wafer slicing batch), gold → gold bonding wire (1 per integrated circuit batch), sperrylite → platinum, rhodium, iridium → Pt-Rh thermocouple (needed by the gas turbine and precision casting line), and a new Cubic Press: graphite + Fe-Ni catalyst → industrial diamond → drawing dies. **Recipes for these controllers and chips change in existing worlds.**
- **虚构材料现实化**：远古残骸 = 黑钨矿（破碎照常出下界合金碎片，另出钨矿砂）→ 仲钨酸铵 → 氧化钨 → 氢还原钨 → 碳化钨 → 硬质合金刀具 / 拉拔模（机加工中心、拉拔机的寿命更长的替代件）；哈伯法合成氨（新气体）；下界合金 → 灭弧触头（特高压断路器、特高压变电站要用）；硅衬底氮化镓芯片 + 荧石荧光粉 → 白光 LED（遥测看板多一条出 2 块的配方）。**已有存档里这些设备的配方变了。** / **Fictional materials made real**: ancient debris = wolframite (crushing still yields netherite scrap, plus crushed wolframite) → ammonium paratungstate → tungsten oxide → hydrogen-reduced tungsten → tungsten carbide → carbide tools / drawing dies (longer-life alternatives for the machining center and drawing bench); Haber-process ammonia (new gas); netherite → arc contacts (needed by the UHV breaker and UHV substation); GaN-on-silicon chips + glowstone phosphor → white LEDs (a telemetry board recipe that makes 2). **Recipes for these devices change in existing worlds.**
- **逆向工程实验室与研究主题**：新设施（T5），三台分析模块（精密切片台、显微观察台、成分分析仪）+ 洁净度 2，下界之星 + 研究方向样件 → 带主题的技术资料。资料是配方里**不消耗**的输入（配方照常可见），可以在装配线上复印。Core 自带四个主题：高能量密度电池模块（储能站一块顶两块）、IGBT 阀组（变换站全换上损耗减半）、五轴联动主轴（机加工中心里一台顶两台铣床）、高速数据处理器（装进 PLC，每周期指令预算翻倍）。储能站和各变换站的结构现在也认新的电池模块和阀组，已有存档里成型的结构不受影响。 / **Reverse engineering lab and research topics**: new T5 facility with three analysis modules (precision sectioning stage, microscopy station, composition spectrometer) and cleanliness 2; a nether star + a research sample → a technical dossier with a topic. Dossiers are **non-consumed** recipe inputs (recipes stay visible) and can be copied on an assembly line. Core ships four topics: high-density battery modules (count as two in a battery bank), IGBT valves (a converter station built entirely from them loses half as much), the five-axis spindle (counts as two milling machines in a machining center) and the high-speed processor (fits in a PLC, doubles its instruction budget per cycle). Battery banks and converter stations also accept the new modules and valves; structures already formed in existing worlds are unaffected.
- **铅统一**：装了通用机械或沉浸工程时，MI 配方产出的铅锭换成那边的铅锭，JEI 里只显示一种铅锭；MI 配方本来就按 `c:ingots/lead` 收任何铅锭。 / **Lead unification**: with Mekanism or Immersive Engineering installed, MI recipes output their lead ingot instead and JEI shows only one; MI recipes already accept any `c:ingots/lead`.

### 能源 / Power

- **特高压与储能**：特高压导线、端口、断路器和 1 GW 特高压变电站；飞轮、超级电容；热管、加热器和热口。电不够时设施按存量按比例变慢，不再卡在缺电。 / **UHV and storage**: UHV wire, ports, breaker and the 1 GW UHV substation; flywheel and supercapacitors; heat pipes, heaters and heat ports. Facilities short of power now slow down in proportion instead of stalling.
- **电网保护**：发电机逆功率（断汽或断燃料时被电网倒拖吸电，叶片 5 倍磨损，有发电机保护则跳闸闭锁 30 秒）；低频减载（频率低于额定 97% 切 1/4 负荷，低于 95% 切一半，恢复后自动送电）。跳闸、超速和发电机保护闭锁改成阻塞，惰转复位或闭锁到时后自己恢复，不用再拆了重建；变电站过载跳闸后 PLC 可以写 `RECLOSE` 远方合闸。 / **Grid protection**: generator reverse power (a tripped turbine is motored by the grid and draws power, blades wear 5× faster, generator protection trips it for 30 seconds); under-frequency load shedding (below 97% of rated frequency a quarter of the load drops, below 95% half, restored automatically). Trips, overspeed and generator protection lockouts now block instead of faulting, so facilities recover by themselves after coast-down or lockout; after a substation overload trip a PLC can write `RECLOSE` to close it remotely.
- **铁转子与锻钢转子**：工作台做的转子改为铁转子，只能装汽轮机，通流量按铁转子占比打折（全铁减半）；锻压机做的是锻钢转子，汽轮机、燃气轮机都能用。汽轮机控制器配方改用铁转子。已有存档里已经放好的转子都算锻钢转子。 / **Iron and forged steel rotors**: the crafting-table rotor is now an iron turbine rotor, steam turbines only, with steam flow cut by the share of iron rotors (half with all iron); the forge press makes forged steel rotors for both steam and gas turbines. The steam turbine controller recipe now uses an iron rotor. Rotors already placed in existing worlds count as forged steel.
- **温差发电与 LED 灯**：新增温差发电模块（烈焰热电腿），贴在高温设施或热流体口上把废热按 6% 变成直流电；新增工业 LED 灯（白光 LED，LV 100 W，亮度 15）。 / **Thermoelectric generator and LED lamp**: new thermoelectric generator (blaze thermoelectric legs) that turns 6% of the waste heat of a hot facility or fluid port into DC power; new industrial LED lamp (white LEDs, LV 100 W, light level 15).
- **末影珍珠当频率基准**：末影频率基准做同步相量测量装置（PMU，按全世界共用的时间基准量电网绝对相角，远距离电网之间比相位）和微波中继（视距 256 格内无线连接数据网络，不透光方块会挡住）。 / **Ender pearls as frequency references**: the ender frequency reference makes the phasor measurement unit (PMU, measures a grid's absolute phase angle against a world-wide time reference so distant grids can compare phase) and the microwave relay (links data networks wirelessly within 256 blocks of line of sight; opaque blocks block it).

### 控制与物流 / Control and logistics

- **PLC 结构化文本**：`IF` / `CASE` / `FOR` / `WHILE` / `REPEAT` / `EXIT`，可以和梯形图、功能块图、顺序功能图混写；循环超出扫描预算时看门狗停机。新增 PLC 程序卡（存取、复制程序）和手持网络监视器（右键数据线缆列出整个数据网络的设备与读数）。 / **PLC Structured Text**: `IF` / `CASE` / `FOR` / `WHILE` / `REPEAT` / `EXIT`, mixed freely with ladder, function blocks and SFC; a watchdog stops the PLC when loops exceed the scan budget. New PLC program card (save, load and copy programs) and a handheld network monitor (right-click a data cable to list every device and reading on the network).
- **物流**：传送带分三档（普通 2.5、快速 5、极速 10 格/秒）；气体压缩机（压到 2–250 bar）和高压管（250 bar、400 °C）。 / **Logistics**: three conveyor tiers (2.5, 5 and 10 blocks per second); gas compressor (2–250 bar) and high-pressure pipe (250 bar, 400 °C).
- **结构化文本数组**：ST 里可以写 `名字[下标]`，每个数组 64 格（0–63），只存在 PLC 内存里；下标越界时这次扫描中止，PLC 停机报「下标越界」。 / **Structured Text arrays**: write `name[index]` in ST; each array has 64 slots (0–63) and lives in PLC memory; an out-of-range index aborts the scan and stops the PLC with "index out of range".
- **温度传感器量程**：普通温度传感器量到 600 °C，再高读数停在 600；新增高量程温度传感器（烈焰热电腿，到 1300 °C）、铂铑热电偶温度传感器（到 1800 °C）、光学高温计（望远镜，只读设施炉温，到 1300 °C，只用主世界材料）。**已有存档里读 600 °C 以上温度的传感器要换。** PLC 直接读设施的 `temperature` 数据点不受影响。 / **Temperature sensor ranges**: the plain temperature sensor reads up to 600 °C and stays at 600 above that; new high-range sensor (blaze thermoelectric leg, to 1300 °C), Pt-Rh sensor (to 1800 °C) and optical pyrometer (spyglass, facility temperatures only, to 1300 °C, Overworld materials only). **Sensors reading above 600 °C in existing worlds need replacing.** PLCs reading a facility's `temperature` data point directly are unaffected.
- **振动传感器**：幽匿感测体做振动传感器，按设施耗损部件的磨损读振动速度，供 PLC 做预测性维护；回响碎片做高灵敏版。 / **Vibration sensors**: a sculk sensor makes a vibration sensor that reads vibration velocity from a facility's wear parts for predictive maintenance in PLCs; an echo shard makes a high-sensitivity version.

### 环境工程 / Environmental engineering

- **区块污染**：大气、水、土壤三种污染按区块记录、扩散和衰减，影响作物生长、动物繁殖、水泵取水和玩家状态；没有出口的流体泄漏也算污染。新增烟囱与排污口、烟气脱硫塔、污水处理厂、尾矿库、环境监测仪和土壤改良剂。 / **Chunk pollution**: air, water and soil pollution is tracked per chunk, spreads and decays, and affects crop growth, animal breeding, water pumps and players; fluid leaks with nowhere to go count as pollution too. New stacks and outfalls, flue gas scrubber, water treatment plant, tailings pond, environmental monitor and soil conditioner.
- **大型海水取水口**：新设施（环境工程），背面一面海晶取水格栅泡在海里，每块泡水的格栅 500 mB/s 海水，比海水泵省电、量大。 / **Seawater Intake**: new facility (environmental engineering) with a wall of prismarine intake screens in the sea; each submerged screen gives 500 mB/s seawater, cheaper and larger than seawater pumps.
- **海水泵生物附着**：海水泵抽水时慢慢长海生物附着，连续运转约三个游戏日后流量降到一半；拿刷子右键清理，或装一块海晶取水格栅后不再附着。**已有存档里的海水泵也会开始附着**（从干净开始算）。 / **Seawater pump biofouling**: seawater pumps slowly foul while running and pump half as much after about three in-game days; scrape them with a brush, or fit a prismarine intake screen to stop fouling. **Seawater pumps in existing worlds start fouling too** (from clean).
- **储罐安全阀**：做成单独的方块，装在罐壁上：进料超过 16 bar 时气体压到 16 bar 入罐，罐满后继续高压灌入全部泄放，泄放计入大气污染。没装安全阀的储罐超压阻塞，超过爆破压强（耐压 × 4）爆缸。已有存档里的储罐重新成型前照旧泄放。`mi-api` 新增 `VesselStrength`，MI: Physics 可以按材料强度给出爆破压强。 / **Fluid tank safety valve**: now a separate block fitted in the tank wall. Gas above 16 bar enters at 16 bar; once full, further high-pressure feed is vented entirely, as air pollution. Without a valve, overpressure blocks the feed, and a feed above the burst pressure (4× the rating) ruptures the tank. Existing tanks keep venting until re-formed. `mi-api` adds `VesselStrength` so MI: Physics can derive the burst pressure from material strength.

### 多方块框架 / Multiblock framework

- **建造与运维**：工程蓝图（右键控制器投影结构，缺的格子显示虚影，放错的画红框，可逐层切换）；自动建造机（从相邻容器取方块按图补齐并自动成型）；洁净室（封闭、通电、换气后给房间内设施洁净度加成）；工业区块加载器（LV 2 kW，周围 3×3 区块常驻）；`/mi profile` 列出最耗时的结构。删除的内容在旧存档里变成遗留占位方块，拆掉时掉出原来的物品。 / **Building and running**: engineering blueprint (right-click a controller to project the structure, with ghost blocks for missing cells, red boxes for wrong ones and layer-by-layer view); auto builder (takes blocks from an adjacent container, fills in the structure and forms it); clean room (sealed, powered and ventilated rooms give facilities inside a cleanliness bonus); industrial chunk loader (LV 2 kW, keeps a 3×3 chunk area loaded); `/mi profile` lists the most expensive structures. Removed content turns into legacy placeholder blocks in old worlds and drops its items when broken.
- **第三方多方块控制器**：`mi-api` 新增 `StructureApi.newController` / `trackController`，衍生模组可以给自己的多方块注册控制器，和 MI 的设施走同一套成型和拆除流程（issue #3）。 / **Third-party multiblock controllers**: `mi-api` adds `StructureApi.newController` / `trackController` so add-ons can register controllers for their own multiblocks, with the same forming and dismantling lifecycle as MI facilities (issue #3).
- **扳手与 Jade**：扳手右键结构里任意一格（不只控制器）都会立即成型，失败就在聊天栏报第一处错误；没成型时空手右键控制器不再打开界面，只报缺什么；装了 Jade，对着已成型结构的任意一格都能看到所属设施和状态。断路器、齿轮箱、阀门等本身有扳手操作的方块保持原操作。 / **Wrench and Jade**: right-clicking any block of a structure with a wrench (not only the controller) forms it right away, or reports the first problem in chat; right-clicking an unformed controller with an empty hand no longer opens a screen and only reports what is missing; with Jade, looking at any block of a formed structure shows its facility and status. Breakers, gearboxes, valves and other blocks with their own wrench action keep it.

### 外观与手感 / Look and feel

- **运行中的设施**：控制器屏幕扫描、指示灯闪烁，按 10 类设施发光、冒粒子、出环境音；传动轴、电动机、鼓风机会转；跳闸、烧毁、短路和非同期合闸时迸电火花冒烟。传动轴外观重做。 / **Running facilities**: controller screens scan and indicator lights blink; ten facility families glow, emit particles and play ambient sounds; shafts, motors and blowers spin; trips, burn-outs, short circuits and out-of-phase closing throw sparks and smoke. Shafts have a new look.
- **接触伤害**：运行中的高温设施烫伤着火，带电设施和裸导线电击，转动的机械把人卷进去，熔融金属、酸碱灼伤。新伤害类型和死亡信息；服务端配置 `hazards`、`hazardDamageMultiplier` 可以关掉或调低；创造和旁观模式不受影响。 / **Contact hazards**: hot running facilities burn and ignite, live equipment and bare conductors shock, moving machinery pulls you in, molten metal, acids and alkalis burn. New damage types and death messages; the server config options `hazards` and `hazardDamageMultiplier` turn them off or down; creative and spectator players are unaffected.
- **进度、宝箱和村民**：原版进度界面新增 7 个现代工业页签（T0–T6，共 33 个进度），只记录走到哪一步，不给奖励也不锁内容；手册里有同样的里程碑列表。废弃矿井宝箱偶尔多出松油、备用颚板和旧勘探笔记（使用后读出最近矿床的大致方向和距离），下界要塞宝箱偶尔多出岩棉样品，都是在原版宝箱里追加，不改原版内容。工具匠（专家）收钢锭、卖热处理过的碳素工具钢刀具，石匠收水泥、卖耐火砖。 / **Advancements, chests and villagers**: seven Modern Industry tabs in the vanilla advancement screen (T0–T6, 33 advancements) that only record progress, with no rewards and nothing locked; the manual has the same milestone list. Abandoned mineshaft chests can also hold pine oil, a spare jaw plate or old survey notes (use them to read the rough direction and distance to the nearest ore deposit), and nether fortress chests some rock wool; these are added to vanilla chests without changing vanilla loot. Expert toolsmiths buy steel ingots and sell heat-treated carbon tool steel tools; masons buy cement and sell refractory bricks.

### 修正 / Fixes

- **扳手不起作用**：以前右键控制器时控制器先打开了界面，扳手的成型和报错实际从未执行，只有潜行旋转有效（游戏测试直接调用成型，没走玩家右键流程，所以没发现）。现在扳手先于方块界面处理，测试也改走真实的右键流程。 / **Wrench did nothing**: right-clicking a controller opened its screen first, so the wrench never actually formed or reported errors; only sneak-rotate worked (game tests called forming directly instead of going through a player's right-click, so this was missed). The wrench is now handled before the block screen, and tests use the real right-click path.
- **手册尺寸更正**：生成脚本以前不展开结构里的重复层，手册、帕秋莉 3D 页和 Ponder 演示里高炉、热风炉、转炉、大型燃煤锅炉的高度写矮了（高炉应为 5×5×11）。现在按实际结构生成，CI 也会检查尺寸是否一致。 / **Manual size fixes**: the generators did not expand repeated structure layers, so the manual, Patchouli 3D pages and Ponder scenes showed the blast furnace, hot blast stove, converter and large coal boiler too short (the blast furnace is 5×5×11). They now follow the real structures, and CI checks the sizes match.
- 两个控制器的英文名和结构名对齐：Precision Casting Furnace Controller、Basic Petrochemical Plant Controller（英文手册里精密铸造炉条目的图标以前显示成扳手）。 / Two controller English names now match their structures: Precision Casting Furnace Controller and Basic Petrochemical Plant Controller (the English manual entry for the precision casting furnace showed a wrench icon).
- 修掉难度曲线上的两处死锁，所有产物（检修和采矿除外）都能全自动生产；CI 新增可达性、可自动化、结构尺寸和资源完整性检查。 / Two progression deadlocks fixed; every product except maintenance and mining can be produced fully automatically. CI now checks reachability, automation, structure sizes and asset completeness.

### 给衍生模组 / For add-on authors

- `mi-api` 0.5.0：`StructureApi.newController` / `trackController`（第三方多方块控制器，issue #3）、`fluid.VesselStrength`（储罐爆破压强，MI: Physics 用）、`energy.CurrentType`。详见 CHANGELOG-api.md。 / `mi-api` 0.5.0: `StructureApi.newController` / `trackController` (third-party multiblock controllers, issue #3), `fluid.VesselStrength` (tank burst pressure, for MI: Physics) and `energy.CurrentType`. See CHANGELOG-api.md.

## 0.1.0（2026-12-11）

第一个公开版本。Minecraft 1.21.1，NeoForge 21.1.268 及以上。

First public release. Minecraft 1.21.1, NeoForge 21.1.268 or newer.

### 内容

- **多方块设施**：固定、模块化、组合式结构，8 个朝向成型，拆除失效、修复恢复；JEI 里可旋转的 3D 结构图，帕秋莉手册里的 3D 搭建页和投影。
- **冶金**：颚式破碎、磨矿浮选、焦炉、高炉、热风炉、转炉、电弧炉、直接还原竖炉、连铸轧制线；铜锌冶炼厂、氧化铝精炼与铝电解、铬镍、不锈钢、合金钢、高温合金与精密铸造。
- **能源**：燃煤锅炉、汽轮发电机组、燃气轮机与余热锅炉（联合循环）；LV / MV / HV / EHV 电网与变电站，I²R 线损，断路器与过压保护；储能站、液流电池站、超导电缆。
- **交直流电网**：交流 / 直流电网类型与接错后果，整流、逆变、直流发电机、直流换流站；同期并网（50 / 60 Hz 游戏规则、同步表、同期继电器、发电机保护、非同期合闸损坏）。
- **化工与电子**：抽油机、基础石化装置、反应釜；硅、单晶炉、晶圆线、集成电路、光刻胶。
- **加工装配**：机加工中心（车铣钻磨模块）、组合式装配线、控制板与高级控制板。
- **控制与物流**：基础控制器、各类传感器、可编程控制器（梯形图 / 功能块图 / 顺序功能图）、工厂中控与订单簿、遥测看板；传送带、分拣器、机械臂、物流漏斗、管道与水泵。
- **世界生成**：跨区块大矿床（三档品位）、地下油藏与勘探仪。
- **兼容（可选）**：机械动力、通用机械、沉浸工程深度互通，应用能源 2 只读；创建世界时按模组选「原始数值 / 现代工业平衡 / 自定义」。并网变流器、动力耦合器。JEI、Jade、Ponder、帕秋莉手册（中英文）。
- **给衍生模组的接口**：`mi-api` 0.4.0（端口契约、流体状态、库存与预留、PLC 扩展指令、电流类型等）。

### 已知限制

- 发电机逆功率（反送电时变成电动机运行）还没有做。
- 设施内部没有动画渲染（传送带上的物品、机械臂动作）。
- 旧的开发版存档：储能站现在是直流设备，直接接交流负载会过流。

### 性能

1000 座电解车间同时运行，服务器每 tick 多 1.87 ms；接在同一张电网上多 2.21 ms（要求 ≤ 5 ms）。
