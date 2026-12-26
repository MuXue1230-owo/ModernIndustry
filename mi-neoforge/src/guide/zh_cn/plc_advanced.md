## factory mi:factory_controller 工厂中控、订单与事务

工厂中控在同款 CPU 下默认扫描与调用预算为普通 PLC 的 4 倍，自带订单簿、LIB 槽与 X0/X1 扩展槽，是整厂调度的核心。

### orders mi:inventory_sensor 订单簿与异步CALL

在工厂中控订单页输入 `mi:steel_plate 9 1 12`（物品 数量 优先级 期限分钟；`-编号` 删单）。`CALL("mi:...")` 在主线程执行并在**下一次扫描返回回执**，首次提交读到的 0 可能仍是上一轮旧值，务必先检 `OK` 再读字段：

```mixed
orders := CALL("mi:order_count");
IF orders.COUNT > 0 THEN
  head := CALL("mi:order_read", INDEX := 0);
  IF head.OK THEN
    need := head.REMAIN;
    due := head.DEADLINE;
  END_IF;
END_IF;
```

**核心数据接口速查**：

- 订单：`mi:order_count`、`mi:order_read(INDEX)`（按优先级与期限排序，返回 `ID`/`ITEM`/`QTY`/`REMAIN`/`DEADLINE`）、`mi:order_deliver(ID, QTY)`（返回 `OK`/`FINISHED`）。
- 配方与派单：`mi:recipe_query(ITEM, RECIPE)`、`mi:recipe_input(...)`（逐层展开配方树）、`mi:dispatch(DEVICE, RECIPE, QTY)`、`mi:item_id(ITEM)`。
- 运维与查询：`mi:device_status(DEVICE)`、`mi:energy_status(DEVICE)`、`mi:maintain(DEVICE, PART)`、`mi:inventory_count(DEVICE, ITEM)`。

**请求结果不明（`PLC_REQUEST_UNCONFIRMED`）核对**：报交途中掉电会锁定机箱防止重交。先断开触发输入，在收货中控订单栏输入 `?7`（替换为实际订单号）回车查看已交付、剩余与最近入账数，查完输入 `?` 回队列。改好启动条件后再点「已核对，复位」并单步复核。

### stock mi:inventory_sensor 库存两阶段预留与并发控制

**为什么不能「先查库存够不够，再直接派单」？** 当两台 PLC 同时查看同一仓库（剩 10 铁锭），两台都会读到「足够 8 块」，于是同时开工导致其中一台缺料卡死——这就是分布式系统经典的 **TOCTOU（检查与使用间竞态）**。

工业级解法是**带租约（TTL）的两阶段提交**：先调用 `mi:inventory_reserve`（默认 60 秒租约，到期自动释放防死锁，记账锁额不搬货），拿到 `r.ID` 后再原子提交 `mi:inventory_commit`（全有或全无取货），放弃则 `mi:inventory_release`。箱内放 20 铁锭、库存传感器名 `warehouse`，逐次单步观察 `stage`：

```mixed
VAR stage : INT; END_VAR
IF stage = 0 THEN
  r := CALL("mi:inventory_reserve", DEVICE := "warehouse", ITEM := "minecraft:iron_ingot", QTY := 3);
  IF r.OK THEN
    stage := 1;
  ELSIF r.ERR THEN
    stage := -1;
  END_IF;
END_IF;

IF stage = 1 THEN
  c := CALL("mi:inventory_commit", DEVICE := "warehouse", ID := r.ID);
  IF c.OK AND c.STATUS = 0 THEN
    stage := 2;
  ELSIF c.ERR OR c.STATUS <> 0 THEN
    stage := -2;
  END_IF;
END_IF;
```

- 第 1 步发出预留（箱内仍 20 个）；第 2 步拿到 `r.ID` 切至 `stage=1` 并提交，箱内剩 17 个、上方掉出 3 个；第 3 步确认 `c.OK` 且 `c.STATUS = 0` 进入 `stage=2` 不再重复取货。
- 仅限原机箱当次启动在同维度凭该 `ID` 提交；掉电或复位会清空 `stage`。

### mill mi:blast_furnace_controller 钢板线按单开炉

启用内置数据包 `mi_examples`（Industrial Continuum · 官方 PLC 示例程序包），把采掘、破碎、浮选、直接还原、电弧炉、连铸、平辊机架与飞剪接成产线，飞剪输出入专用空木桶并用库存传感器 `dock` 监测。

按以下分工装入四份官方程序并绑定实际设备：

- PLC 1 载入 `mining_pit_interlock`：绑定 `rig` 采掘机组与 `drain` 排水泵（授权排水，维护口备 4 截齿）。
- PLC 2 载入 `auto_maintenance`：绑定 `crusher` 颚式破碎机（备 2 耐磨钢颚板）。
- PLC 3 载入 `turbine_service`：绑定 `drive` 燃气轮机（备 16 高温合金叶片 + 8 铜线圈；双轮检修共 4 分钟，先充好储能维持加载器）。
- 工厂中控载入 `steel_orders`：绑定 `furnace` 电弧炉、`stand` 轧机机架（备 3 碳电极、1 平辊）与 `dock` 库存传感器。

