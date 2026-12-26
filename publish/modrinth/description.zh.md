**Industrial Continuum（简称 InCon）**让你从一台手摇破碎台起步，亲手搭起一座钢厂。等到第一炉钢浇铸成形，你已经要考虑铁水往哪里送、炉渣怎么用，以及下一炉的热量从哪里来。

**Minecraft Java 1.21.1 · NeoForge 21.1.268+ (1.21.1) · Java 21**

客户端和服务端安装同一版本，无需其他前置模组。

[中文玩家手册](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.8.0/docs/manual.md) · [English manual](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.8.0/docs/manual.en.md) · [设施参考](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.8.0/docs/manual-reference.md) · [PLC 编程全书](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.8.0/docs/plc.md)

## 首次游玩

1. **手摇出碎铁矿。** 工作台上排正中放木棍，中排放圆石、燧石、圆石，下排铺满圆石。手摇破碎台顶部留空，手持 1 份粗铁右击放入，再空手右击 **8 下**，捡起碎铁矿。

2. **搭砖砌熔炉。** 先烧 4 个铁锭做扳手。用原版熔炉和 7 块红砖块做控制器，另用 24 块红砖块搭 3×3×3 炉体。底层铺满，正面中央放控制器，中层和顶层中心留空。用扳手右击控制器成型。

3. **开炉炼铁。** 煤或木炭放燃料格，碎铁矿放原料格。升到 **1100 °C** 后约 10 秒就能收获铁锭。开局不用接电、编程或做研发。

## 钢厂怎样运转

高炉产出铁水、炉渣和煤气。铁水送去转炉炼钢，炉渣可以做水泥，煤气送进热风炉。把热风送回高炉，下一炉就能少用焦炭，更快出铁。

![高炉与两座热风炉](https://cdn.modrinth.com/data/fB8IEdjj/images/fa7425ad5e83a5e59b536dd54af4f845ad79cead.png)

## 供电、选材、音效与自动化

让蒸汽推动汽轮机，看同期表核对电压、频率和相位再合闸并网。搭配可选 **MI-P** 扩展即可启用全产线生产质检，还能为电缆、热管、传动轴、齿轮箱、电机与透平选材装配或现场换芯，按实测阻热与寿命运行并回收余热。全厂机器、机组、机械臂与断路器均拥有独立位置启停/运行音效与中英双语字幕。

自动化从一台液位联锁水泵起步，一路进阶到 LD、FBD、SFC、ST、MI-C 与 MI-CISC / MI-RISC 汇编：用工厂中控配对 64 台副机、铺设光纤与无线网桥，将 III 级 CPU 按额定/超频温控模型升频至 **16 MHz**、挂载最高 **256 MiB** 分页高速 SRAM，驱动 **640 × 360 GBR888** 真彩点阵屏并编写常驻 B 槽自制 BIOS。

![用同期表检查交流发电机的并网条件](https://cdn.modrinth.com/data/fB8IEdjj/images/a53210c96944f25c46846b81d9c84bbd7565e327.png)

## 从钢铁到电子与逆向研发

从原油蒸馏、裂解做到塑料，再拉制硅单晶、在洁净室里加工晶圆；同时为烟气洗涤、污水处理、尾矿库与备件检修留出空间。在逆向工程实验室挑战 **10 项独立研发课题**（储能电芯、IGBT、主轴、处理器、高速网络、四项工业工艺与高速内存总线），先看曲线调原型、再投真料验证。

## 可选联动与七本游戏内百科全书

选装 **Patchouli** 即可在游戏内获赠绿皮《工业基础入门》并自动解锁**全部七本中英双语手册**：《工业基础入门》、《高级工程师指南》（55 座设施 3D 投影与 10 大研发）、《PLC基础入门》、《PLC高阶控制指南》、《PLC编程：MI-C语言精通》、《PLC编程：MI-CISC语言精通》（204 条指令表）、《PLC编程：MI-RISC语言精通》（53 条指令表）。搭配 JEI / EMI 查配方与结构，Jade 看实时参数，机械动力接入轴功率。

[兼容说明](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.8.0/docs/compat.md) · [MI-P 选材与质检](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.8.0/docs/mi-p.md) · [PLC 示例](https://github.com/MuXue1230-owo/IndustrialContinuum/tree/v0.8.0/mi-plc/examples) · [图库](https://modrinth.com/mod/industrial-continuum/gallery) · [源码](https://github.com/MuXue1230-owo/IndustrialContinuum) · [问题反馈](https://github.com/MuXue1230-owo/IndustrialContinuum/issues)
