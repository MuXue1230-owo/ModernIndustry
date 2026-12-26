# Industrial Continuum (InCon) 0.8.0 · Modrinth

[现有项目](https://modrinth.com/mod/industrial-continuum) 的 ID 为 `fB8IEdjj`。沿用原项目、版本历史和审核状态。

- 版本为 `0.8.0`，频道为 Release。上传 [GitHub Release](https://github.com/MuXue1230-owo/IndustrialContinuum/releases/tag/v0.8.0) 中的 `industrial-continuum-neoforge-0.8.0.jar`。核对文件校验和，游戏端只装模组 JAR。
- 游戏版本为 Minecraft Java 1.21.1，加载器为 NeoForge 21.1.268+，Java 21。客户端和服务端都需要安装。许可证沿用 LGPL-3.0-only。
- [简介](summary.txt) 分中英两行，项目页按同一栏目并列展示[英文正文](description.en.md)和[中文正文](description.zh.md)，截图和链接各保留一份。升级、迁移、当版变化和已知限制放在[版本更新记录](version-changelog.md)及 GitHub 发行说明。
- 项目链接包括[源码](https://github.com/MuXue1230-owo/IndustrialContinuum)、[问题反馈](https://github.com/MuXue1230-owo/IndustrialContinuum/issues)与[玩家手册](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.8.0/docs/manual.en.md)。
- 保留代码、资产和文本的 AI 内容披露。游戏内的控制器不依赖生成式 AI。图库使用游戏原始截图。

## 发布与校验

在公开仓库的 `main` 提交通过 CI 后，从该分支运行 [Release 工作流](https://github.com/MuXue1230-owo/IndustrialContinuum/actions/workflows/release.yml)，版本填 `0.8.0`。工作流构建并验证模组、离线工具和清单，检查标签与提交一致，逐文件核对草稿下载后公开 GitHub Release；若仓库 Secrets 中已配置 `MODRINTH_TOKEN`，还会自动核验来源证明并直传模组 JAR 至 Modrinth（并校验 SHA-512 一致、同步 Wiki 链接）；若已配置 `VSCODE_SYNC_TOKEN`，则同时向 [IndustrialContinuum-PLC-VSCode](https://github.com/MuXue1230-owo/IndustrialContinuum-PLC-VSCode) 派发 `incon-released` 事件自动创建 SDK 同步 PR。

依照[玩家验证步骤](../../README.md#下载与验证)检查发行版下载。Modrinth 只上传校验过的模组 JAR，使用版本更新记录作为该版的变更说明。上传后核对下载件与 GitHub 上的 JAR 一致。离线工具和清单留在 GitHub。

## 可选依赖

InCon 可独立运行。JEI、EMI、Jade、Patchouli、KubeJS、Create、Mekanism、Immersive Engineering、Applied Energistics 2 和 Refined Storage 均为可选。请按[兼容说明](../../docs/compat.md)核对版本，尤其是 Create 需要 6.0.11 及以上的 6.x 版本。Ponder 由本版本的 Create 内置，避免选择无关的同名项目。

## 0.5.0 游戏截图

| 文件 | 标题 | 图注 |
|---|---|---|
| [20_research_traces.png](gallery/20_research_traces.png) | Battery prototype | Compare probe traces before committing materials to a physical trial. |
| [21_bios_display.png](gallery/21_bios_display.png) | BIOS on the factory floor | Boot output and scrolling text on a 640 × 360 display backed by shared SRAM. |
| [22_plc_debugging.png](gallery/22_plc_debugging.png) | Debugging a C header | F8 locates the division that stopped the controller and preserves the faulting PC. |

## 早期版本截图

| 文件 | 标题 | 说明 |
|---|---|---|
| 01_blocks.png | Blocks | All 195 blocks and controllers |
| 02_formed_structure.png | Formed structure | Casings change look once a structure forms |
| 03_facility_screen.png | Facility screen | Status, reason codes, energy, ports |
| 04_jei_structure.png | Structures in JEI | Rotatable 3D build preview with layer view and material list |
| 05_manual_3d.png | In-game manual | 3D build page with world projection |
| 06_plc_diagram.png | PLC | Ladder, function block and SFC views, live power flow |
| 07_telemetry.png | Telemetry board | History curves and limit alarms |
| 08_acdc_blocks.png | AC/DC grid | Rectifier, inverter, DC generator and converter stations |
| 09_synchroscope.png | Synchroscope | Frequency, voltage and phase difference before closing a breaker |
| 10_ponder.png | Ponder | 3D walkthroughs (with Ponder installed) |
| 11_transport.png | Logistics | Belts, sorters, robot arms and logistics hoppers |
| 12_compat_blocks.png | Compatibility | Grid-tie converter and power coupler |
| 13_ironworks.png | Ironworks | Blast furnace with two hot blast stoves |
| 14_environment.png | Environmental engineering | Flue gas scrubber, water treatment plant, tailings pond and seawater intake |
| 15_metalworking.png | Metalworking | Heat treatment furnace, forge press, drawing bench and cubic press |
| 16_uhv.png | UHV and storage | 1 GW UHV substation, flywheel, supercapacitors, UHV cable and heat pipe |
| 17_reverse_engineering.png | Reverse engineering lab | Take apart unknown parts to learn their recipes |
| 18_structured_text.png | Structured Text | PLC program with arrays, FOR and CASE, live variables |
| 19_advancements.png | Advancements | Progression tabs from Iron and Steam onward |

01–12 的界面是简体中文，13–19 是英文；模组本身中英文完整。