在订单页输入 `mi:steel_plate 9 1 12`（提前 `LEAD` 默认 220 秒开炉）。**交付只登记数量不取走桶内钢板**：连下两张 9 张订单需桶内累计 18 张；换批请先停机、清桶再复位计数。

### tasks mi:ram_2 后台TASK与扫描预算

在稳定的 20 TPS 下，每秒逻辑周期约为 `每轮已用周期 × 20 ÷ 扫描间隔（刻）`（除以 100 万即 MHz）。空闲间隔不会累积为下一轮预算。

**实测 1 MHz 扫描**：给工厂中控装 RISC III、32 KiB ROM 与 64 KiB SRAM，烧录以下 ST：

```st
SCAN 1
sum := 0;
FOR i := 1 TO 1470 DO
    sum := sum + i;
END_FOR;
frames := frames + 1;
```

默认周期表下每轮耗 50,039 周期（约 1.001 MHz），中控默认上限 196,608 周期游刃有余；移到普通 PLC（默认上限 49,152）时需把循环上限降至 512，或拆分进跨扫描后台 **`TASK`** 分段推进，同时把紧急停泵/保护联锁保留在周期主程序中。同网另一台机箱可读 `line.SCAN_USED` 与 `line.SCAN_CAP`。

## room mi:factory_controller PLC机房与分级骨干网

单台工厂中控可统一配对管理 8 个分组共 **64 台普通 PLC**，先在单台试验机验证母片，再分级批量刷写与同帧联调。

### setup mi:factory_controller 64站配对与远程刷写

1. **制备母片**：在同架构试验 PLC 编译、烧录并单步验证主程序，取下该普通 ROM 放入中控的库槽 **`LIB`**（主槽仍放中控自己的程序；换片会停机，请提前安排）。
2. **副机三级授权**：在副机打开「机房配对」，核对中控标签与坐标，按需选择：
   - **仅允许手动管理**：允许中控在机房 UI 手动停机、刷写、单步与联调。
   - **允许当前程序刷写**：核对中控主程序指纹后，允许该程序经 `CALL` 自动刷写已停机副机（换主程序自动失效）。
   - **允许程序刷写及启停**：额外授予该主程序远程 `plc_start`/`plc_stop` 权限。
3. **分组与刷写**：在中控「PLC 机房」按 1–8 组管理副机，每次最多勾选 16 台。先「停机」再「刷写 ROM」：传输仅下发编译后的 `.mirm` 二进制（不带源码与调试表），各副机保留自己的设备绑定。新镜像自检通过后才替换旧片；中断时已成功副机不回滚，未完成副机保留旧片。跨 RISC/CISC 混编机房请在母片放入双架构 FAT 镜像。

### inspect mi:factory_controller 同帧联调与批量单步

先给两台停机副机烧录同一计数程序，回到中控打开「PLC 机房 → 联调」：

```st
VAR n : INT; END_VAR
n := n + 1;
```

1. **观察最多四项**：输入逗号分隔列表（如 `n, levels[2], in:rig.FLOODED, out:drain.RUN`；留空看硬件状态），每 10 刻采样一帧。`T` 是中控世界刻，`#` 是各副机自身扫描计数。`—` 表示无此项，`∅` 表示无有效输入，`!` 表示读数无效，长字符串截断至 47 字符。
2. **定基准比差异**：点「定基准」锁定当前帧，后续任何读数、状态或镜像变化会高亮琥珀色，缺项或故障标红；悬停对比基准值、PC、栈峰值与缺失输入；点「复制」导出整组制表符数据。
3. **批量单步**：回机房只勾选目标停机副机点「单步」并核对确认页。**单步会真实驱动外部设备且故障不回滚先前输出**，测试前务必确认产线安全。

### deploy mi:rom_2 主程序自动运维与启停

在断开危险负载的试验区，给中控 X0 装网卡、LIB 放母片，副机 `line` 授予「允许程序刷写及启停」。ST 与 C 均可驱动全自动刷写与启停状态机：

```st
SCAN 2
VAR stage : INT; END_VAR
s := CALL("mi:plc_status", DEVICE := "line");
IF s.OK AND s.CONTROL AND NOT s.TRANSFERRING AND NOT s.FAILED THEN
  IF stage = 0 AND NOT s.CURRENT AND NOT s.RUNNING THEN
    w := CALL("mi:plc_flash", DEVICE := "line");
    IF w.OK AND w.ACCEPTED THEN stage := 1; END_IF;
  ELSIF stage = 1 AND s.CURRENT AND NOT s.RUNNING THEN
    a := CALL("mi:plc_start", DEVICE := "line");
    IF a.OK AND a.RUNNING THEN stage := 2; END_IF;
  ELSIF stage = 2 AND s.RUNNING THEN
    b := CALL("mi:plc_stop", DEVICE := "line");
    IF b.OK AND NOT b.RUNNING THEN stage := 3; END_IF;
  END_IF;
END_IF;
```

