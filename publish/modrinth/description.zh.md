**Industrial Continuum（简称 InCon）**让你从一台手摇破碎台起步，亲手搭起一座钢厂。等到第一炉钢浇铸成形，你已经要考虑铁水往哪里送、炉渣怎么用，以及下一炉的热量从哪里来。

**Minecraft Java 1.21.1 · NeoForge 21.1.268+ (1.21.1) · Java 21**

客户端和服务端安装同一版本，无需其他前置模组。

[Player manual](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.7.0/docs/manual.en.md) · [中文玩家手册](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.7.0/docs/manual.md) · [Facility reference](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.7.0/docs/manual-reference.en.md) · [设施参考](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.7.0/docs/manual-reference.md)

## 首次游玩

1. **手摇出碎铁矿。** 工作台上排正中放木棍，中排放圆石、燧石、圆石，下排铺满圆石。手摇破碎台顶部留空，手持 1 份粗铁右击放入，再空手右击 **8 下**，捡起碎铁矿。

2. **搭砖砌熔炉。** 先烧 4 个铁锭做扳手。用原版熔炉和 7 块红砖块做控制器，另用 24 块红砖块搭 3×3×3 炉体。底层铺满，正面中央放控制器，中层和顶层中心留空。用扳手右击控制器成型。

3. **开炉炼铁。** 煤或木炭放燃料格，碎铁矿放原料格。升到 **1100 °C** 后约 10 秒就能收获铁锭。开局不用接电、编程或做研发。

## 钢厂怎样运转

高炉产出铁水、炉渣和煤气。铁水送去转炉炼钢，炉渣可以做水泥，煤气送进热风炉。把热风送回高炉，下一炉就能少用焦炭，更快出铁。

![高炉与两座热风炉](https://cdn.modrinth.com/data/fB8IEdjj/images/fa7425ad5e83a5e59b536dd54af4f845ad79cead.png)

## 供电与自动化

让蒸汽推动汽轮机，看同期表核对电压、频率和相位，再合闸并网。自动化可以从一台按液位启停的水泵开始，之后再用 PLC 协调传送带、机械臂和整条产线。厂区扩大后，把各条线的 PLC 与工厂中控配对。先在一条线上试车，再通过铜缆、光纤或无线网桥给其余产线更新程序。

![用同期表检查交流发电机的并网条件](https://cdn.modrinth.com/data/fB8IEdjj/images/a53210c96944f25c46846b81d9c84bbd7565e327.png)

## 从钢铁到电子工业

从原油蒸馏、裂解做到塑料，再拉制硅单晶，在洁净室里加工晶圆。规划厂区时也要给烟气洗涤、污水处理和尾矿存放留出位置，给轧机和高炉备好轧辊与炉衬。

在逆向工程实验室里，先改原型、看曲线，再用真材料打样。透平叶片浇不满，试着预热模具。超导线遇到重载就过热，看看能否重新分配冷却液。解决瓶颈后，再决定这条线更缺产能还是原料。

## 可选联动

Patchouli 提供游戏内手册，JEI 或 EMI 可查配方和结构，Jade 显示设备读数，机械动力可接入轴功率。

[兼容说明](https://github.com/MuXue1230-owo/IndustrialContinuum/blob/v0.7.0/docs/compat.md) · [PLC 示例](https://github.com/MuXue1230-owo/IndustrialContinuum/tree/v0.7.0/mi-plc/examples) · [图库](https://modrinth.com/mod/industrial-continuum/gallery) · [源码](https://github.com/MuXue1230-owo/IndustrialContinuum) · [问题反馈](https://github.com/MuXue1230-owo/IndustrialContinuum/issues)
