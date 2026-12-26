## c mi:programmable_controller 零基础 MI-C 语言核心
从零行编程经验起步，逐节掌握变量、运算陷阱、流程控制、硬件位运算、函数调用与定宽数据模型。

### scan mi:water_pump 第一份 C 程序与扫描周期
在编辑器选择 **C**，保留 `#!MI-PLC 2` 与 `#@language c` 文件头。与桌面电脑上「从头跑到尾就退出」的程序不同，MI-C 运行在独立（freestanding）工业裸机上，控制器每隔 `MI_SCAN(n)` 刻（默认 1 刻，范围 `1..20`）自动调用一次 `void scan(void)`（也接受 `int main(void)`）：

1. **输入采样快照**：进入 `scan()` 前，控制器把全部相连设备的读数一次性锁存，保证本轮内多次读取同一测点数值一致。
2. **输出统一提交**：`mi_write*` 先写入影子输出表，`scan()` 正常返回后一次性驱动真实设备；若中途除零或越界停机，本轮不提交错误输出。
3. **必备安全习惯**：所有测点名必须是字符串字面量，读任何外部设备前务必先用 `mi_valid("设备.测点")` 确认在线。悬停下页波形可核对 8 次扫描：

@example drain.c

### vars_ops mi:program_card 变量、表达式与整数除法陷阱
在 C 语言里，每个变量使用前必须声明**类型**与**名称**，每条语句以分号 `;` 结尾（`//` 单行注释，`/* ... */` 多行注释）：

- **常见新手第一坑——整数除法截断**：两个 `int` 相除直接丢掉小数！`3 / 4` 的结果是 **`0`** 而不是 `0.75`。要得到百分比，要么先乘后除 `(level * 100) / capacity`（注意防溢出），要么把其中一个显式强转成浮点 `(float)level / (float)capacity`。
- **取余 `%` 与复合赋值**：`x % 8` 求余数（仅限整数）；`n += 5` 等价 `n = n + 5`；`n++` 自增 1。
- **关系与短路逻辑**：`==` 判断相等（**切勿把 `==` 误写成赋值 `=`**！），`!=` 不等，`&&` 与、`||` 或、`!` 非。`&&` 左侧为假时右侧根本不执行——所以 `mi_valid("a.X") && mi_read_bool("a.X")` 在断线时绝对安全。

```c
#include <miplcstd.h>
MI_SCAN(4);

int pct_int;
float ratio_f;

void scan(void) {
    if (!mi_valid("tank.LEVEL")) return;
    int lvl = mi_read_i32("tank.LEVEL");
    pct_int = (lvl * 100) / 16000;
    ratio_f = (float)lvl / 16000.0f;
    mi_write_bool("pump.RUN", pct_int < 25);
}
```

### control_flow mi:sync_check_relay 分支、switch 与看门狗安全循环
- **`if / else if / else`**：条件非零即真、零即假；多行代码块用花括号 `{ ... }` 包起来。
- **`switch (expr)`**：按整型常量分派状态机，每个分支末尾务必写 **`break;`**，否则会顺延贯穿（fallthrough）执行下一个 `case`！始终加 `default:` 处理未知态。
- **循环与看门狗**：`for (int i = 0; i < N; i++)`、`while (cond)`、`do { ... } while (cond);` 支持 `break` 跳出和 `continue` 跳过本轮。**工业铁律**：绝不在 `scan()` 里写等待外部信号的 `while (!ready) {}`——传感器未到会直接耗光本轮周期触发看门狗停机！所有等待都应通过静态变量跨扫描轮询。

```c
#include <miplcstd.h>
MI_SCAN(2);

static int step;
int sum_out;

void scan(void) {
    int acc = 0;
    for (int i = 1; i <= 10; i++) {
        if (i == 5) continue;
        acc += i;
    }
    sum_out = acc;
    switch (step) {
        case 0: mi_write_bool("fan.RUN", false); step = 1; break;
        case 1: mi_write_bool("fan.RUN", true);  step = 0; break;
        default: step = 0; break;
    }
}
```

### bitwise mi:integrated_circuit 嵌入式灵魂：位运算与寄存器解包
硬件寄存器、状态字与事件包都把多个开关和小字段压进一个 16/32 位整数里。熟练掌握位运算是从入门迈向硬件工程师的分水岭：