**回执字段含义**：`OK` 通信成功、`CURRENT` 与母片一致、`ACCEPTED` 已入队、`TRANSFERRING` 队列忙、`RUNNING`/`FAULT`/`GROUP` 副机状态、`ENABLED` 有刷写权、`CONTROL` 有刷写及启停权、`RATE` 最慢链路字节/刻、`WIRELESS` 经无线为 1、`SENT`/`TOTAL`/`TICKS` 进度与耗时、`FAILED` 上次失败。C 语言对应 `mi_plc_status`/`flash`/`start`/`stop`。

### wiring mi:network_switch 铜缆、无线与光纤骨干

小型机房直接用数据线即可；大规模布线在控制器旁放**网口**（双插头沿连线贴机箱与骨干），直线铺骨干，转弯分叉放六面**交换机**，跨厂房换一对正对的**微波中继**或**高速无线网桥**（视距 256 格，不透光方块或未加载区块阻断）。

| 链路等级 | 每刻上限 | 组成设备与获取 |
|---|---:|---|
| 基础铜缆/无线 | 1 KiB/t | 数据线、基础网卡、铜缆网口/交换机/骨干、微波中继（工作台直做） |
| 高速无线网桥 | 4 KiB/t | 实验室网络课题通过无线验证后升级微波中继 |
| 高速光纤有线 | 8 KiB/t | 实验室网络课题通过有线验证后装配高速网卡/网口/交换机与光纤骨干 |

- 中控插高速网卡即可直连高速交换机/光纤；普通 PLC 贴外置高速网口。
- **木桶瓶颈法则**：整条通路受限于**最慢的一段**——哪怕混进一格普通数据线或铜缆，整路立刻降为 1 KiB/t。多任务同段共享带宽；无争用时耗时 = `ceil(镜像字节数 ÷ 每刻字节数) + 1` 刻（末刻校验写入）。

## spi mi:spi_analog_card SPI总线、网卡与键鼠

工厂中控独有 **X0 / X1** 两个扩展卡槽，每槽都是独立的 16 位 SPI 模式 0 主机（高位先行，时钟为 CPU 的 1/4，单帧 64 周期）。

### analog mi:spi_analog_card 模拟量卡ADC与PWM

**硬件窗口**：16 位寄存器基址 X0 = `0xF400`、X1 = `0xF800`（偏移 0 卡号、2 TX、4 RX、6 状态/写 1 清位、8 中断使能，IRQ 10/11）；32 位宽访问窗口为 `0xF500`/`0xF900`（步进 4 字节）。同槽同一扫描不要混用寄存器 TX 与 `CALL("mi:spi")`。

停机在 X0 装 **SPI 模拟量卡（`0x1101`）**（北侧红石输入、西侧红石 PWM 输出；X1 为南进东出，按世界坐标），在北侧放红石块、西侧铺红石粉，烧录：

```st
SCAN 1
v := CALL("mi:spi", SLOT := 0, FRAME := 4096);
p := CALL("mi:spi", SLOT := 0, FRAME := 8196);
d := CALL("mi:spi", SLOT := 0, FRAME := 14335);
```

- `0x0000` 读卡号；`0x1000`（4096）读 ADC（红石 0–15 × 273 = 0–4095）；`0x2nnn`（8192 + 2..4095）设 PWM 周期（刻）；`0x3nnn`（12288 + 0..4095）设占空比；`0x4000`/`0x5000` 回读周期与占空。
- 上例 `p=8196` 设 4 刻周期、`d=14335` 设半占空 2047，连续运行后西侧红石亮 2 刻灭 2 刻，停机或拔卡自动熄灭。

### datagram mi:network_card 双中控网卡数据报通信

普通网卡（`0x2101`）与高速网卡（`0x2102`）除用于机房状态查询（`0x1000` 速率、`0x2000` 成员数、`0x3000` 待写数、`0x4000/5000` 已发字节低高半字）外，还支持两台中控间收发最长 **256 字节**的原始数据报（每端 4 包接收 FIFO）：

| 16 位帧 | C 常量 | 作用 |
|---|---|---|
| `0x6nnn` / `0x7nnn` | `MI_NIC_ADDRESS` / `MI_NIC_PEER` | 设本机/对端 12 位地址（1–4095，0 停用；改址清缓存） |
| `0x80bb` | `MI_NIC_PUSH` | 向待发包追加 1 字节，返回当前长度 |
| `0x9000` / `0xd000` | `MI_NIC_SEND` / `MI_NIC_ABORT` | 发送整包（返 0 未交付且保留缓冲）/ 放弃待发包 |
| `0xa000` / `0xb000` | `MI_NIC_LENGTH` / `MI_NIC_POP` | 查队首剩余字节数 / 弹出 1 字节 |
| `0xc000` / `0xe000` | `MI_NIC_DROP` / `MI_NIC_COUNT` | 丢弃队首余部 / 查排队包数（0–4） |

