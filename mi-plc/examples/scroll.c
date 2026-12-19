#!MI-PLC 2
#@language c
#@name Scroll
#include <miplcstd.h>
static int row;
void scan(void) {
  if (row < 26) {
    mi_putc(65 + row);
    mi_putc(10);
    row = row + 1;
  }
}
