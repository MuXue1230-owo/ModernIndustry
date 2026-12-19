#!MI-PLC 2
#@language ladder
#@name 排水联锁
#@target plc
#@bind rig : mi:mining_rig
#@bind drain : pump

[rig.FLOODED] -> (drain.RUN)