例：甲发 `0x6001`、`0x7002`，乙发 `0x6002`、`0x7001`；甲推 `0x8000`、`0x80ff` 后发 `0x9000`（返 2），乙查 `0xa000` 并两次 `0xb000` 读出 0 与 255。发送返 0 时排查断线/满队后**直接重发 `0x9000`**，不要重复压入字节。数据报不授予对方远程刷写或启停权。

### protocol mi:network_card 数据报协议：分帧与重传

网卡原生只提供「尽力而为、上限 256 字节」的数据报；要跨多座厂房搭建可靠的工业 SCADA 通信，请按经典分层协议思想自己封装一层轻量帧：

- **推荐帧结构**：`[魔数 0xA5, 类型, 序号 seq, 长度 len, 负载..., 异或校验 xor]`。
- **幂等去重与确认（ACK）**：接收端记住 `last_seq`，收到相同 `seq` 只重回 ACK 而不重复执行「发料/报交」，彻底消除无线抖动导致的重复扣料。
- **流控与重传状态机**：发送端切到 `WAIT_ACK` 并计超时拍；`MI_NIC_SEND` 返回 0 时待发包仍在网卡缓冲中，直接重发 `0x9000` 即可；超时未收 ACK 才上报断链报警。
- **可运行非阻塞发包状态机（C）**：每轮扫描仅推 1 字节 SPI 帧（`step 0..5` 依次推魔数、类型、序号、长度、负载、XOR 校验，`step 6` 发 `MI_NIC_SEND`），绝不阻塞同机其他安全联锁：

```c
#include <miplcstd.h>
#include <stdint.h>
MI_SCAN(2);

static uint8_t seq, step, payload;

void scan(void) {
    if (step == 0) {
        if (!mi_valid("tank.LEVEL")) return;
        payload = (uint8_t)(mi_read_i32("tank.LEVEL") >> 8);
    }
    if (step < 6) {
        uint8_t c = (uint8_t)(0xA5 ^ 1 ^ seq ^ 1 ^ payload);
        uint8_t b = step == 0 ? 0xA5 : step == 1 ? 1 : step == 2 ? seq
                  : step == 3 ? 1 : step == 4 ? payload : c;
        if (mi_spi(0, MI_NIC_PUSH | b).ok) step++;
    } else {
        mi_spi_reply r = mi_spi(0, MI_NIC_SEND);
        if (r.ok && r.rx > 0) { step = 0; seq++; }
    }
}
```

### keyboard mi:spi_hid_card 键鼠卡与B槽拦截驱动

把 **SPI 键鼠卡（`0x3101`）**插进工厂中控 X0，装 RISC II、64 KiB SRAM、32 KiB 主片与 32 KiB B 槽 ROM，点阵屏背面紧贴中控。

**原厂 BIOS 不接管键鼠**。必须由 B 槽自制固件登记输入服务，方可在放大屏幕后看到「接入键鼠」按钮。先往主 ROM 烧录下方 ST（只认按下 B 键，码 `0x1042 = 4162`）：

```st
SCAN 1
v := CALL("mi:spi", SLOT := 0, FRAME := 4096);
IF v.OK AND NOT v.BUSY AND v.RX = 4162 THEN
    seen := 1;
END_IF;
```

再切「BIOS」选 C，烧录下页完整 B 槽驱动（开机登记 X0/X1，运行期把 A 键 65 的按下/松开实时改写为 B 键 66）：

@example boot-input.c

启动后右击点阵屏点「接入键鼠」，轻按 **A**，按 **Ctrl+Alt+Z** 释放并 Esc 关屏，查看变量 `seen` 应变为 1！

**HID 帧与安全规则**：

- `0x1000`（`MI_HID_POP`）弹出一项边沿事件（高 4 位：1 按下、2 松开、3 鼠标键变更、4 纵滚轮、5 横滚轮、6000 全释放、6001 64 项队列溢出重同步）；`0x2000` 状态（位 15 已接入、位 14 溢出、低 8 位余量）；`0x3000+键号` 查 GLFW 键是否按住；`0x4000` 鼠标按键掩码（左 1/右 2/中 4）；`0x5000`/`0x6000` 读鼠标 X（0–639）/ Y（0–359）。
- 屏幕底部提供模拟 **Win** 锁存、**Alt+Tab**、**Ctrl+Alt+Del** 键；接入时 Esc 也发给客机，同一机箱仅限 1 人操作，切窗或离开 8 格自动释放。**切勿输入真实密码**。
- 输入服务每次从空的 256 字节栈起步，限 `min(8192, 扫描预算)` 周期，仅能读一次卡并调一次 `mi_bios_input_reply`。

## bios mi:dot_matrix_display 点阵屏、GBR888与BIOS

接管 640×360 点阵屏的单色共享显存与真彩 GBR888 直出，编写可插拔 B 槽启动、诊断、冷启动通信与常驻固件。

