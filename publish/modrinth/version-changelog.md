## Modern Industry 0.5.0

**Minecraft Java 1.21.1 · NeoForge 21.1.268+ (1.21.1) · Java 21**

Install the same MI version on the client and server. No other mods are required. Patchouli adds in-game guides. JEI or EMI can show recipes.

客户端和服务端安装同一版 MI，无需其他前置模组。Patchouli 提供游戏内教程，JEI 或 EMI 可查配方，均为可选。

[Player manual](https://github.com/MuXue1230-owo/ModernIndustry/blob/main/docs/manual.en.md) · [中文玩家手册](https://github.com/MuXue1230-owo/ModernIndustry/blob/main/docs/manual.md) · [Brick Furnace](https://github.com/MuXue1230-owo/ModernIndustry/blob/main/docs/manual-reference.en.md#brick-furnace) · [砖砌熔炉](https://github.com/MuXue1230-owo/ModernIndustry/blob/main/docs/manual-reference.md#砖砌熔炉)

### Getting Started / 首次游玩

**Your first line turns raw iron into an ingot with a Hand Crusher and a Brick Furnace.**

**第一条产线从粗铁开始。用手摇破碎台把粗铁磨成碎铁矿，再用砖砌熔炉炼出一锭铁。**

1. **Crush one raw iron.** Put a stick at the top center of a crafting table, flint in the middle, cobblestone on both sides of the flint and three more across the bottom. Place the Hand Crusher with space above it. Right-click with one raw iron, then right-click **8 times** with an empty hand. Pick up the Crushed Iron Ore. A second piece is a bonus.

   **手摇出碎铁矿。** 工作台上排正中放木棍，中排放圆石、燧石、圆石，下排铺满圆石。放下手摇破碎台，顶上留空。手持 1 份粗铁右击放入，再空手右击 **8 下**，捡起顶部弹出的碎铁矿。第 2 份是额外收获。

2. **Build the Brick Furnace.** Smelt 4 iron ingots in a vanilla furnace for an MI Wrench. Craft the controller with 7 brick blocks and a vanilla furnace. Use 24 more brick blocks for a 3×3×3 shell. Fill the base, put the controller in the middle of the front face and leave the center of the two upper layers empty. Right-click the controller with the wrench.

   **搭砖砌熔炉。** 先用原版熔炉烧 4 个铁锭做扳手。用 7 块红砖块和 1 座原版熔炉合成控制器，另备 24 块红砖块搭 3×3×3 炉体。底层铺满，中层正面中央放控制器，中层和顶层的中心留空。用扳手右击控制器成型。

3. **Smelt the ore.** Put coal or charcoal in the fuel slot and one Crushed Iron Ore in the input. Once the furnace reaches **1,100 °C**, look for one iron ingot in the output after about 10 seconds. Next, select bronze and feed 3 Crushed Copper Ore and 1 Crushed Tin Ore together for 4 bronze ingots.

   **烧出铁锭。** 燃料格放煤或木炭，原料格放 1 份碎铁矿。升到 **1100 °C** 后约 10 秒，检查出料格。拿到 1 个铁锭就成功了。下一炉选青铜配方，一起放入 3 份碎铜矿和 1 份破碎锡矿，试着炼出 4 个青铜锭。

You can start without a PLC, custom BIOS or research. Explore programming later to automate the line. Certain advanced parts need research dossiers for production. You can run the experiments by hand.

开局不用 PLC、自制 BIOS 或逆向研发。以后想让机器联动，再学 PLC 和 BIOS。量产部分高级部件才需要研发资料，做实验也能手动操作。

### Upgrading from 0.4.0 / 从 0.4.0 升级

**Before opening an old world in 0.5.0, quit the game or stop the server and back up the entire world.** Keep the original and backup intact. Work on a separate copy.

**第一次用 0.5.0 打开旧世界前，退出游戏或停服，完整备份世界。** 保留原存档和备份，另做一份工作副本。

- For legacy PLCs or basic controllers, run `world-check` on the copy with the [offline tool](https://github.com/MuXue1230-owo/ModernIndustry/blob/main/mi-plc/README.md#升级旧世界). If conversion is needed, use `migrate` with a new output folder. Resolve each `REVIEW` entry, supply missing libraries and check ROM capacity.

  有旧 PLC 或基础控制器时，对副本运行 [离线工具](https://github.com/MuXue1230-owo/ModernIndustry/blob/main/mi-plc/README.md#升级旧世界) 的 `world-check`。需要转换时，用 `migrate` 写入新目录。逐项处理报告里的 `REVIEW`，补齐缺少的库并检查 ROM 容量。

- Open only the migrated copy. Converted PLCs stay stopped. Recompile basic controllers. Old tasks start over, so check bindings, units, safe outputs, stock and orders before restarting. **To roll back, restore the old mods and the full backup. Never open an upgraded save in the old version.**

  只打开迁移后的新副本。机箱会保持停机，基础控制器需重新编译。旧任务从头开始，开机前核对绑定、单位、安全输出、库存和订单。**回退要恢复旧版模组和完整备份，切勿用旧版打开已升级的世界。**

### What’s new in 0.5.0 / 0.5.0 主要变化

- **Three in-game guides.** With Patchouli, you receive the Starter Guide on first join. Craft another with a book and a stick. Pair a book with flint for the Engineer’s Manual or redstone dust for the PLC Design Manual.

  **三本游戏内教程。** 安装 Patchouli 后，首次进世界会收到《现代工业入门手册》。书加木棍可补做，书加燧石做《现代工业工程师手册》，书加红石粉做《现代工业 PLC 设计手册》。

- **Mining and maintenance.** A flooded rig stops. Authorize a pump, connect a tank and interlock the rig so it restarts after drainage. Supply maintenance ports with spares for use when shutdown, temperature or speed requirements are met.

  **矿井和维护。** 采掘机遇水停机。给水泵授权并接好储罐，等水排干后再启动采掘机。给维护口送入备件，设备会在满足停机、温度或转速要求后换件。

- **Reverse engineering.** Start with one Nether Star and one intact sample. Compare probe traces to diagnose voltage sag, IGBT timing, tool collisions or processor stalls. Virtual trials are free. Physical trials consume the whole batch even on failure. A pass gives you a reusable dossier. Make the part on the production line. Stress-test the tier II processor prototype to unlock tier III.

  **逆向研发。** 用 1 颗下界之星和 1 件完整样品立项。比较探针曲线，找出电芯压降、IGBT 时序、主轴干涉或处理器阻塞。虚拟试验不扣料，实体打样无论成败都消耗整批材料。通过后拿到可复用的量产资料，成品由产线制造。处理器 III 级沿用 II 级原型追加压力测试。

- **Programming and debugging.** Five CPUs run architecture-specific RISC or CISC firmware. Choose ladder logic, function blocks, SFC, Structured Text, MI C or either assembly language. Use `miplcstd.h`, local headers or server data packs. Keep editable source separate from `.mirm` firmware. Press F8 to locate a fault in source or a header. The factory controller accepts custom BIOS firmware in slot B.

  **编程与调试。** 五款 CPU 支持各自的 RISC 或 CISC 固件。可写梯形图、功能块图、顺序功能图、结构化文本、MI C 或两种汇编。通过 `miplcstd.h`、本地头文件和服务器数据包共用代码。请把源码和 `.mirm` 固件分开保存。按 F8 可定位到源码或头文件里的故障。工厂中控的 B 槽可装自制 BIOS。

- **Reusing layouts.** Survey a line and supply real blocks to the Factory Builder. Configuration copies and Create schematics leave stock, fluids, energy, wear and programmed chips behind.

  **复用布局。** 测绘图、配置复制器和 Create 原理图可转移布局或设置。施工机要消耗实际方块。库存、流体、电量、磨损和程序片留在原机。

- **Add-ons.** [mi-api 0.8.0](https://github.com/MuXue1230-owo/ModernIndustry/blob/main/CHANGELOG-api.md) adds maintenance ports, PLC command receipts, diagnostics and expansion card registers.

  **衍生模组。** [mi-api 0.8.0](https://github.com/MuXue1230-owo/ModernIndustry/blob/main/CHANGELOG-api.md) 增加维护口、PLC 调用回执、诊断和扩展卡寄存器。

### Known limitations / 已知限制

- **Windows paths.** If Java turns characters into `?`, keep the tool JAR on an ASCII path. Open a terminal in the world copy, use `.` as input and choose a new sibling folder such as `../Factory-050` for output.

  **Windows 路径。** 如果 Java 把中文显示成 `?`，将工具 JAR 放在纯英文路径下。在世界副本目录打开终端，用 `.` 作输入，用 `../Factory-050` 这样的新目录作输出。

- **CPU speed.** Neither RISC nor CISC met the IC-6 scan-count target on the original 12 workloads. CISC code is smaller on average. Recheck the cycle budget, peak stack use and outputs on the target CPU, especially on tier II.

  **处理器速度。** RISC 和 CISC 都未达到 IC-6 在原 12 项负载上的扫描次数目标。CISC 指令区平均更小。换 CPU 前请在目标型号上复测周期预算、栈峰值和输出，尤其是 II 级机箱。

- **Shared display memory.** The 640 × 360 monochrome display uses 28,800 bytes of SRAM. A stack overwrite can change the picture. Switch the display off to reclaim the memory.

  **屏幕与程序共用内存。** 640 × 360 单色屏占用 28,800 字节 SRAM，栈越界写入这段内存会改变画面。关闭显示可释放这部分空间。

[PLC 示例 / PLC examples](https://github.com/MuXue1230-owo/ModernIndustry/tree/main/mi-plc/examples) · [联动版本 / Compatibility](https://github.com/MuXue1230-owo/ModernIndustry/blob/main/docs/compat.md) · [问题反馈 / Report an issue](https://github.com/MuXue1230-owo/ModernIndustry/issues)

### 下载与验证 / Downloads and verification

游戏只需本页的模组 JAR。请从 [GitHub Release](https://github.com/MuXue1230-owo/ModernIndustry/releases/tag/v0.5.0) 单独下载存档迁移工具 `mi-plc-cli.jar`，不要将工具放进 `mods`。[查看构建来源验证步骤](https://github.com/MuXue1230-owo/ModernIndustry/blob/v0.5.0/README.md#下载与验证)。

Install only the mod JAR from this page. The optional `mi-plc-cli.jar` on GitHub is for offline migration and compilation. Keep it outside `mods`. This file and the mod JAR have GitHub Actions build attestations. See the [verification commands](https://github.com/MuXue1230-owo/ModernIndustry/releases/tag/v0.5.0) in the GitHub release notes.
