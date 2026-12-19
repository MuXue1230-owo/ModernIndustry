# Modrinth 发布材料 · 现代工业 0.4.0

| 文件 | 用途 |
|---|---|
| `icon.png` | 项目图标（512×512） |
| `banner.png` | 横幅（2048×512）：正文开头已引用；也可以设成画廊的 Featured 图 |
| `summary.txt` | 简介（Summary，Modrinth 限 256 字符；英文版和中文版各一行，填一个） |
| `description.en.md` | 正文（Description），英文；建议用这个 |
| `description.zh.md` | 正文中文版；想中英双语就把它接在英文版后面 |
| `version-changelog.md` | 版本页的 Changelog |
| `gallery/` | 画廊截图，标题和说明见下表 |
| jar | GitHub Release v0.4.0 的 `modern-industry-neoforge-0.4.0.jar` |

## 项目设置

- **名称**：Modern Industry（现代工业）
- **URL slug**：`modern-industry`（被占用时用 `modernindustry`）
- **项目类型**：Mod
- **分类（Categories）**：Technology、Transportation、Storage、Management、World Generation（不勾 Library、Utility）
- **Featured tags**：Technology、World Generation、Management
- **环境**：Client 必需、Server 必需
- **许可证**：LGPL-3.0-only（和 `gradle.properties` 的 `mod_license` 一致）
- **链接**：Source `https://github.com/MuXue1230-owo/ModernIndustry`，Issues `https://github.com/MuXue1230-owo/ModernIndustry/issues`

## 版本设置

- **版本号**：`0.4.0`，名称 `0.4.0`，渠道 **Release**（想先小范围试玩可以选 Beta）
- **加载器**：NeoForge
- **游戏版本**：1.21.1
- **依赖**（全部 Optional）：JEI、EMI、Jade、Patchouli、KubeJS、Create、Mekanism、Immersive Engineering、Applied Energistics 2、Refined Storage（注：Ponder 1.21.1 已随 Create 内置，Modrinth 上无 Create 团队官方独立 Ponder 项目，勿挂第三方 `the-ponderer`）
- **文件**：`modern-industry-neoforge-0.4.0.jar`（主文件）

## 画廊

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