| 运算 | 写法 | 典型硬件用途 |
|---|---|---|
| 按位与 `&` | `reg & 0xFF` | 掩码提取低 8 位；测试第 `k` 位 `(reg & (1u << k)) != 0` |
| 按位或 `|` | `reg |= (1u << k)` | 原子把第 `k` 位置 `1`，不碰其余位 |
| 取反与清零 `~` | `reg &= ~(1u << k)` | 原子把第 `k` 位清 `0` |
| 异或 `^` | `reg ^= (1u << k)` | 翻转第 `k` 位；或计算校验和 |
| 左移/右移 `<< >>` | `val >> 12` | 无符号右移提取高位字段；左移 `k` 相当于乘 `2^k` |

**手算拆包实例**：假设读主板故障寄存器 `MI_FAULT_INFO` 得到 `0x00020103`。按手册定义：低字节 `info & 0xFF = 0x03`（权限错）；次字节 `(info >> 8) & 0xFF = 0x01`（读操作）；高半字 `info >> 16 = 0x0002`（显示器域出错）——一行位运算瞬间破案！

```c
#include <miplcstd.h>
#include <stdint.h>
MI_SCAN(2);

uint32_t fault_code, fault_op, fault_domain;

void scan(void) {
    uint32_t info = mi_reg_read(MI_FAULT_INFO);
    fault_code   = info & 0xFFu;
    fault_op     = (info >> 8) & 0xFFu;
    fault_domain = info >> 16;
}
```

### functions mi:program_card 函数、值传递与栈帧安全
把重复逻辑拆成带参数和返回值的函数，是构建大工程的基础：

- **声明与定义**：被调函数写在调用方前面，或在文件顶部写原型 `static int clamp_i(int v, int lo, int hi);`。只在当前文件使用的辅助函数一律加 **`static`**，既防命名冲突又方便编译器内联。
- **按值传递**：调用 `f(x)` 时会把 `x` 复制一份传进去，函数内改形参**绝不会**改外部的 `x`。需要函数修改调用方变量或大结构体时，请看下一章的指针 `&x`。
- **嵌入式栈深警戒**：每次函数调用都会把返回地址和局部变量压进从 `0xC000` 向下生长的栈。避免深层递归，也不要在函数内声明几千字节的局部数组。

```c
#include <miplcstd.h>
MI_SCAN(2);

static int clamp_i(int v, int lo, int hi) {
    if (v < lo) return lo;
    if (v > hi) return hi;
    return v;
}

void scan(void) {
    int raw = mi_valid("kiln.TEMP") ? mi_read_i32("kiln.TEMP") : 0;
    int pct = clamp_i((raw - 200) / 10, 0, 100);
    mi_write_i32("valve.OPEN", pct);
}
```

### types mi:integrated_circuit 独立数据模型、对齐与溢出
MI-C 在全部五款 RISC/CISC CPU 上采用统一小端定宽数据模型：

| 类型 | 字节数 | 说明与对齐边界 |
|---|---:|---|
| `_Bool`、`char` | 1 | `char` 默认**无符号**（`0..255`）；有符号字节写 `int8_t` / `signed char` |
| `short`、`uint16_t` | 2 | 16 位小端整数，2 字节对齐 |
| `int`、`long`、`enum` | 4 | 32 位补码整数（`-2147483648..2147483647`），4 字节对齐 |
| `float` | 4 | IEEE 754 binary32 单精度浮点，无 FPU 机型自动软浮点 |
| 指针（`T *`） | 4 | 客户机总线地址（普通 24 位，CISC II 为 16 位） |

**不支持的特性**：`double`、`long long`、变长数组（VLA）、函数指针与 `malloc`/`free` 动态堆。需要精确位宽时一律包含 `<stdint.h>` 并使用 `uint8_t`、`int16_t`、`uint32_t`。

## memory mi:ram_1m 指针、数组、结构体与内存模型
彻底攻克 C 语言最核心也最容易卡壳的指针、数组退化、结构体对齐、联合体位操作与 `volatile`。

### pointers mi:ram_1m 从零吃透指针：地址、& 与 *
忘记教科书绕口令，用一句话彻底看懂指针：**内存是一排按字节编号的格子，指针变量里存的就是某个格子的门牌号（总线地址）**。

