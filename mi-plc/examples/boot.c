#!MI-PLC 2
#@target bios
#@language c
#@name SRAM check
#include <miplcstd.h>

void scan(void) {
  int ram = mi_bios_info(
      MI_HW_INSTALLED_RAM);
  if (ram < 65536) {
    mi_print("ADD SRAM\n");
    mi_bios_hold(64);
  } else {
    mi_print("SRAM OK\n");
  }
}
