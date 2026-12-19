banner:
    .short 0x4142    ; MI BIOS
    .byte 77, 73, 32, 66, 73, 79, 83, 0
    .short 0x4642    ; --------------------------------------
    .byte 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
ready:
    .short 0x4178    ; POST OK
    .byte 80, 79, 83, 84, 32, 79, 75, 32, 32, 32, 32, 0
    .short 0
empty:
    .short 0x4178    ; NO PROGRAM
    .byte 78, 79, 32, 80, 82, 79, 71, 82, 65, 77, 32, 0
    .short 0
held:
    .short 0x4178    ; BOOT HELD
    .byte 66, 79, 79, 84, 32, 72, 69, 76, 68, 32, 32, 0
    .short 0
rejected:
    .short 0x4178    ; BOOT ERROR
    .byte 66, 79, 79, 84, 32, 69, 82, 82, 79, 82, 32, 0
    .short 0
failed:
    .short 0x4178    ; CPU FAULT
    .byte 67, 80, 85, 32, 70, 65, 85, 76, 84, 32, 32, 0
    .short 0
    .short 0    ; CISC III descriptor prefetch
