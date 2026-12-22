## Modern Industry 0.6.0

**Minecraft Java 1.21.1 · NeoForge 21.1.268+ (1.21.1) · Java 21**

客户端与服务端都安装同一份 `modern-industry-neoforge-0.6.0.jar`。无需其他前置模组。Patchouli 提供游戏内教程，JEI 或 EMI 可查配方。离线工具 `mi-plc-cli.jar` 请放在游戏目录外。

Install `modern-industry-neoforge-0.6.0.jar` on both client and server. No other mods are required. Patchouli adds in-game guides. JEI or EMI can show recipes. Keep the optional `mi-plc-cli.jar` outside the game directory.

[中文玩家手册](https://github.com/MuXue1230-owo/ModernIndustry/blob/v0.6.0/docs/manual.md) · [English player manual](https://github.com/MuXue1230-owo/ModernIndustry/blob/v0.6.0/docs/manual.en.md) · [PLC 接线与编程](https://github.com/MuXue1230-owo/ModernIndustry/blob/v0.6.0/docs/plc.md) · [PLC examples](https://github.com/MuXue1230-owo/ModernIndustry/tree/v0.6.0/mi-plc/examples)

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

- **先停服或退出游戏，完整备份世界，在副本上升级。** 0.5.0 世界无需批量迁移。两端一起换包，勿留两份 MI。回退时恢复旧模组和完整备份。0.4.x 及更早版本的旧控制器请先按[离线迁移指南](https://github.com/MuXue1230-owo/ModernIndustry/blob/v0.6.0/mi-plc/README.md#升级旧世界)检查。

  **Stop the server or exit the game, back up the entire world and upgrade a copy first.** Worlds on 0.5.0 need no bulk conversion. Replace the old MI file on both ends. Restore the old mods and full backup to roll back. For controllers from 0.4.x or earlier, follow the [offline migration steps](https://github.com/MuXue1230-owo/ModernIndustry/blob/v0.6.0/mi-plc/README.md#升级旧世界).

- **首次远程刷写前，分别备份副机源码和 ROM。** 刷写会替换主片程序和源码附件，仅传编译后的镜像。副机保留本地绑定，写入后停机。先核对绑定、单步检查输出，再启动。

  **Save each station’s source and ROM before its first remote flash.** Flashing replaces the main program and its source attachment. Only the compiled image travels. Local bindings stay in place. The station stays stopped after a write. Check bindings and single-step the outputs before starting it.

### 0.6.0 主要变化 / What’s new in 0.6.0

- **PLC 机房。** 一台工厂中控可配对 64 台副机，分 8 组，每批最多 16 台。先手动试刷一台，再按需授权指定程序刷写或启停。基础数据线就能读状态和收回执。

  **PLC rooms.** Pair up to 64 stations with one Factory Controller, organize them into 8 groups and select up to 16 per batch. Try one manually before granting a specific program permission to flash or start and stop stations. A basic data cable supports status and receipts.

- **有线与无线网络。** 用基础网卡立项，调整流控和缓存，先解决出口拥塞，再应对无线衰落。基础链路每刻 1 KiB。研发解锁高速网卡、网口、交换机、光纤骨干和无线网桥。有线最高每刻 8 KiB，无线最高 4 KiB。共享链路会分摊带宽。

  **Wired and radio networks.** Take a basic network card to the lab. Tune flow control and buffering to handle congestion, then reuse the prototype to tackle radio fading. Upgrade the 1 KiB/tick path with faster cards, ports, switches, fiber and bridges. Wired links reach 8 KiB/tick and radio reaches 4. Transfers share busy links.

- **SPI 与自制 BIOS。** 中控 X0、X1 可装网卡、模拟量卡或键鼠卡。自制 BIOS 能在主程序启动前交换数据、读取启动介质、采样红石、输出脉冲并保留指定 SRAM 交给主程序。[双机冷启动示例](https://github.com/MuXue1230-owo/ModernIndustry/blob/v0.6.0/mi-plc/examples/boot-link.c) 演示断线时停机等待。

  **SPI and custom BIOS.** Fit network, ADC/PWM or keyboard and mouse cards in X0 and X1. Before MAIN starts, firmware can exchange packets, inspect ROMs, sample redstone, send pulses and pass a selected region of SRAM to the program. The [two-board boot example](https://github.com/MuXue1230-owo/ModernIndustry/blob/v0.6.0/mi-plc/examples/boot-link.c) shows how to hold on a lost link.

- **点阵屏输入。** 原厂 BIOS 不处理键鼠。先为 B 槽烧录[输入服务](https://github.com/MuXue1230-owo/ModernIndustry/blob/v0.6.0/mi-plc/examples/boot-input.c)，再从屏幕接入。按 **Ctrl+Alt+Z** 释放。切出窗口也会释放。服务器和固件能收到输入，请勿键入真实密码。

  **Display input.** The stock BIOS has no keyboard or mouse driver. Flash the [input service](https://github.com/MuXue1230-owo/ModernIndustry/blob/v0.6.0/mi-plc/examples/boot-input.c) to B, then connect from the display. Press **Ctrl+Alt+Z** or switch windows to release. The server and firmware receive input. Never type real passwords.

- **执行与检修。** 两种架构都会加速重复执行的指令块，减少扫描和存档时的复制。模拟 CPU 的周期预算保持不变。汽轮机检修示例会等停机后再换件，已烧录的旧程序需自行更新。

  **Execution and servicing.** Both CPU families accelerate frequently executed code and reduce copying during scans and saves. Simulated cycle budgets are unchanged. The turbine service example now waits for a stopped turbine before replacing parts. Update existing copies of the example yourself.

### 已知限制 / Known limits

- 断电、断线、换片、解除配对或重载世界会中断未完成的刷写。已写完的机器不会随整批取消而回滚。重连后请先看回执。

  Power loss, disconnection, a ROM swap, unpairing or reloading interrupts pending writes. Cancelling a batch does not undo completed writes. Check receipts before retrying.

- 系统可能先接管快捷键，可用屏幕上的组合键按钮。键鼠路径做过模拟输入检查，尚未实测实体键鼠和异地多人联机。高负载加速测试中曾出现扫描超时，建议先用一组副机试车。

  The OS may intercept shortcuts. Use the on-screen buttons to send them to the controller. Input checks used simulated events. Physical keyboard and mouse operation and multiplayer across separate sites remain unverified. Some accelerated load tests hit scan timeouts. Start with a small group of stations.
