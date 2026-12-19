#!MI-PLC 2
#@language st
#@name 排水联锁
#@target plc
#@bind rig : mi:mining_rig
#@bind drain : pump

drain.RUN := rig.FLOODED <> 0
