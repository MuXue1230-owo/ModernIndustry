package io.github.muxue1230.mi.api.plc;

import org.jetbrains.annotations.ApiStatus;

/** Implement on an expansion item to expose a register bank to an EXT socket in the factory controller. */
@ApiStatus.Experimental
public interface PlcExpansionItem {
    /** Called on the game thread at POST. The descriptor contains no callbacks into the world. */
    PlcExpansionCard plcCard();
}
