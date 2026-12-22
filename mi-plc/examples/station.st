#!MI-PLC 2
#@language st
#@name Station label
#@license CC0-1.0
FUNCTION Tag : STRING[8]
  VAR_INPUT id : STRING[5] := '01'; END_VAR
  IF LEN(id) = 0 THEN RETURN '---'; END_IF
  RETURN CONCAT('A-', id);
END_FUNCTION
VAR
  name : STRING[8];
  n, pos : INT;
END_VAR
name := Tag('水泵');
n := LEN(name);
pos := FIND(name, '泵');