### mono mi:dot_matrix_display 单色显存与滚屏日志

原厂单色显存占 28,800 B（每行 80 B，位 0 靠左），通过 `mi_screen`（`0` BIOS 页、`1` 40×22 终端、`2` 清屏画布）、`mi_print`/`mi_putc`、`mi_pixel`/`mi_hline` 提交（每轮上限 256 事件字节：1 字符占 1 格，切页/打点/画线各占 8 格）。烧录下页 `scroll.c` 观察 A–Z 滚屏（ASCII 字库，换行码 10 滚动、回车码 13 覆盖行首）：

@example scroll.c

**直接访问双段共享显存**：读四个只读 32 位寄存器 `0xF040`/`0xF044`（第一段基址/长度）与 `0xF048`/`0xF04C`（第二段基址/长度），验证总长为 28,800 后，按 `p = y * 80 + (x >> 3)` 与位掩码 `1 << (x & 7)` 读写即可。栈自 `0xC000` 向下生长，若栈溢出碰到低区显存，屏幕底边会出现条纹，请立即停机查 `PUSH`/`POP` 配对。

### gbr mi:dot_matrix_display 真彩GBR888直出显存

原厂 BIOS 永远只用单色。要在 640×360 点阵屏点亮 24 位真彩色，给备用 PLC 或中控装 RISC III、≥ 1 MiB SRAM、空白 B 片与点阵屏（主槽可留空），选 BIOS + C 烧录下页完整程序：

@example boot-gbr.c

- **像素布局**：从 `MI_VIDEO_BASE`（物理地址）起连续排列 `640 × 360 × 3 = 691,200` 字节，每像素依次为 **绿（G）、蓝（B）、红（R）** 三个无符号字节，坐标 `(x, y)` 偏移 `1920 * y + 3 * x`（纯红写 `0, 0, 255`）。
- **`MI_VIDEO_FORMAT` 模式**：`0` 交回 BIOS、`1` 单色直出（80 B/行）、`2` GBR888 真彩、`3` 关闭输出（填帧期间可先关屏，填完再开）。
- 示例利用 4 KiB MMU 窗口填充首行，再用主板 DMA 复制后续 359 行，屏幕上方呈现绿/蓝/红等八色彩条，下方呈现黑→白灰阶。若开启显示 IOMMU 且某页不可读，触发 IRQ 13 并显示黑屏。停机取下 B 片立即恢复原厂单色。

### custom mi:rom_1 自制BIOS、诊断屏与服务表

普通 PLC 与工厂中控的 **B 槽**都可安装自制启动固件（文件头写 `#@target bios`），支持 C、RISC ASM 或 CISC ASM。烧录下页 `boot.c` 验证冷启动内存自检（64 KiB 放行并显 `SRAM OK`；把 `65536` 改 `131072` 触发 `BIOS_HOLD 64` 拦截主片）：

@example boot.c

**定制诊断屏**：在 BIOS 编辑器点「诊断示例」载入当前 CPU 完整汇编。`main` 把 `debug_console` 地址传给服务 24（RISC 用 `R0` + `SVC #24`，CISC 用 `AX/EAX` + `INT 24`）后 `HLT`；把 `debug_console` 里设起始行的 `13` 改为 `14` 即可调整滚屏区，代码与只读数据须留在 `0x1000–0x3FFF`。

**全部 BIOS 服务号速查（十进制）**：

- `16` 写 1 字符字节（10 换行/13 回车/8 退格/9 制表/12 清终端）；`18` 绘图命令（0–2 切页、3–4 亮灭点、5–6 亮灭横线）。
- `19`/`20`/`29` 依次读恢复片 / 主片 / 普通 LIB 镜像第 `i` 字节（越界返 -1）。
- `21` 读硬件信息（0 架构、1 位宽、2 FPU、3 本片容量、4 可用 RAM、5 NVRAM、6 恢复片长、7 扩展卡掩码、8 总 RAM、9 显存长、10 主片容量、11 主片长、12 LIB 长、13 当前指令位宽、14–15 输入槽号与请求帧）。
- `22`/`25` 登记/应答键鼠输入服务；`23` 非零停在 POST（`BIOS_HOLD`）；`24` 登记显示例程；`30`/`31` 设主片交接保留 SRAM 区（`mi_bios_keep`）。
- 显示例程专用地址：`0xE000–0xE004`（连接/调试开关/空页）、`0xE100`（事件队列）、`0xE806–0xE807`（高低区页数和 225）、`0xF040`（写 1 映射 `0x4000–0xB07F` 光栅显存）。

### preboot mi:network_card 双机冷启动互发数据

两台工厂中控（甲 RISC II、乙 CISC III）各装 64 KiB SRAM、32 KiB 主片、X0 普通网卡与 X1 模拟量卡，经数据线与基础交换机互连；甲北侧接点阵屏、南侧放红石块，乙南侧留空。