- **`&x`（取地址）**：问「变量 `x` 住在几号门牌？」（例如 `0x8020`）。
- **`int *p = &x;`**：声明指针 `p` 记住门牌 `0x8020`。
- **`*p = 99;`（解引用）**：顺着门牌 `0x8020` 走过去，把格子里的内容直接改成 `99`！
- **指针算术**：若 `p` 是 `uint32_t *`（指向 4 字节整数）且值为 `0x8020`，则 **`p + 1` 的值是 `0x8024`（加 `sizeof(*p)` = 4 字节）**，恰好指向下一只 32 位整数！
- **`const` 保护与 `NULL`**：只读入参写 `const int *p` 防止误写；使用可能为空的指针前先判 `if (!p) return;`。

```c
#include <miplcstd.h>
MI_SCAN(2);

static void swap_i(int *a, int *b) {
    int tmp = *a;
    *a = *b;
    *b = tmp;
}

int lo_v, hi_v;

void scan(void) {
    lo_v = mi_valid("a.TEMP") ? mi_read_i32("a.TEMP") : 0;
    hi_v = mi_valid("b.TEMP") ? mi_read_i32("b.TEMP") : 0;
    if (lo_v > hi_v) swap_i(&lo_v, &hi_v);
}
```

### arrays_str mi:ram_1m 数组退化、越界与 C 字符串
- **数组与指针的关系**：`uint16_t buf[8];` 在内存中连续占 `8 × 2 = 16` 字节，`buf[i]` 完全等价于 `*(buf + i)`。已知长度的数组访问受编译器下标检查保护；一旦把数组传给函数形参 `const uint16_t *p`，数组就会「退化」成裸指针，**必须同时传入长度 `int n`** 并手写边界判断！
- **C 字符串**：本质是以空字符 `'\0'`（数值 `0`）结尾的 `char` 数组（例如 `"OK"` 实际占 3 字节 `'O', 'K', '\0'`）。下面手写工业级长度统计与块拷贝：

```c
#include <miplcstd.h>
#include <stdint.h>
MI_SCAN(4);

static int my_strlen(const char *s) {
    int n = 0;
    while (s[n] != '\0') n++;
    return n;
}

static void zero_buf(uint32_t *dst, int count) {
    for (int i = 0; i < count; i++) dst[i] = 0;
}

static uint32_t hist[4];
int msg_len;

void scan(void) {
    msg_len = my_strlen("MI-PLC");
    zero_buf(hist, 4);
}
```

### structs_unions mi:circuit_board 结构体对齐、联合体与枚举
- **结构体与内存对齐排布**：每个成员按自身字节数对齐，末尾补齐到最大成员对齐。把 `uint8_t a; uint32_t b; uint8_t c;` 改排为 `uint32_t b; uint8_t a; uint8_t c;` 可直接把体积从 **12 字节压成 8 字节**（省出 33% SRAM！）。通过指针访问成员用箭头 `p->field`（等价 `(*p).field`）。
- **联合体（`union`）位级透视**：所有成员共享同一块起始地址！用联合体把 `float` 按 IEEE 754 原始 32 位整型比特取出，可以零开销检查浮点符号位与指数：

```c
#include <miplcstd.h>
#include <stdint.h>
MI_SCAN(2);

typedef union {
    float f;
    uint32_t u;
} FloatBits;

typedef struct {
    int32_t sum;
    uint16_t count;
    uint8_t fault;
} Meter;

static Meter m;
uint32_t raw_ieee;

void scan(void) {
    FloatBits fb;
    fb.f = mi_valid("boiler.TEMP") ? mi_read("boiler.TEMP") : 0.0f;
    raw_ieee = fb.u;
    m.sum += (int32_t)fb.f;
    m.count++;
}
```

### storage mi:fram_8 五大内存段、MI_RETAIN 与 volatile
彻底弄清变量住在哪里，才能写出零崩溃的长期运行固件：

- **`.text`（ROM 代码）**：编译后的机器指令，只读。
- **`.rodata`（ROM 只读常量）**：`static const` 数组、查找表、字模与字符串常量留在 ROM，**0 字节 SRAM 占用**！
- **`.data` / `.bss`（SRAM 全局与 `static` 局部）**：跨扫描保持，但断电或冷重启清零。
- **`.retain`（NVRAM 掉电保持）**：标注 `MI_RETAIN`（展开为 `__mi_retain`）并装 EEPROM/FRAM（N1–N4）；仅主程序可用，B 槽 BIOS 不可用。
- **栈（`0xC000` 向下生长）**：存放函数返回地址、寄存器保存与局部变量。
- **为什么硬件寄存器必须加 `volatile`？** 编译器默认认为「同一块内存若代码没改它，它的值就不变」，会把轮询循环优化成只读一次永远死等！加上 `volatile`（如 `*(volatile uint32_t *)0xF38C`）强制每次生成真实总线访存指令。

