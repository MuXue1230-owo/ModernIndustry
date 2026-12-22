#!MI-PLC 2
#@target bios
#@language c
#include <miplcstd.h>

void scan(void) {
    int slot = mi_bios_info(MI_HW_INPUT_SLOT);
    if (slot < 0) {
        mi_bios_input_enable(MI_INPUT_X0 | MI_INPUT_X1);
        return;
    }

    int frame = mi_bios_info(MI_HW_INPUT_FRAME);
    int word = mi_bios_spi(slot, frame);
    if (frame == MI_HID_POP) {
        if (word == (MI_HID_DOWN | 65)) word = MI_HID_DOWN | 66;
        if (word == (MI_HID_UP | 65)) word = MI_HID_UP | 66;
    }
    mi_bios_input_reply(word);
}
