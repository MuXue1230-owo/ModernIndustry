#!MI-PLC 2
#@language c
#@name 排水联锁
#@target plc
#@bind rig : mi:mining_rig
#@bind drain : pump
#include <miplcstd.h>

void scan(void) {
    bool flooded = mi_valid("rig.FLOODED") && mi_read_bool("rig.FLOODED");
    mi_write_bool("drain.RUN", flooded);
}