```c
#include <miplcstd.h>
MI_SCAN(4);

static const int THRESH[3] = {20, 50, 80};
MI_RETAIN int total_cycles;
static mi_edge run_edge;

void scan(void) {
    bool active = mi_valid("press.BUSY") && mi_read_bool("press.BUSY");
    if (mi_rising(&run_edge, active)) total_cycles++;
    mi_write_bool("alarm.RUN", total_cycles >= THRESH[2]);
}
```

## headers mi:circuit_board 预处理器与模块化头文件
写出零副作用的安全宏，玩转 7 个内置标准库，并用个人附件与服务器数据包把工程拆成清晰模块。

### preproc mi:circuit_board 预处理器、宏陷阱与内置宏
MI-C 支持 `#define`、`#undef`、`#if`/`#elif`/`#else`/`#endif`、`#ifdef`/`#ifndef`、`#error`、`#pragma once`、`#pragma mi scan N`、字符串化 `#` 与拼接 `##`。

**高级工程师的三条宏纪律**：

1. **所有形参和整体都加括号**：`#define MUL(a, b) ((a) * (b))`，否则 `MUL(1+2, 3)` 展开成 `1+2*3 = 7` 而非 `9`！
2. **警惕二次求值**：带参宏若把参数用两次（如 `MAX(i++, 5)`），副作用会执行两遍——涉及复杂表达式改写 `static inline` 函数！
3. **多语句宏包 `do { ... } while (0)`**：确保写在无花括号的 `if (ok) MACRO(); else ...` 里永不语法错乱。

**自动注入的目标平台宏**：`__MI_PLC__`（1）、`__STDC_HOSTED__`（0）、`__MI_RISC__` / `__MI_CISC__`、`__MI_BITS__`（8/16/32）、`__MI_FPU__`（0/1）：

```c
#include <miplcstd.h>
#define CLAMP_HI(x, hi) ((x) > (hi) ? (hi) : (x))
#if __MI_FPU__
#define LOOP_STEPS 32
#else
#define LOOP_STEPS 8
#endif
MI_SCAN(2);
int cap_out;
void scan(void) {
    int v = mi_valid("line.LOAD") ? mi_read_i32("line.LOAD") : 0;
    cap_out = CLAMP_HI(v, LOOP_STEPS * 10);
}
```

### stdlib mi:rom_3 七大内置标准库与可变参数
编辑器与 CLI 内置 7 个标准头（尖括号引用）：

- **`<miplcstd.h>`**：测点、延时、边沿、PID、机房、SPI、屏幕、主板桥与 BIOS 服务全集。
- **`<stdint.h>`** / **`<stdbool.h>`** / **`<stddef.h>`** / **`<limits.h>`**：定宽整数、`bool`、`size_t`/`offsetof`/`NULL` 与极值宏。
- **`<math.h>`**：`fabsf`、`sqrtf`、`roundf`、`fminf`、`fmaxf`（III 级走硬件 FPU）。
- **`<stdarg.h>`**：可变参数（`va_list`/`va_start`/`va_arg`/`va_end`），下面演示写一个求和任意个整数的轻量变参函数：

```c
#include <miplcstd.h>
#include <stdarg.h>
MI_SCAN(4);

static int sum_all(int count, ...) {
    va_list ap;
    va_start(ap, count);
    int total = 0;
    for (int i = 0; i < count; i++) total += va_arg(ap, int);
    va_end(ap);
    return total;
}

int check_sum;
void scan(void) { check_sum = sum_all(3, 10, 20, 30); }
```

### sharing mi:data_cable 头文件架构、本地附件与数据包
- **头文件拆分准则**：每个 `.h` 开头加 `#pragma once`（或 `#ifndef` 守卫）；头文件只放常量宏、类型定义、`static inline` 轻量工具与 `extern` 原型，不要把非 `static` 全局变量定义直接塞进头文件以免多文件重复定义。
- **个人本地附件（`#include "plant.h"`）**：把 UTF-8 `.h` 拖进编辑器即可，重拖同名覆盖更新；「复制包」与分享码随源码打包，导出 `.mirm` 不含源码。
- **服务器共享头（`#include <ns:path.h>`）**：放数据包 `data/<ns>/mi/plc_include/<path>.h`，`/reload` 后全服可在「头文件」浏览引用（内置 `<mi:control/hysteresis.h>`）。
- **配额**：单文件 ≤ 32 KiB；本地与服务器各 ≤ 64 文件、各 ≤ 128 KiB；编辑器源码与编码本地头共享 32,000 字符。完整三源引用见下例：

