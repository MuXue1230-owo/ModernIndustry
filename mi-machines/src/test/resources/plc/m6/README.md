# M6 回归样本

`manifest.json` 记录采样时的生产代码提交、版本、离线限制、样本摘要和物品数。文本按 UTF-8、LF 计算 SHA-256。物品数按每份样本单独统计，库片和中控槽内的同一片不能跨样本累加。

- `scans.jsonl` 每行一个程序。file 相对本目录，libraries 是外部库原文摘要，constants 已含参数覆盖。每次运行使用独立 VM，连续扫描保留状态。ticks × 50 ms 为步长，未提供的设备读返回 NaN。读写顺序、内存、缺失设备、故障、M6 费用及 ROM 条数分别记录。为比较完整计算，使用原有基准测试的放宽预算。新 ISA 只对照业务语义，不能沿用这些费用和容量。
- `benchmarks` 的 12 份原文也供 M5e 性能测试使用。`examples` 的六份程序与 mi_examples 逐一比较。`boundary` 覆盖布尔与梯形图求值、选择函数、两种数组、中文与嵌套注释、限幅库、任务、SFC、定时器、参数覆盖和 double 精度边界。
- `nbt` 来自 NeoForge GameTest 的真实存档接口。普通 PLC 在首次 YIELD 处存盘，sum 从 10 续算到 17。中控有主 ROM、温控库 ROM、RAM II、CPU I，拔库后停机且取回一片。程序卡保存采掘排水示例。模板来自有三件硬件的 PLC，落地后无硬件、无电量，待写源码与绑定保留。基础控制器保留规则，未成型储罐在成型时应用 135 °C 设定。方块使用 saveWithId，省去测试世界坐标。

## 回放与重新采样

常规运行 `:mi-machines:test` 和 `:mi-neoforge:runGameTestServer`，再用 `-Pwith_create` 复跑后者。默认只读。主动重新采样时分别给单测和默认游戏测试加 `-Precord_m6 --rerun-tasks`。结果仅写入对应模块的 `build/m6-capture`，不覆盖这里的样本。修改基线时逐项审查差异、来源和摘要，保留旧版本用于迁移测试。