先分别把下页 `boot-loader.c` 烧进两台主片并各复制一份到本机 LIB（保持普通片）：

@example boot-loader.c

断开供电并拆下 UPS 让两台彻底掉电，装 32 KiB 空 B 片，烧录下页 `boot-link.c`（甲留 `LOCAL 1`，乙改 `LOCAL 2`）再同时上电：

@example boot-link.c

甲发 `4D 49 00 FF`，乙加一回送 `4E 4A`，双方把结果与 ADC 写进 `0x10000` 并调 `mi_bios_keep(0x10000, 4)` 移交主片。各单步一次：甲得 `reply=20042, sample=4095`，乙得 `reply=19785, sample=0`。拔线冷启动则甲停 `BIOS_HOLD 2`、乙停 `BIOS_HOLD 3`；未决 SPI 存档重载会报 `BIOS_INTERRUPTED`。

### takeover mi:cpu_1 常驻固件与三种交接

通过写主板控制寄存器 `MI_BOARD_CONTROL`（`0xF390`），B 槽固件可灵活控制主板移交行为：

- **默认交接（0）**：返回或 `HLT` 放行主片，仅保留 `mi_bios_keep` 指定的单一连续区。
- **仅保留时钟（`MI_KEEP_CLOCK = 4`）**：先设 `MI_CPU_HZ`，再写 `MI_KEEP_CLOCK`——主片从首轮起享受高频预算，且自身全局变量初值不受破坏（见下页 `boot-clock.c`）。
- **整板交接（`MI_KEEP_BOARD = 2`，优先级高于仅留时钟）**：主片继承完整 IVT、SRAM、NVRAM、页表、桥寄存器与外设状态，但会跳过常规清零并覆盖主片初值，双方须约定好内存布局。
- **常驻模式（`MI_RESIDENT = 1`）**：上电后即使无主片也在 B 槽持续跨刻执行，`HLT` 仍留在 B 片，`WFI` 等待外设中断；要放行须在中断外清零常驻位再 `HLT`。若误入死循环，断载停机拔出 B 片即恢复。
- **RAM 链式加载**：向已赋予 `X` 权限的 RAM 页写入匹配目标 CPU 的纯机器码（注意 `.mirm` 带文件头，不可直接跳到文件头 0 偏移），再跳转到对齐入口执行。

@example boot-clock.c

## board mi:ram_64m 分页SRAM、调频、DMA与中断

全面掌握 0.8.0 主板桥寄存器 `0xF300–0xF3AC`、MMU/IOMMU 分页、16 MHz 调频、DMA 搬运与完整片上外设。

### last_page mi:ram_1m MMU分页与256MiB寻址

CPU 普通指针仍为 24 位（CISC II 为 16 位），低区 `0x8000–0xBFFF`（16 KiB）与旧扩展区 `0x10000–0xAFFFF`（640 KiB）构成传统 656 KiB 直访区；完整高达 **256 MiB** 的物理 SRAM 线性起点在 `MI_RAM_BASE = 0x10000000`（绝不可把物理地址强转 C 指针，必须通过 MMU 页表映射或 DMA 访问）。

在备用 RISC III 装 1 MiB（或 4×64 MiB）高速 SRAM，烧录下页 `clock-page.c` 单步两次：

@example clock-page.c

程序先向 `MI_CPU_HZ` 写入上限 16 MHz，再把页表放在 `0x9000`、虚拟窗口 `0xA000` 映射到物理 SRAM 最后 4 KiB 并赋予 `R | W`，最后写 `MI_PAGE_COUNT = 1` 启用（写 `0` 关闭）。访问 `0xAFFC` 即读写 256 MiB 末端最后一字！

**手算一次 4 KiB 虚拟地址翻译与等待周期墙**：

- **地址翻译实算**：设 `MI_PAGE_TABLE = 0x9000`、`MI_PAGE_FIRST = 0xA000`、`MI_PAGE_COUNT = 1`，并在 `0x9000` 写入 32 位页表项 **`0x100FF003`**（即 1 MiB 物理内存最后 1 页基址 `0x100FF000` 加上权限 `R=1 | W=2`）。此时 CPU 读虚拟地址 **`0xA3FC`**：
  1. 落在 `[0xA000, 0xB000)` 内 → 页号 `idx = (0xA3FC - 0xA000) >> 12 = 0`，页内偏移 `off = 0xA3FC & 0xFFF = 0x3FC`。
  2. 查表 `PTE[0] = 0x100FF003` → 检查读权限 `bit 0 == 1` 通过！
  3. 拼出真实物理地址 `(0x100FF003 & ~0xFFF) | 0x3FC =` **`0x100FF3FC`**！
先向 `MI_CPU_HZ` 写入 `mi_reg_read(MI_CPU_RATED)`（实装芯片额定频率，寄存器 `0xF398`）。记录 `POWER` 与 `TEMP`，再试 `MI_CPU_MAX`。超频会升压，功耗和发热随之增加。超过 85 °C 后扫描预算减半，先检查冷却再继续调频。写 0 恢复默认周期表。