@example tank.c

## control mi:level_sensor 工业控制架构与嵌入式算法
把基础库升华为可维护的多机组数据驱动架构、防死锁状态机、定点数算法与非阻塞机房通信。

### io_fb mi:sync_check_relay 测点、PID 与多产线数组化
`mi_timer`、`mi_edge`、`mi_pid_state` 都是纯值结构体：

- `mi_ton(&t, in, ticks)` / `mi_tof(&t, in, ticks)` 按 `mi_scan_ticks()` 累加刻数，改 `MI_SCAN` 无需改预设。
- `mi_rising(&e, in)` / `mi_falling(&e, in)` 每路信号独立持有 `mi_edge`。
- `mi_pid(&st, sp, pv, kp, ki, kd, lo, hi)` 自动以 `dt = mi_scan_ticks() * 0.05f` 秒计算，并内置输出饱和积分冻结。

```c
#include <miplcstd.h>
MI_SCAN(2);

static mi_timer warm;
static mi_pid_state temp_pid;

void scan(void) {
    bool ok = mi_valid("kiln.TEMP");
    float pv = ok ? mi_read("kiln.TEMP") : 0.0f;
    bool ready = mi_ton(&warm, ok && pv > 400.0f, 40);
    float cmd = ready
        ? mi_pid(&temp_pid, 900.0f, pv, 0.4f, 0.05f, 0.02f, 0.0f, 100.0f)
        : 0.0f;
    mi_write("valve.OPEN", cmd);
}
```

### patterns mi:factory_controller 状态机、环形队列与定点数学
高水平嵌入式固件的三大基石：

1. **带超时保护的状态机（FSM）**：每个等待状态都带 `hold` 计数上限，阀门卡滞或断线绝不永久锁死。
2. **2 次幂环形缓冲（Ring Buffer）**：长度取 8/16/32/64，索引按 `(idx + 1) & (N - 1)` 零除法回绕，常数 O(1) 耗时。
3. **无 FPU 定点数技巧（Q8 / 毫单位）**：在 CPU I / RISC II / CISC II 上，把 `0.15 × x` 改写成整数 `(x * 38) >> 8`（`38/256 ≈ 0.148`），彻底绕开昂贵的软浮点除法，速度提升十倍！

```c
#include <miplcstd.h>
#include <stdint.h>
MI_SCAN(2);

#define RING_N 8
static int ring[RING_N];
static uint8_t wr;
enum { ST_IDLE, ST_RUN, ST_FAULT };
static int state = ST_IDLE;
static int hold;

void scan(void) {
    if (!mi_valid("tank.LEVEL")) { state = ST_FAULT; }
    else {
        ring[wr] = mi_read_i32("tank.LEVEL");
        wr = (uint8_t)((wr + 1) & (RING_N - 1));
    }
    int latest = ring[(wr - 1) & 7];
    if (state == ST_IDLE && latest < 2000) {
        state = ST_RUN; hold = 0;
    } else if (state == ST_RUN) {
        hold++;
        if (latest > 7000 || hold > 200) state = ST_IDLE;
    }
    mi_write_bool("pump.RUN", state == ST_RUN);
}
```

### room_spi mi:network_switch 机房运维与 SPI 扩展卡编程
- **机房四接口**：`mi_plc_status` / `mi_plc_flash` / `mi_plc_start` / `mi_plc_stop` 异步返回 `mi_plc_reply`，务必先判 `r.ok`，再据 `r.control`、`r.current`、`r.transferring`、`r.running` 推进状态机。
- **SPI 统一帧**：`mi_spi(slot, frame)` 覆盖模拟量（`MI_ADC_READ`/`MI_PWM_*`）、网卡（`MI_NIC_*`）与键鼠（`MI_HID_*`）。每槽每轮仅锁存最后一次 TX，严禁同轮混用 `mi_spi` 与直写 `0xF400`/`0xF800`。

