; Attributed labels. A zero destination ends each list.
labels:
    .short 0x4142    ; MI BIOS
    .byte 77, 73, 32, 66, 73, 79, 83, 0
    .short 0x4642    ; ======================================
    .byte 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 0
    .short 0x4b42    ; PC
    .byte 80, 67, 0
    .short 0x4b6a    ; SP
    .byte 83, 80, 0
    .short 0x5042    ; FLAGS
    .byte 70, 76, 65, 71, 83, 0
    .short 0x506a    ; DEPTH
    .byte 68, 69, 80, 84, 72, 0
    .short 0x5542    ; SCANS
    .byte 83, 67, 65, 78, 83, 0
    .short 0x556a    ; PEAK/B
    .byte 80, 69, 65, 75, 47, 66, 0
    .short 0x5a42    ; CYCLES
    .byte 67, 89, 67, 76, 69, 83, 0
    .short 0x5a6a    ; LIMIT
    .byte 76, 73, 77, 73, 84, 0
    .short 0x6442    ; SRAM
    .byte 83, 82, 65, 77, 0
    .short 0x646a    ; APP
    .byte 65, 80, 80, 0
    .short 0x6942    ; VRAM
    .byte 86, 82, 65, 77, 0
    .short 0x6954    ; 00007080
    .byte 48, 48, 48, 48, 55, 48, 56, 48, 0
    .short 0x696a    ; V.LO
    .byte 86, 46, 76, 79, 0
    .short 0x6e42    ; ROM
    .byte 82, 79, 77, 0
    .short 0x6e6a    ; IMAGE
    .byte 73, 77, 65, 71, 69, 0
    .short 0x7342    ; WATTS
    .byte 87, 65, 84, 84, 83, 0
    .short 0x736a    ; V.HI
    .byte 86, 46, 72, 73, 0
    .short 0x5f42    ; -- MEMORY / BYTES --------------------
    .byte 45, 45, 32, 77, 69, 77, 79, 82, 89, 32, 47, 32, 66, 89, 84, 69, 83, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0x7842    ; TRAP
    .byte 84, 82, 65, 80, 0
    .short 0x7856    ; POST
    .byte 80, 79, 83, 84, 0
    .short 0x786a    ; ADDR
    .byte 65, 68, 68, 82, 0
    .short 0x7d78    ; -- HEX ----
    .byte 45, 45, 32, 72, 69, 88, 32, 45, 45, 45, 45, 0
    .short 0
tag_risc:
    .short 0x415a    ; MI-RISC
    .byte 77, 73, 45, 82, 73, 83, 67, 0
    .short 0
tag_cisc:
    .short 0x415a    ; MI-CISC
    .byte 77, 73, 45, 67, 73, 83, 67, 0
    .short 0
tag_width8:
    .short 0x416a    ; 08
    .byte 48, 56, 0
    .short 0
tag_width16:
    .short 0x416a    ; 16
    .byte 49, 54, 0
    .short 0
tag_width32:
    .short 0x416a    ; 32
    .byte 51, 50, 0
    .short 0
tag_run:
    .short 0x4178    ; [ RUN     ]
    .byte 91, 32, 82, 85, 78, 32, 32, 32, 32, 32, 93, 0
    .short 0
tag_idle:
    .short 0x4178    ; [ READY   ]
    .byte 91, 32, 82, 69, 65, 68, 89, 32, 32, 32, 93, 0
    .short 0
tag_empty:
    .short 0x4178    ; [ NO ROM  ]
    .byte 91, 32, 78, 79, 32, 82, 79, 77, 32, 32, 93, 0
    .short 0
tag_halted:
    .short 0x4178    ; [ FAULT   ]
    .byte 91, 32, 70, 65, 85, 76, 84, 32, 32, 32, 93, 0
    .short 0
tag_missing:
    .short 0x4178    ; [ IO LOST ]
    .byte 91, 32, 73, 79, 32, 76, 79, 83, 84, 32, 93, 0
    .short 0

; Target address, most significant input byte, count.
values:
    .short 0x4b54    ; PC
    .byte 15, 4
    .short 0x4b7c    ; SP
    .byte 67, 4
    .short 0x5054    ; FLAGS
    .byte 51, 4
    .short 0x507c    ; DEPTH
    .byte 79, 4
    .short 0x5554    ; SCANS
    .byte 19, 4
    .short 0x557c    ; PEAK/B
    .byte 39, 4
    .short 0x5a54    ; CYCLES
    .byte 23, 4
    .short 0x5a7c    ; LIMIT
    .byte 27, 4
    .short 0x6454    ; SRAM
    .byte 31, 4
    .short 0x647c    ; APP
    .byte 35, 4
    .short 0x697c    ; V.LO
    .byte 71, 4
    .short 0x6e54    ; ROM
    .byte 43, 4
    .short 0x6e7c    ; IMAGE
    .byte 47, 4
    .short 0x7354    ; WATTS
    .byte 59, 4
    .short 0x737c    ; V.HI
    .byte 87, 4
    .short 0x784e    ; TRAP
    .byte 9, 1
    .short 0x7862    ; POST
    .byte 10, 1
    .short 0x787c    ; ADDR
    .byte 55, 4
    .short 0

