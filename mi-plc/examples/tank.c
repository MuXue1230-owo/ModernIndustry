#!MI-PLC 2
#@language c
#@name 回差控制
#include <miplcstd.h>
#include <mi:control/hysteresis.h>
#include "plant.h"

static bool pumping;

void scan(void) {
    pumping = mi_valid("tank.LEVEL") &&
              mi_hysteresis(pumping, mi_read("tank.LEVEL"), PUMP_OFF, PUMP_ON);
    mi_write_bool("pump.RUN", pumping);
}
