#!MI-PLC 2
#@language c
#@target bios
#include <miplcstd.h>

/* Fit a RISC III, one 1 MiB or larger SRAM, a blank B chip and a panel.
 * No MAIN required. Eight bars start with green, blue and red. The
 * lower third is a grey ramp, from black at x=0 to white at x=639. */
#define FIRST_ROW 0x10010000
#define STRIDE 1920

static void row(int ramp) {
    volatile uint8_t *p = (volatile uint8_t *)0xa000;
    int x;
    for (x = 0; x < 640; x++) {
        int i = x * 3;
        int band = x / 80;
        if (ramp) {
            int grey = x * 255 / 639;
            p[i] = grey;
            p[i+1] = grey;
            p[i+2] = grey;
        } else {
            p[i]   = 255 * (band == 0 || band == 3 || band == 4 || band == 6);
            p[i+1] = 255 * (band == 1 || band == 3 || band == 4 || band == 5);
            p[i+2] = 255 * (band == 2 || band == 3 || band == 5 || band == 6);
        }
    }
}

void scan(void) {
    if (mi_reg_read(MI_RAM_BYTES) < 1048576) {
        mi_bios_hold(1);
        return;
    }
    mi_reg_write(MI_BOARD_CONTROL, MI_RESIDENT);
    mi_reg_write(MI_CPU_HZ, mi_reg_read(MI_CPU_MAX));
    mi_reg_write(MI_VIDEO_FORMAT, MI_VIDEO_OFF);
    mi_reg_write(MI_MMU, 0x9000);
    mi_reg_write(MI_MMU + MI_PAGE_FIRST, 0xa000);
    mi_reg_write(0x9000, FIRST_ROW + MI_PAGE_R + MI_PAGE_W);
    mi_reg_write(MI_MMU + MI_PAGE_COUNT, 1);
    row(0);

    /* CPU pointers use the aperture. DMA and scanout take physical
     * addresses until you configure their own independent IOMMU domains. */
    int y;
    for (y = 1; y < 360; y++) {
        if (y == 240) {
            mi_reg_write(0x9000, FIRST_ROW + 0xb0000 + MI_PAGE_R + MI_PAGE_W);
            row(1);
        }
        mi_reg_write(MI_DMA_SRC, FIRST_ROW + (y >= 240) * 0xb0000);
        mi_reg_write(MI_DMA_DST, FIRST_ROW + y * STRIDE);
        mi_reg_write(MI_DMA_DESC, STRIDE);
        mi_reg_write(MI_DMA_GO, 1);
    }
    mi_reg_write(MI_VIDEO_BASE, FIRST_ROW);
    mi_reg_write(MI_VIDEO_FORMAT, MI_VIDEO_GBR888);
}
