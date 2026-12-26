## Industrial Continuum 0.7.0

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
