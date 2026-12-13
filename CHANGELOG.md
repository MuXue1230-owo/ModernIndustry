# 更新记录 / Changelog

## 未发布 / Unreleased

- **铅统一**：装了通用机械或沉浸工程时，MI 配方产出的铅锭换成那边的铅锭，JEI 里只显示一种铅锭；MI 配方本来就按 `c:ingots/lead` 收任何铅锭。 / **Lead unification**: with Mekanism or Immersive Engineering installed, MI recipes output their lead ingot instead and JEI shows only one; MI recipes already accept any `c:ingots/lead`.
- **结构化文本数组**：ST 里可以写 `名字[下标]`，每个数组 64 格（0–63），只存在 PLC 内存里；下标越界时这次扫描中止，PLC 停机报「下标越界」。 / **Structured Text arrays**: write `name[index]` in ST; each array has 64 slots (0–63) and lives in PLC memory; an out-of-range index aborts the scan and stops the PLC with "index out of range".
- **手册尺寸更正**：生成脚本以前不展开结构里的重复层，手册、帕秋莉 3D 页和 Ponder 演示里高炉、热风炉、转炉、大型燃煤锅炉的高度写矮了（高炉应为 5×5×11）。现在按实际结构生成，CI 也会检查尺寸是否一致。 / **Manual size fixes**: the generators did not expand repeated structure layers, so the manual, Patchouli 3D pages and Ponder scenes showed the blast furnace, hot blast stove, converter and large coal boiler too short (the blast furnace is 5×5×11). They now follow the real structures, and CI checks the sizes match.
- **世界生成**：深层矿石变体（品位高一档、要铁镐），矿石按硬度分石镐 / 铁镐 / 钻石镐；下界硫矿床（自然硫烧二氧化硫）、末地铂族矿床（砷铂矿）。**只在新生成的区块里出现**，已有存档里已经生成的区块不变。
- **World generation**: deepslate ore variants (one grade richer, iron pickaxe), mining tiers by hardness (stone / iron / diamond); Nether sulfur deposits (native sulfur burns to sulfur dioxide) and End platinum-group deposits (sperrylite). **New chunks only**: chunks already generated in existing worlds are unchanged.
- **副产物回流**：炉渣 → 矿渣水泥 → 混凝土粉，钢渣 → 骨粉，赤泥 → 砖块，尾矿 → 沙，石英砂 → 玻璃，丙烯 → 聚丙烯 → 线，方铅精矿 → 铅锭（铅酸电池让储能站 T1 可建），镓渣 → 镓，镀锌钢板、青铜轴瓦，钢制铁轨 / 矿车 / 桶；压力、液位、流量传感器改用黄铜。 / **Byproducts back into use**: slag → slag cement → concrete powder, steel slag → bone meal, red mud → bricks, tailings → sand, quartz sand → glass, propylene → polypropylene → string, galena → lead ingots (lead-acid batteries make the battery bank buildable in T1), gallium slag → gallium, galvanized steel plate, bronze bushing, steel rails / minecarts / buckets; pressure, level and flow sensors now use brass.
- **原版材料进 Core 时代**：玄武岩 → 岩棉（高压变电站、直接还原竖炉、余热锅炉要用），下界石英 → 石英坩埚（单晶炉每根硅棒耗 1 个），钻石 → 金刚石粉 → 金刚石线锯（晶圆切片耗 1 根），金锭 → 金键合线（集成电路耗 1 根），砷铂矿 → 铂、铑、铱 → 铂铑热电偶（燃气轮机、精密铸造线要用），新设施六面顶压机：石墨 + 铁镍触媒 → 工业金刚石 → 拉拔模。**已有存档里这些控制器和芯片的配方变了。** / **Vanilla materials in the Core era**: basalt → rock wool (needed by the HV substation, direct reduction furnace and heat recovery boiler), Nether quartz → quartz crucible (1 per boule in the crystal puller), diamond → diamond dust → diamond wire saw (1 per wafer slicing batch), gold → gold bonding wire (1 per integrated circuit batch), sperrylite → platinum, rhodium, iridium → Pt-Rh thermocouple (needed by the gas turbine and precision casting line), and a new Cubic Press: graphite + Fe-Ni catalyst → industrial diamond → drawing dies. **Recipes for these controllers and chips change in existing worlds.**
- **虚构材料现实化**：远古残骸 = 黑钨矿（破碎照常出下界合金碎片，另出钨矿砂）→ 仲钨酸铵 → 氧化钨 → 氢还原钨 → 碳化钨 → 硬质合金刀具 / 拉拔模（机加工中心、拉拔机的寿命更长的替代件）；哈伯法合成氨（新气体）；下界合金 → 灭弧触头（特高压断路器、特高压变电站要用）；硅衬底氮化镓芯片 + 荧石荧光粉 → 白光 LED（遥测看板多一条出 2 块的配方）。**已有存档里这些设备的配方变了。** / **Fictional materials made real**: ancient debris = wolframite (crushing still yields netherite scrap, plus crushed wolframite) → ammonium paratungstate → tungsten oxide → hydrogen-reduced tungsten → tungsten carbide → carbide tools / drawing dies (longer-life alternatives for the machining center and drawing bench); Haber-process ammonia (new gas); netherite → arc contacts (needed by the UHV breaker and UHV substation); GaN-on-silicon chips + glowstone phosphor → white LEDs (a telemetry board recipe that makes 2). **Recipes for these devices change in existing worlds.**
- **温度传感器量程**：普通温度传感器量到 600 °C，再高读数停在 600；新增高量程温度传感器（烈焰热电腿，到 1300 °C）、铂铑热电偶温度传感器（到 1800 °C）、光学高温计（望远镜，只读设施炉温，到 1300 °C，只用主世界材料）。**已有存档里读 600 °C 以上温度的传感器要换。** PLC 直接读设施的 `temperature` 数据点不受影响。 / **Temperature sensor ranges**: the plain temperature sensor reads up to 600 °C and stays at 600 above that; new high-range sensor (blaze thermoelectric leg, to 1300 °C), Pt-Rh sensor (to 1800 °C) and optical pyrometer (spyglass, facility temperatures only, to 1300 °C, Overworld materials only). **Sensors reading above 600 °C in existing worlds need replacing.** PLCs reading a facility's `temperature` data point directly are unaffected.
- **振动传感器**：幽匿感测体做振动传感器，按设施耗损部件的磨损读振动速度，供 PLC 做预测性维护；回响碎片做高灵敏版。 / **Vibration sensors**: a sculk sensor makes a vibration sensor that reads vibration velocity from a facility's wear parts for predictive maintenance in PLCs; an echo shard makes a high-sensitivity version.
- **铁转子与锻钢转子**：工作台做的转子改为铁转子，只能装汽轮机，通流量按铁转子占比打折（全铁减半）；锻压机做的是锻钢转子，汽轮机、燃气轮机都能用。汽轮机控制器配方改用铁转子。已有存档里已经放好的转子都算锻钢转子。 / **Iron and forged steel rotors**: the crafting-table rotor is now an iron turbine rotor, steam turbines only, with steam flow cut by the share of iron rotors (half with all iron); the forge press makes forged steel rotors for both steam and gas turbines. The steam turbine controller recipe now uses an iron rotor. Rotors already placed in existing worlds count as forged steel.
- **温差发电与 LED 灯**：新增温差发电模块（烈焰热电腿），贴在高温设施或热流体口上把废热按 6% 变成直流电；新增工业 LED 灯（白光 LED，LV 100 W，亮度 15）。 / **Thermoelectric generator and LED lamp**: new thermoelectric generator (blaze thermoelectric legs) that turns 6% of the waste heat of a hot facility or fluid port into DC power; new industrial LED lamp (white LEDs, LV 100 W, light level 15).
- **末影珍珠当频率基准**：末影频率基准做同步相量测量装置（PMU，按全世界共用的时间基准量电网绝对相角，远距离电网之间比相位）和微波中继（视距 256 格内无线连接数据网络，不透光方块会挡住）。 / **Ender pearls as frequency references**: the ender frequency reference makes the phasor measurement unit (PMU, measures a grid's absolute phase angle against a world-wide time reference so distant grids can compare phase) and the microwave relay (links data networks wirelessly within 256 blocks of line of sight; opaque blocks block it).
- **大型海水取水口**：新设施（环境工程），背面一面海晶取水格栅泡在海里，每块泡水的格栅 500 mB/s 海水，比海水泵省电、量大。 / **Seawater Intake**: new facility (environmental engineering) with a wall of prismarine intake screens in the sea; each submerged screen gives 500 mB/s seawater, cheaper and larger than seawater pumps.
- **海水泵生物附着**：海水泵抽水时慢慢长海生物附着，连续运转约三个游戏日后流量降到一半；拿刷子右键清理，或装一块海晶取水格栅后不再附着。**已有存档里的海水泵也会开始附着**（从干净开始算）。 / **Seawater pump biofouling**: seawater pumps slowly foul while running and pump half as much after about three in-game days; scrape them with a brush, or fit a prismarine intake screen to stop fouling. **Seawater pumps in existing worlds start fouling too** (from clean).
- **储罐安全阀**：做成单独的方块，装在罐壁上：进料超过 16 bar 时气体压到 16 bar 入罐，罐满后继续高压灌入全部泄放，泄放计入大气污染。没装安全阀的储罐超压阻塞，超过爆破压强（耐压 × 4）爆缸。已有存档里的储罐重新成型前照旧泄放。`mi-api` 新增 `VesselStrength`，MI: Physics 可以按材料强度给出爆破压强。 / **Fluid tank safety valve**: now a separate block fitted in the tank wall. Gas above 16 bar enters at 16 bar; once full, further high-pressure feed is vented entirely, as air pollution. Without a valve, overpressure blocks the feed, and a feed above the burst pressure (4× the rating) ruptures the tank. Existing tanks keep venting until re-formed. `mi-api` adds `VesselStrength` so MI: Physics can derive the burst pressure from material strength.
- **逆向工程实验室与研究主题**：新设施（T5），三台分析模块（精密切片台、显微观察台、成分分析仪）+ 洁净度 2，下界之星 + 研究方向样件 → 带主题的技术资料。资料是配方里**不消耗**的输入（配方照常可见），可以在装配线上复印。Core 自带四个主题：高能量密度电池模块（储能站一块顶两块）、IGBT 阀组（变换站全换上损耗减半）、五轴联动主轴（机加工中心里一台顶两台铣床）、高速数据处理器（装进 PLC，每周期指令预算翻倍）。储能站和各变换站的结构现在也认新的电池模块和阀组，已有存档里成型的结构不受影响。 / **Reverse engineering lab and research topics**: new T5 facility with three analysis modules (precision sectioning stage, microscopy station, composition spectrometer) and cleanliness 2; a nether star + a research sample → a technical dossier with a topic. Dossiers are **non-consumed** recipe inputs (recipes stay visible) and can be copied on an assembly line. Core ships four topics: high-density battery modules (count as two in a battery bank), IGBT valves (a converter station built entirely from them loses half as much), the five-axis spindle (counts as two milling machines in a machining center) and the high-speed processor (fits in a PLC, doubles its instruction budget per cycle). Battery banks and converter stations also accept the new modules and valves; structures already formed in existing worlds are unaffected.
- **进度、宝箱和村民**：原版进度界面新增 7 个现代工业页签（T0–T6，共 33 个进度），只记录走到哪一步，不给奖励也不锁内容；手册里有同样的里程碑列表。废弃矿井宝箱偶尔多出松油、备用颚板和旧勘探笔记（使用后读出最近矿床的大致方向和距离），下界要塞宝箱偶尔多出岩棉样品，都是在原版宝箱里追加，不改原版内容。工具匠（专家）收钢锭、卖热处理过的碳素工具钢刀具，石匠收水泥、卖耐火砖。 / **Advancements, chests and villagers**: seven Modern Industry tabs in the vanilla advancement screen (T0–T6, 33 advancements) that only record progress, with no rewards and nothing locked; the manual has the same milestone list. Abandoned mineshaft chests can also hold pine oil, a spare jaw plate or old survey notes (use them to read the rough direction and distance to the nearest ore deposit), and nether fortress chests some rock wool; these are added to vanilla chests without changing vanilla loot. Expert toolsmiths buy steel ingots and sell heat-treated carbon tool steel tools; masons buy cement and sell refractory bricks.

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