- **时钟与「内存墙」手算**：I/II/III 级最高频率 **1 / 4 / 16 MHz**，设频后扫描预算 = `频率 × 扫描间隔 ÷ 20`（写 0 恢复出厂表）。每个 SRAM 传输节拍额外等待 = `max(0, ceil(CPU频率 ÷ 最慢SRAM频率) - 1)`：如果 16 MHz CPU 仍插着 1 MHz 旧条，每次访存多罚 **`15` 个等待周期**（1 拍变 16 拍，访存暴慢 16 倍！）；换成 16 MHz 64 MiB SRAM 后等待骤降至 **0 周期**！这就是计算机体系结构里著名的「内存墙」。

### bridge mi:plc_backplane 主板桥与IOMMU全表

`0xF300–0xF3AC` 全为小端 32 位寄存器（CISC II 分两次半字写时须**先写低半字再写高半字提交**）：

- **`0xF300` CPU MMU / `0xF310` Copy / `0xF320` Display / `0xF330` X0 / `0xF340` X1**：每域占 3 个寄存器（+0 物理页表基址、+4 虚拟窗口起点、+8 页数 0..65536）。每项 4 字节 PTE = `4 KiB 物理页基址 | R(1) | W(2) | X(4)`，页数最后写。设备 IOMMU 未启用时直访物理地址；启用后严禁越界。
- **`0xF350` `MI_FAULT_ADDR` / `0xF354` `MI_FAULT_INFO`**：故障原因低字节 1 越界 / 2 页表 / 3 权限 / 4 未映射；次字节 1 读 / 2 写 / 4 取指；高半字 0 CPU / 1 Copy / 2 Display / 3 X0 / 4 X1。
- **`0xF358` `MI_EPC` / `0xF35C` `MI_SERVICE`**：访问异常（物理 IVT `0x10` 向量 4）时 EPC 指向出错指令，修复页表后 `IRET` 重试；自定义同步服务（物理 IVT `0x14` 向量 5）EPC 指向下一条指令。
- **`0xF360–0xF36C` DMA 引擎**：依次写 `SRC`、`DST`、`DESC`（1..4096 字节复制，或 `MI_DMA_X0/X1_TX/RX` 搬单 16 位 SPI 帧），最后写 `GO` 触发；读 `GO` 得 1 成功、2 失败，触发 IRQ 12（完成）/ 13（故障）。
- **`0xF370–0xF3AC`**：显示格式/基址、CPU 时钟/上限/RAM 频率/总容量、控制字/面板引脚、以及 4 槽只读介质长度（物理窗口 `0x01000000` 主片、`0x01040000` LIB、`0x01080000` B 片、`0x010C0000` 恢复片）。

### peripherals mi:data_cable 物理地址图、IVT与片上外设

**完整 24 位物理地址空间**：

- `0x000000–0x00003F` IVT（16 个 4 字节向量）；`0x000040–0x0007FF` 内置 BIOS；`0x000800–0x000FFF` 掩膜 ROM；`0x001000–0x007FFF` 主用户 ROM（扩展 ROM `0x0B0000–0x0FFFFF`）。
- `0x008000–0x00BFFF` 低区 SRAM（16 KiB，栈自 `0xC000` 向下生长）；`0x00C000–0x00DFFF` NVRAM 保持区（最多 8 KiB）；`0x010000–0x0AFFFF` 传统扩展 SRAM（640 KiB）。
- `0x00E000–0x00E7FF` 512 路输入槽（4 B/槽）；`0x00E800–0x00EFFF` 512 路输出槽（4 B/槽）。
- `0x00F000–0x00F0FF` 系统区（含中断控制器 `0xF020 MASK`、`0xF024 PENDING` 及显存双段 `0xF040–0xF04C`）；`0x00F100` 邮箱；`0x00F200` 探针。
- **`0x00F240` 32 位 GPIO（IRQ 6）**：+0 方向、+4 引脚读、+8 输出锁存、+12 置位、+16 清位、+20 中断使能、+24 上升沿、+28 下降沿、+32 写 1 清挂起。
- **`0x00F280` 双路 32 位倒计时器（IRQ 7）**：每路 16 字节（+0 计数、+4 重载、+8 控制位 0 使能/1 周期/2 开中断、+12 到期写 1 清）。
- **`0x00F2C0` 8N1 UART（16 B FIFO，RX IRQ 8 / TX IRQ 9）**：+0 数据、+4 状态、+8 使能、+12 分频（每帧 `divisor×10` 周期）、+16 中断使能、+20 事件写 1 清。

中断优先级顺序（向量 0 RESET、4 FAULT、5 SVC 走同步路径）：`2 > 1 > 3 > 6(GPIO) > 7(Timer) > 8(UART RX) > 9(UART TX) > 10(X0) > 11(X1) > 12(DMA) > 13(IO Fault) > 14 > 15`。

### os_arch mi:risc_cpu_3 虚拟内存、缺页与内核引导

