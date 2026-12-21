#!MI-PLC 2
#@language c
#include <miplcstd.h>
#define HANDOFF 0x10000
int boots, reply, sample;
void scan(void) {
    volatile uint16_t *handoff = (volatile uint16_t *)HANDOFF;
    boots++;
    reply = handoff[0];
    sample = handoff[1];
}
