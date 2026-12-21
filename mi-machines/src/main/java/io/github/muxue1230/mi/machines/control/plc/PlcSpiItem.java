package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.api.plc.PlcExpansionCard;
import io.github.muxue1230.mi.api.plc.PlcExpansionItem;
import io.github.muxue1230.mi.plc.peripheral.Spi;
import net.minecraft.world.item.Item;

/** Cards are stateless items. Socket registers and PWM phases belong to the powered chassis. */
public final class PlcSpiItem extends Item implements PlcExpansionItem {
    private final int type;
    private final PlcExpansionCard card;

    public PlcSpiItem(String id, int type) {
        super(new Item.Properties().stacksTo(1));
        this.type = type;
        this.card = Spi.card("mi:" + id, type);
    }

    public int type() { return type; }
    @Override public PlcExpansionCard plcCard() { return card; }
}
