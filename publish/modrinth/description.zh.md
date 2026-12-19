![Modern Industry](https://raw.githubusercontent.com/MuXue1230-owo/ModernIndustry/main/publish/modrinth/banner.png)

# 现代工业

**现代工业**是一个以多方块设施、真实工艺和需要规划的生产链为核心的基础工业模组。矿石要先破碎浮选才能进高炉；蒸汽压力、温度和纯度都会影响结果；电网有电压等级、线损、交流和直流，发电机并网前还要先同期。

![方块一览](https://raw.githubusercontent.com/MuXue1230-owo/ModernIndustry/main/docs/img/blocks.png)

## 内容

**多方块设施**：固定、模块化（1–16 段）和组合式结构，任意朝向成型，拆掉成员失效、修好恢复；拿扳手右键结构里任意一格就能成型或看缺什么，装了 Jade 对着任意一格都能看设施状态；进出料口可选，每座设施都自带少量存储，可以手动放取；每座设施都显示状态和停机原因。JEI 和 EMI 里有可旋转、可分层查看的 3D 搭建图和材料清单，游戏内手册能把轮廓投影到世界里。

**冶金**：颚式破碎、磨矿浮选、焦炉、高炉和热风炉、转炉、电弧炉、直接还原竖炉、连铸轧制线（锭、板、棒、线、管）；铜锌冶炼厂（制酸、电解）、氧化铝精炼和铝电解、铬镍、不锈钢和合金钢、高温合金和精密铸造。热处理炉、锻压机、拉拔机；废料撕碎、磁选和涡流分选回收；远古残骸（黑钨矿）炼钨和硬质合金，砷铂矿炼铂族金属。炉衬、轧辊、电极、透平叶片会磨损，要手动维修。

![高炉与热风炉](https://raw.githubusercontent.com/MuXue1230-owo/ModernIndustry/main/publish/modrinth/gallery/13_ironworks.png)

**能源**：燃煤锅炉、带调速和超速保护的汽轮机、燃气轮机和余热锅炉（联合循环）、铅酸电池、液流电池、飞轮和超级电容储能，温差发电，超导电缆；LV / MV / HV / EHV / 特高压电网（最大 1 GW 变电站），I²R 线损、断路器、过压保护、发电机逆功率和低频减载。

**交直流电网与同期并网**：电网按所接电源分交流和直流，接错有后果。整流、逆变、直流发电机、构网型逆变站、直流换流站。两个带电交流系统接通前要相角、频率、电压一致：用同步表、同期继电器和发电机保护，否则非同期合闸会损坏设备。同步相量测量装置可以比较相距很远的电网的相位。额定频率（50 / 60 Hz）是世界游戏规则。

![同步表](https://raw.githubusercontent.com/MuXue1230-owo/ModernIndustry/main/docs/img/acdc_synchroscope.png)

**化工与电子**：油藏和抽油机、基础石化装置（蒸馏、裂解和聚合）、哈伯法合成氨、带搅拌器 / 加热套 / 冷却盘管 / 安全阀的反应釜；硅提纯、单晶炉、洁净厂房晶圆线、集成电路、氮化镓白光 LED。

**加工装配**：车铣钻磨模块的机加工中心，带机器人、焊接单元和检测台的组合式装配线。

**控制与物流**：温度、压力、液位、流量、转速、库存传感器；规则控制器；支持梯形图、功能块（定时器、计数器、PID、报警）、顺序功能图和结构化文本（含数组）的可编程控制器，PLC 程序卡和手持网络监视器；带订单簿的工厂中控；遥测看板。三档速度的传送带、分拣器、机械臂、物流漏斗、管道、水泵、气体压缩机和高压管。

![PLC 程序图](https://raw.githubusercontent.com/MuXue1230-owo/ModernIndustry/main/docs/img/plc_diagram.png)

**环境工程**：大气、水、土壤污染按区块记录、扩散和衰减，影响作物、动物和水泵。烟囱与排污口、烟气脱硫塔、污水处理厂、尾矿库、大型海水取水口、环境监测仪和土壤改良剂。压力容器要装安全阀，不然超压阻塞，再高就爆缸。

![环境工程设施](https://raw.githubusercontent.com/MuXue1230-owo/ModernIndustry/main/publish/modrinth/gallery/14_environment.png)

**建造与进度**：工程蓝图把结构投影到世界里并标出放错的方块，自动建造机从箱子取方块按图补齐。洁净室、工业区块加载器、带研究主题的逆向工程实验室、T0–T6 七个进度页签、宝箱战利品和村民交易。除了检修和采矿，所有产物都能全自动生产。

**世界生成**：跨区块的大矿床（三档品位，带深层变体）、下界硫矿床和末地铂族矿床、用勘探仪寻找的地下油藏。

## 可选兼容

- **机械动力、通用机械、沉浸工程**：深度互通（材料和配方互通，机械动力应力用动力耦合器换算，通用机械公开 API 化学品接口并带流体状态过滤；建世界可按模组选「原始数值」「现代工业平衡」（默认）或「自定义」）。
- **应用能源 2 与精致存储 2**：传感器和 PLC 能只读查询 ME / RS2 存储网络库存。
- **油气、冶金与科技附属**：与**沉浸原油**、**机械动力：柴油发电机**、**TFMG**、**气动工艺**、**Create: Liquid Fuel** 双向油气燃料互通；与 **Create: Metallurgy**、**末影接口（Ender IO）**、**工业先锋（Industrial Foregoing）**、**Oritech** 互通冶金铸造、磨粉、塑料与生物燃料。
- **整合包工具与产物统一**：支持 **KubeJS**（`mi:process` 类型化配方结构）、**Almost Unified** 协同配置，以及跨 **机械动力 / 通用机械 / 沉浸工程 / Create: Metallurgy / Oritech / All The Ores / FTB Materials** 的数据驱动锭统一。
- **能源、物流与防搬动**：并网变流器连接 **Powah**、**Flux Networks**、**Create C&A**、**Create: New Age**、**Mekanism Generators**、**Extreme Reactors**、**NuclearCraft** 等 FE 模组；已实测 **Pipez**、**LaserIO**、**Integrated Dynamics/Tunnels**、**XNet**、**Modular Routers**、**SFM**、**Functional Storage** 与 **Sophisticated Storage**；多方块成员同时拦截 **Carry On** 与 **Building Gadgets 2** 搬运。
- 支持 **JEI**、**EMI**（原生插件）、**Jade**、**Ponder**、**帕秋莉**（游戏内手册，中英文）。

以上都不是必需的。

## 给附属模组作者

`mi-api`（0.6.0）提供端口、流体状态、库存与预留、PLC 扩展指令、电流类型、容器强度，以及注册自己的多方块控制器等接口，见仓库 README。

## 运行要求

Minecraft 1.21.1，NeoForge 21.1.268 及以上。客户端和服务端都要装。

## 许可证

LGPL-3.0-only。

## 链接

- 源码与问题反馈：https://github.com/MuXue1230-owo/ModernIndustry
- 玩家手册：https://github.com/MuXue1230-owo/ModernIndustry/blob/main/docs/manual.md
- 模组兼容矩阵：https://github.com/MuXue1230-owo/ModernIndustry/blob/main/docs/compat.md
