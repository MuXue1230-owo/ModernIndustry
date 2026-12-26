## Industrial Continuum (InCon) 0.8.0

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
