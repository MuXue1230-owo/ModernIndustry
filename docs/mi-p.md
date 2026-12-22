# 锻压机的可选 MI-P 质检

[MI-P 材料成形与验收](https://github.com/MuXue1230-owo/ModernIndustry-Physics/blob/main/docs/metallurgy.md)提供了材料参数、热成形、冷压判定与回炉用途。Core 可以独立运行。安装带材料学的 MI-P 后，玩家可以用锻压机连续生产结构板。

1. 在稳定的地面上搭建锻压机，确保底层铁砧下方有支撑。接入机械轴、进料口、出料口。
2. 在进料口放入一个 MI-P 精压模芯，再输入铁、铜、铝、青铜、钢、不锈钢或高温合金锭。模芯是可重复使用的工具，进料口中的第一个模芯生效。取走后，下一件恢复普通加工。
3. 额定轴速为 60 rpm。提高转速会缩短工时，也会增大偏差。提高原料纯度、使用更耐磨的模芯和稳定供能能改善良品率。
4. 每个锭得到一块结构板或一份同材回炉料，均通过原出料口。收集 8 份同材回炉料，可在成形台重新加工。要生产普通 MI 板材，留空模芯即可。

## 兼容范围

只有单批、单一消耗品、单个必出板材的锻压配方可以启用质检。带流体、额外工序、指定输出纯度、随机副产物的配方保持原有流程。MI-P 还会逐一比对锭与板的实际物品 ID，避免改变整合包替换后的其他产物。没有安装 MI-P、未放模芯、旧存档中已开工的普通批次，都保持原配方。

Core 使用 NeoForge IMC 消息 `mi_physics:forming/v1` 接受来自 `mi_physics` 的可选处理器。处理器只收到复制后的样本，不能操作端口。取样顺序与扣料顺序相同。每一步按实际推进量累计绝对转速偏差和供能比例，暂停不计入。第一次完工时冻结检验结果，沿用已有出料容量校验，只有成功写入后才计数。工艺快照、累计值、待出料结果与计数保存在控制器 `logic.press_quality`，不需要新建世界或升级 `mi-api`。

| 信息网络数据点 | 含义 |
|---|---|
| `press_inspection` | 当前批次是否处于已采样状态 |
| `press_checked` | 已成功出料的质检件数 |
| `press_accepted` | 其中通过的件数 |
| `press_yield` | 累计良品率，0 到 100 |
| `press_defect` | 上件的检查结论，`NONE`、`INCLUSION` 或 `DIMENSION` |

上述数据点只在启用过质检的锻压机出现。普通板材和转子不计入统计。判定公式与料带位置由 MI-P 的 [mi-p-api](https://github.com/MuXue1230-owo/ModernIndustry-Physics/tree/main/mi-p-api) 管理。Core 无需额外 Maven 依赖。

## 回归验证

- 在 Core 运行 `./gradlew :mi-neoforge:runGameTestServer -Pwithout_patchouli`，检查无模芯的锻压机读档后继续按一锭一板生产。
- 运行 `./gradlew :mi-neoforge:jar`，把得到的模组路径传给 MI-P 的 `:mi-physics-neoforge:runGameTestServer -Pmi_test_press -Pmi_core_jar=/绝对路径/核心模组.jar`。联测会搭建锻压机、接入 120 rpm 电动机，验证纯度差异、内部缓存与外部出口均已满时的重试、待出料存档和最终件数。
