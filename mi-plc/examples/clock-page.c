#!MI-PLC 2
#@language c
#include <miplcstd.h>

/* A spare board with at least 1 MiB. This example owns the table at 0x9000,
 * the CPU window 0xA000..0xAFFF and the last word of physical RAM. */
MI_SCAN(1);
int cpu_hz, ram_hz, capacity, passes, echo;

void scan(void) {
    capacity = mi_reg_read(MI_RAM_BYTES);
    ram_hz = mi_reg_read(MI_RAM_HZ);
    if (capacity < 1048576) return;

    mi_reg_write(MI_CPU_HZ, mi_reg_read(MI_CPU_MAX));
    cpu_hz = mi_reg_read(MI_CPU_HZ);
    int last = MI_RAM_BASE + capacity - MI_PAGE_SIZE;
    mi_reg_write(MI_MMU + MI_PAGE_COUNT, 0);
    mi_reg_write(0x9000, last + MI_PAGE_R + MI_PAGE_W);
    mi_reg_write(MI_MMU + MI_PAGE_TABLE, 0x9000);
    mi_reg_write(MI_MMU + MI_PAGE_FIRST, 0xa000);
    mi_reg_write(MI_MMU + MI_PAGE_COUNT, 1);
    passes++;
    mi_reg_write(0xaffc, passes);
    echo = mi_reg_read(0xaffc);
    mi_reg_write(MI_MMU + MI_PAGE_COUNT, 0);
}