```c
#include <miplcstd.h>
MI_SCAN(2);

int adc_val, nic_rate;

void scan(void) {
    mi_spi_reply a = mi_spi(0, MI_ADC_READ);
    if (a.ok) adc_val = a.rx;
    mi_spi_reply n = mi_spi(1, MI_NIC_RATE);
    if (n.ok) nic_rate = n.rx;
}
```

## graphics mi:dot_matrix_display 图形渲染：单色显存与 GBR888
既会用 BIOS 控制台高效出字，也会直写双段单色显存与 DMA 驱动 640×360 真彩屏。

### console mi:dot_matrix_display 控制台 API 与直写双段显存
- **高层 BIOS API**：`mi_screen(0/1/2)`、`mi_print`/`mi_putc`、`mi_pixel`/`mi_hline`（每轮 256 事件字节上限，字符 1 B、图元 8 B）。滚动测试见下页 `scroll.c`。
- **底层直写 1-bpp 显存**：若要在 1 拍内刷新大块像素，读只读寄存器 `0xF040/0xF044`（段 1 基址/长度）与 `0xF048/0xF04C`（段 2 基址/长度），确认总长 `28,800` 字节后，像素 `(x, y)` 对应字节偏移 `p = y * 80 + (x >> 3)`、掩码 `1u << (x & 7)`——若 `p < len1` 写段 1，否则写段 2 的 `p - len1`！

@example scroll.c

### gbr888 mi:dot_matrix_display 640×360 真彩 GBR888 与 DMA 绘图
真彩模式每像素 3 字节按 **绿（G）、蓝（B）、红（R）** 顺序紧排，行步长 `1,920` 字节，整帧占 **691,200 字节**连续物理 SRAM（需 ≥ 1 MiB SRAM）。

高效架构是「**分页窗口画模板行 + DMA 整行铺满 + 关屏填完一次切换**」：写 `MI_VIDEO_OFF` 防撕裂 → CPU 通过 1 页 MMU 窗口把模板行填进 `0xA000` → 循环触发 `MI_DMA_GO` 以 1,920 B 为单位飞速复制 360 行 → 写 `MI_VIDEO_BASE` 与 `MI_VIDEO_GBR888` 瞬时亮屏：

@example boot-gbr.c

## system mi:ram_64m 裸机系统编程：MMU、外设与 BIOS
越过抽象层，直接用 C 编写 4 KiB 内存页表、DMA/IOMMU 沙箱、片上外设驱动与 B 槽引导固件。

### paging mi:ram_64m 256 MiB 4 KiB 分页与动态调频
物理 SRAM 统一自 `MI_RAM_BASE`（`0x10000000`）连续编号，而普通 C 指针为 24 位（CISC II 为 16 位），**绝不可**把 `0x10000000` 强转为 C 指针解引用！访问超过 656 KiB 的内存必须通过 4 KiB MMU 滑窗：

1. 写 `MI_MMU + MI_PAGE_COUNT = 0` 关闭窗口（改表前必关）。
2. 向 4 字节对齐的页表写入 `phys_page | MI_PAGE_R | MI_PAGE_W`（代码页加 `MI_PAGE_X`）。
3. 设表址、虚拟起址，最后写页数开启；完成后清零页数还回原映射。
4. 写 `MI_CPU_HZ` 升频后，顺手读 `MI_RAM_HZ` 核对每拍等待周期 `max(0, ceil(cpu_hz / ram_hz) - 1)`。

@example clock-page.c

### periph_dma mi:plc_backplane DMA、IOMMU 与片上外设驱动
利用 `mi_reg_read` / `mi_reg_write`（底层即 `*(volatile uint32_t *)addr`），纯 C 就能直接操控主板全部片上硬件：

- **DMA 与 IOMMU 沙箱测试**：依次写 `MI_DMA_SRC`、`MI_DMA_DST`、`MI_DMA_DESC`（`1..4096` 字节或 `MI_DMA_X0_TX/RX`），最后写 `MI_DMA_GO = 1` 并读回状态（`1` 成功、`2` 故障）。若为 `MI_IOMMU_COPY` 启用页表并故意撤掉目标页 `W` 位，立即读到 `GO == 2` 且 `MI_FAULT_ADDR` 精准指向越权地址！
- **片上 GPIO（`0xF240`）、双定时器（`0xF280`）与 UART（`0xF2C0`）**：全部 32 位寄存器对齐访问，外设事件/中断状态位均采用写 `1` 清除（w1c）语义。下面演示用纯 C 驱动定时器 0 周期计数并检查到期标志：

