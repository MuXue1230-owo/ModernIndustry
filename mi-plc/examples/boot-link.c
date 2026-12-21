#!MI-PLC 2
#@target bios
#@language c
#include <miplcstd.h>
#define HANDOFF 0x10000
#define LOCAL 1

int packet(void) {
    for (int i = 0; i < 32; i++) {
        int n = mi_bios_spi(0, MI_NIC_LENGTH);
        if (n != 0) return n;
    }
    return 0;
}

void scan(void) {
    if (mi_bios_main(0) != 77 || mi_bios_lib(1) != 73 ||
        mi_bios_info(MI_HW_LIB_BYTES) < 4) {
        mi_bios_hold(1);
        return;
    }
    mi_bios_spi(0, MI_NIC_ADDRESS | LOCAL);
    mi_bios_spi(0, MI_NIC_PEER | (3 - LOCAL));
    int adc = mi_bios_spi(1, MI_ADC_READ);
    int code = 0;
    if (LOCAL == 1) {
        mi_bios_spi(0, MI_NIC_PUSH | 77);
        mi_bios_spi(0, MI_NIC_PUSH | 73);
        mi_bios_spi(0, MI_NIC_PUSH | 0);
        mi_bios_spi(0, MI_NIC_PUSH | 255);
        if (mi_bios_spi(0, MI_NIC_SEND) != 4 || packet() != 2) {
            mi_bios_hold(2);
            return;
        }
        int hi = mi_bios_spi(0, MI_NIC_POP);
        int lo = mi_bios_spi(0, MI_NIC_POP);
        code = hi * 256 + lo;
    } else {
        if (packet() != 4) {
            mi_bios_hold(3);
            return;
        }
        int a = mi_bios_spi(0, MI_NIC_POP);
        int b = mi_bios_spi(0, MI_NIC_POP);
        int c = mi_bios_spi(0, MI_NIC_POP);
        int d = mi_bios_spi(0, MI_NIC_POP);
        code = a * 256 + b;
        if (c != 0 || d != 255) {
            mi_bios_hold(4);
            return;
        }
        mi_bios_spi(0, MI_NIC_PUSH | (a + 1));
        mi_bios_spi(0, MI_NIC_PUSH | (b + 1));
        if (mi_bios_spi(0, MI_NIC_SEND) != 2) {
            mi_bios_hold(5);
            return;
        }
    }
    volatile uint16_t *data = (volatile uint16_t *)HANDOFF;
    data[0] = (uint16_t)code;
    data[1] = (uint16_t)adc;
    mi_bios_keep(HANDOFF, 4);
    mi_screen(MI_SCREEN_CLEAR);
    mi_hline(110, 194, 129, true);
}
