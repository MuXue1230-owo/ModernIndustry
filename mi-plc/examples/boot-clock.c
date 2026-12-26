#!MI-PLC 2
#@target bios
#@language c
#include <miplcstd.h>

// Player firmware for a spare B chip. MAIN keeps its own initial data.
// Other clock values in Hz are allowed. Zero restores the stock budget.
void scan(void) {
    mi_reg_write(MI_CPU_HZ, mi_reg_read(MI_CPU_MAX));
    mi_reg_write(MI_BOARD_CONTROL, MI_KEEP_CLOCK);
}