; Hexadecimal glyphs.
digits:
    .byte 48,49,50,51,52,53,54,55,56,57,65,66,67,68,69,70

; 32-byte records indexed by the fault and POST registers.
traps:
    .short 0x7d42    ; TTY
    .byte 45, 45, 32, 84, 84, 89, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; WATCHDOG
    .byte 45, 45, 32, 87, 65, 84, 67, 72, 68, 79, 71, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; BUS FAULT
    .byte 45, 45, 32, 66, 85, 83, 32, 70, 65, 85, 76, 84, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; OVERHEAT
    .byte 45, 45, 32, 79, 86, 69, 82, 72, 69, 65, 84, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; NVRAM WORN
    .byte 45, 45, 32, 78, 86, 82, 65, 77, 32, 87, 79, 82, 78, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; WORKER TIMEOUT
    .byte 45, 45, 32, 87, 79, 82, 75, 69, 82, 32, 84, 73, 77, 69, 79, 85, 84, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; WORKER OVERLOAD
    .byte 45, 45, 32, 87, 79, 82, 75, 69, 82, 32, 79, 86, 69, 82, 76, 79, 65, 68, 32, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; BAD OPCODE
    .byte 45, 45, 32, 66, 65, 68, 32, 79, 80, 67, 79, 68, 69, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; DIVIDE BY ZERO
    .byte 45, 45, 32, 68, 73, 86, 73, 68, 69, 32, 66, 89, 32, 90, 69, 82, 79, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; STACK
    .byte 45, 45, 32, 83, 84, 65, 67, 75, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; CALL DEPTH
    .byte 45, 45, 32, 67, 65, 76, 76, 32, 68, 69, 80, 84, 72, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; CAPABILITY
    .byte 45, 45, 32, 67, 65, 80, 65, 66, 73, 76, 73, 84, 89, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; TRAP
    .byte 45, 45, 32, 84, 82, 65, 80, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; NON FINITE
    .byte 45, 45, 32, 78, 79, 78, 32, 70, 73, 78, 73, 84, 69, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; CONVERSION
    .byte 45, 45, 32, 67, 79, 78, 86, 69, 82, 83, 73, 79, 78, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; CANCELLED
    .byte 45, 45, 32, 67, 65, 78, 67, 69, 76, 76, 69, 68, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; INDEX
    .byte 45, 45, 32, 73, 78, 68, 69, 88, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
posts:
    .short 0x7d42    ; CHECK BOARD
    .byte 45, 45, 32, 67, 72, 69, 67, 75, 32, 66, 79, 65, 82, 68, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; NO CPU
    .byte 45, 45, 32, 78, 79, 32, 67, 80, 85, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; NO SRAM
    .byte 45, 45, 32, 78, 79, 32, 83, 82, 65, 77, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; NO ROM
    .byte 45, 45, 32, 78, 79, 32, 82, 79, 77, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; ISA MISMATCH
    .byte 45, 45, 32, 73, 83, 65, 32, 77, 73, 83, 77, 65, 84, 67, 72, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; WIDTH MISMATCH
    .byte 45, 45, 32, 87, 73, 68, 84, 72, 32, 77, 73, 83, 77, 65, 84, 67, 72, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; SRAM SHORT
    .byte 45, 45, 32, 83, 82, 65, 77, 32, 83, 72, 79, 82, 84, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; CRC ERROR
    .byte 45, 45, 32, 67, 82, 67, 32, 69, 82, 82, 79, 82, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; NVRAM SHORT
    .byte 45, 45, 32, 78, 86, 82, 65, 77, 32, 83, 72, 79, 82, 84, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; HARDWARE
    .byte 45, 45, 32, 72, 65, 82, 68, 87, 65, 82, 69, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; IMAGE FORMAT
    .byte 45, 45, 32, 73, 77, 65, 71, 69, 32, 70, 79, 82, 77, 65, 84, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; UNMARKED IMAGE
    .byte 45, 45, 32, 85, 78, 77, 65, 82, 75, 69, 68, 32, 73, 77, 65, 71, 69, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; ROM SHORT
    .byte 45, 45, 32, 82, 79, 77, 32, 83, 72, 79, 82, 84, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; BAD RANGE
    .byte 45, 45, 32, 66, 65, 68, 32, 82, 65, 78, 71, 69, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; IO BINDING
    .byte 45, 45, 32, 73, 79, 32, 66, 73, 78, 68, 73, 78, 71, 32, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0x7d42    ; MISSING LIBRARY
    .byte 45, 45, 32, 77, 73, 83, 83, 73, 78, 71, 32, 76, 73, 66, 82, 65, 82, 89, 32, 45, 45, 45, 45, 45, 45, 45, 45, 0
    .short 0
    .short 0    ; CISC III descriptor prefetch
