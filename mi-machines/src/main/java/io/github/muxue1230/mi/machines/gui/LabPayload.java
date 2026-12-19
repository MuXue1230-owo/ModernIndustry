package io.github.muxue1230.mi.machines.gui;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.research.Prototype;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Fixed-size request. Materials, rewards, test results and ownership never come from the client. */
public record LabPayload(int containerId, int action, int subject, int mode, int code, int reference,
                         int revision, long ticket) implements CustomPacketPayload {
    public static final int SAVE = 0, START = 1, VERIFY = 2, RESTORE = 3, CANCEL = 4;
    public static final Type<LabPayload> TYPE = new Type<>(MiConstants.id("lab"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LabPayload> CODEC = StreamCodec.of(
            (buf, p) -> buf.writeInt(p.containerId).writeByte(p.action).writeByte(p.subject).writeByte(p.mode)
                    .writeInt(p.code).writeInt(p.reference).writeInt(p.revision).writeLong(p.ticket),
            buf -> new LabPayload(buf.readInt(), buf.readUnsignedByte(), buf.readUnsignedByte(), buf.readUnsignedByte(),
                    buf.readInt(), buf.readInt(), buf.readInt(), buf.readLong()));

    public boolean valid() {
        if (action < SAVE || action > CANCEL || subject < 0 || subject >= Prototype.Subject.values().length
                || mode < 0 || mode >= Prototype.Mode.values().length) return false;
        var s = Prototype.Subject.values()[subject];
        return code >= 0 && code < s.combinations && reference >= 0 && reference < s.combinations
                && s.modes().contains(Prototype.Mode.values()[mode]);
    }

    public LabPayload withTicket(long value) {
        return new LabPayload(containerId, action, subject, mode, code, reference, revision, value);
    }

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