具备 MMU、IOMMU、DMA、中断向量表与常驻 B 槽后，工厂中控已经是一台完整的裸机计算机，足以实践操作系统的四大核心机制：

1. **4 KiB 分页地址翻译原理**：当虚拟地址 `va` 落在 CPU 窗口 `[FIRST, FIRST + COUNT × 4096)` 内，硬件拆出页号 `idx = (va - FIRST) >> 12` 与页内偏移 `off = va & 0xFFF`，查物理页表第 `idx` 项 `pte = MEM[TABLE + idx × 4]`，核对 `R/W/X` 权限后拼出真实物理地址 `(pte & ~0xFFF) | off`。
2. **IOMMU 硬件沙箱隔离**：启用 `MI_IOMMU_DISPLAY` 或 `MI_IOMMU_COPY` 后，显卡与 DMA 控制器只能访问授权窗口内的页，即使某段驱动写错地址也无法破坏核心数据区，故障直接触发中断 13 并把凶手与地址写进 `MI_FAULT_INFO` / `MI_FAULT_ADDR`。
3. **缺页异常（Demand Paging）恢复闭环**：把故障例程入口写进物理 IVT `0x10`（向量 4），确保该例程代码页始终保有 `X` 权限且栈可读可写。捕获未映射异常时，读取 `MI_FAULT_ADDR` 分配空闲物理页填表，再执行 `IRET` 回到 `MI_EPC` 重试原指令！
4. **RAM 链式引导器（Bootloader）**：常驻 B 槽固件可直接经只读物理窗口 `MI_MEDIA_LIB`（`0x01040000`）或网卡数据报读入自编内核载荷，核对校验和后用 DMA 搬入带 `R | W | X` 权限的物理 SRAM 页，清零 BSS、设好栈顶与 IVT，最后跳向对齐入口移交控制权。

## tooling mi:program_card 实验台联动与离线工程

用 PLC 批量自动跑实验台虚拟仿真，并结合 `mi-plc-cli.jar` 与 VS Code 扩展完成离线编译、64 站联调与存档迁移。

### lab mi:reverse_engineering_lab_controller 用PLC自动驱动实验台

将已立项的逆向工程实验室命名 `bench` 并接入数据网，每刻最多触发 1 次虚拟试验（完全免料，写 0 停测；实体验证仍须在工作台手动确认）：

```st
SCAN 2
VAR
  run_id : INT;
  fault_step : INT;
  observed : INT;
END_VAR
bench.LAB_TEST := 1;
run_id := bench.LAB_RUN;
fault_step := bench.LAB_STEP;
observed := bench.LAB_VALUE;
```

等 `LAB_RUN` 递增后读 `LAB_PASS`、`LAB_STEP`（首次越限拍）、`LAB_PROBE`、`LAB_METRIC` 与 `LAB_VALUE`（电芯端压按半单位记，136 即 68）。

**全部 30 个工况编号 (`LAB_TEST`)**：

- 1–3 电芯、4–6 IGBT、7–9 主轴（各依次标准/省料/高吞吐）。
- 10–13 处理器（10 II 标、11 III 标、12 II 省、13 III 省）；14–15 网络（有线/无线）。
- 16–18 叶片精铸、19–21 橡胶聚合、22–24 超导线、25–27 电炉灰（各标/省/快）。
- 28–30 内存总线（1 / 8 / 64 MiB；指标 32–35 依次为采样余量、传输字数、热量、布线）。工业指标 16–31 依次对应四课题各自的 4 个探针。

### cli mi:rom_2 离线CLI、64站与VSCode

从 GitHub Release 下载 `mi-plc-cli.jar`（Java 21 独立运行，放在游戏目录外），常用命令：

- `build` / `check` / `verify`：编译单架构或 `--cpu "risc_2,cisc_2"` 双架构 FAT `.mirm`，支持 `--pack` 数据包、`--lib`、`--header`、`-I`、`--module` 汇编模块与 `--map` 符号表。
- `test` / `simulate` / `asm` / `disasm`：脱离 Minecraft 断言输入输出（中文用 `--expect-text-file`）、查看生成汇编、测周期与功耗，或加 `--ram`、`--x0`/`--x1`、`--main-rom`/`--lib-rom`/`--rescue-rom` 离线验证 B 槽自制 BIOS（检查 `@HOLD`/`@CPU_HZ`/`@VIDEO_FORMAT`/`@INPUT_MASK`/`@PC`）。
- `cluster rack.micluster`：单条命令拉起 **64 台独立虚拟 PLC**，逐刻断言标量连线、输入、变量与中文字符串！
- `bios-example <cpu>`：导出与游戏内「诊断示例」完全一致的汇编源码。
- `world-check` / `migrate`：只读预检并安全把 0.4.x 旧世界迁移到新目录。
- 安装 VS Code 扩展 **Industrial Continuum PLC**，可享语法高亮、F12 跳头文件、实时检查、一键单测与直接编译 ROM。
