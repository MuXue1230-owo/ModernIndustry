package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.api.plc.PlcContext;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PlcInventoryTest {
    private static final UUID OWNER = new UUID(432, 87);
    private static final BlockPos SOURCE = new BlockPos(-30, 60, 100);

    private record Sender(long boot, long sequence) implements PlcContext {
        @Override public Optional<RequestId> requestId() {
            return Optional.of(new RequestId(OWNER, boot, sequence));
        }
        @Override public ServerLevel level() { throw new AssertionError("replay touched the live world"); }
        @Override public BlockPos plcPos() { return BlockPos.ZERO; }
        @Override public long gameTime() { return 50; }
        @Override public int budget() { return 1; }
        @Override public boolean spend(int units) { return false; }
        @Override public CompoundTag state() { return new CompoundTag(); }
    }

    private static CompoundTag receipt() {
        var row = new CompoundTag();
        row.putUUID("chassis", OWNER);
        row.putLong("boot", 3);
        row.putLong("seq", 9);
        row.putLong("pos", SOURCE.asLong());
        row.putString("item", "minecraft:iron_ingot");
        row.putInt("qty", 3);
        row.putInt("ttl", 0);
        row.putInt("handle", 12);
        row.putInt("status", 0);
        row.putLong("before", 20);
        row.putLong("after", 17);
        return row;
    }

    private static PlcInventory restore(CompoundTag... entries) {
        var tag = new CompoundTag();
        var rows = new ListTag();
        for (var entry : entries) rows.add(entry);
        tag.put("withdrawals", rows);
        var first = PlcInventory.load(tag, null);
        var saved = first.save(new CompoundTag(), null);
        assertEquals(13, saved.getInt("next"));
        return PlcInventory.load(saved, null);
    }

    @Test void exactReplayReturnsReceiptWithoutRestoringAnExtractionCapability() {
        var ledger = restore(receipt());
        assertEquals(0, ledger.commit(new Sender(3, 9), SOURCE, 12));
        assertThrows(IllegalArgumentException.class, () -> ledger.commit(new Sender(3, 10), SOURCE, 12));
        assertThrows(IllegalArgumentException.class, () -> ledger.commit(new Sender(4, 1), SOURCE, 12));
        for (var sender : new Sender[]{new Sender(3, 8), new Sender(2, 150)})
            assertThrows(IllegalStateException.class, () -> ledger.commit(sender, SOURCE, 12));
        assertThrows(IllegalStateException.class, () -> ledger.commit(new Sender(3, 9), SOURCE.east(), 12));
        assertThrows(IllegalStateException.class, () -> ledger.commit(new Sender(3, 9), SOURCE, 13));
    }

    @Test void damagedOrConflictingReceiptsCannotBeInterpretedAsSuccessfulWithdrawals() {
        for (var issue : new String[]{"missing", "duplicate", "unknown", "negative", "mismatch", "empty"}) {
            var row = receipt();
            switch (issue) {
                case "missing" -> row.remove("status");
                case "unknown" -> row.putInt("status", -1);
                case "negative" -> row.putLong("after", -1);
                case "mismatch" -> row.putLong("before", 19);
                case "empty" -> row.remove("item");
            }
            var stock = issue.equals("duplicate") ? restore(row, row.copy()) : restore(row);
            assertEquals(PlcRequests.UNCONFIRMED, assertThrows(IllegalStateException.class,
                    () -> stock.commit(new Sender(3, 9), SOURCE, 12), issue).getMessage());
        }
    }
}