```c
#include <miplcstd.h>
#include <stdint.h>
MI_SCAN(1);

#define TMR0_BASE 0xF280
int ticks_fired;

void scan(void) {
    if (mi_reg_read(TMR0_BASE + 4) == 0) {
        mi_reg_write(TMR0_BASE + 4, 4000);
        mi_reg_write(TMR0_BASE + 8, 3);
    }
    if (mi_reg_read(TMR0_BASE + 12) & 1u) {
        mi_reg_write(TMR0_BASE + 12, 1);
        ticks_fired++;
    }
}
```

### bios_c mi:rom_3 B 槽自制 C BIOS 与系统接管
加 `#@target bios` 即可把 C 编译进 B 槽（复位优先于主片运行）：

1. **硬件门槛自检**：查 `mi_bios_info(MI_HW_INSTALLED_RAM)`，不足时 `mi_bios_hold(reason)` 阻停开机（见 `boot.c`）。
2. **零改动为主片升频**：只写 `MI_CPU_HZ` 与 `MI_BOARD_CONTROL = MI_KEEP_CLOCK`，主片保留自身全局变量初值且首轮即获满频预算：

@example boot-clock.c

3. **常驻内核（`MI_RESIDENT`）与整板热交接（`MI_KEEP_BOARD`）**：可跨刻驻留运行独立系统，或连同建好的 IVT、页表与外设完整移交主片。
4. **冷启动联网与键鼠过滤**：详见紫皮书的 `boot-link.c` 与 `boot-input.c`。

## interop mi:program_card C/汇编混编、ABI 与性能工程
把 C 的工程可维护性与手写汇编的极致周期压缩结合起来，并掌握系统级剖析手段。

### abi mi:risc_cpu_3 调用约定、--module 与 .map 排障
离线编译器 `mi-plc-cli.jar` 支持用 `--module file.mrasm` / `.mcasm` 把同架构汇编与 C 链接进同一 `.mirm`（C 侧写 `extern` 原型，汇编侧 `.global` 导出）：

| 规范项 | MI-RISC ABI | MI-CISC ABI |
|---|---|---|
| 参数传递 | 前 4 个进 `R0–R3`，其余按从右向左压栈（`[SP, #0]` 起） | 全部由调用方从右向左压栈并平栈（CISC II 首参 `SP+2`，CISC III `ESP+4`） |
| 标量返回 | `R0` | CISC III `EAX`；CISC II 16 位 `AX`，32 位 `DX:AX` |
| 结构体返回 | 调用方把结果缓冲区地址作为隐式第 0 参数传入 | 同左，由调用方预留结果区并传首参地址 |
| 被调者保存 | `R4–R11`、`SP` | `EBX/BX`、`ESI/SI`、`EDI/DI`、`EBP/BP`、`SP` |

- 用 `build --map out.map` 导出函数地址段与每条指令行号表；游戏内停机先按 **F8** 直跳源码（含头文件只读跳转），纯 `.mirm` 故障则凭底部 `PC` 在 `.map` 的 `LINE` 表精确定位。

### perf mi:cisc_cpu_3 面向周期、内存墙与 ROM 的调优
在 1–16 MHz 嵌入式控制器上，真正拉开工程师差距的五条性能准则：

1. **警惕隐藏软浮点**：在 CPU I / RISC II / CISC II 上，哪怕一句 `x * 0.5f` 都会拉入整套软浮点辅助库、多耗几十周期并膨胀 ROM；无 FPU 机型尽量用定点数与移位，仅在 RISC III / CISC III 上放开用 `float`。
2. **强度削减与查表**：把热循环里的整数除法换成右移 `>> k`（除 2 的幂），把复杂非线性曲线预先算成 `static const` 查找表留在 ROM `.rodata`。
3. **块搬运交给硬件**：几 KiB 以上内存复制一律走 `MI_DMA_*`（或 CISC 的 `REP MOVSD` / `ARR_*`），不要写逐字节 `for` 循环。
4. **避开内存墙**：16 MHz CPU 混插哪怕一条 1 MHz SRAM，每次访存多罚 15 周期；高频计算尽量把热变量保在局部寄存器里减少全局内存读写，并全槽升级高速 SRAM。
5. **分片调度**：急停与闭环留在高频 `scan()`，重型盘点或大屏渲染按行跨多轮扫描分片推进，彻底远离看门狗超时。
