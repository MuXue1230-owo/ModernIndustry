package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.api.plc.PlcCommand;
import io.github.muxue1230.mi.plc.cpu.Processor.Request;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import io.github.muxue1230.mi.plc.runtime.PlcMachine.Call;
import io.github.muxue1230.mi.plc.runtime.PlcMachine.Receipt;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;

import java.util.*;

/** Main-thread mailbox. Completed commands survive until the exact waiting CPU consumes the reply. */
final class PlcRequests {
    interface Handler {
        PlcCommand.Status execute(Call call, CompoundTag state, CompoundTag result);
    }

    private static final class Ticket {
        final Call call;
        final CompoundTag state;
        boolean uncertain;
        Receipt reply;

        Ticket(Call call, CompoundTag state) {
            this.call = call;
            this.state = state;
        }
    }

    private final Map<Request, Ticket> tickets = new LinkedHashMap<>();

    List<Receipt> replies() {
        if (tickets.isEmpty()) return List.of();
        return tickets.values().stream().map(t -> t.reply).filter(Objects::nonNull).toList();
    }

    void clear() { tickets.clear(); }

    void commit(PlcMachine cpu, List<Call> created, Handler handler) {
        if (tickets.isEmpty() && created.isEmpty()) return;
        Set<Request> live = cpu.waiting();
        tickets.keySet().retainAll(live);
        for (var call : created) {
            if (live.contains(call.request())) tickets.putIfAbsent(call.request(), new Ticket(call, new CompoundTag()));
        }
        if (!tickets.keySet().equals(live)) throw uncertain();
        for (var ticket : tickets.values()) {
            if (ticket.reply != null) continue;
            if (ticket.uncertain) throw uncertain();
            CompoundTag result = new CompoundTag();
            ticket.uncertain = true;
            var status = handler.execute(ticket.call, ticket.state, result);
            if (status != PlcCommand.Status.PENDING) {
                ticket.reply = receipt(ticket.call.request(), status == PlcCommand.Status.DONE, result);
            }
            ticket.uncertain = false;
        }
    }

    private static Receipt receipt(Request request, boolean success, CompoundTag result) {
        Map<String, Double> values = new LinkedHashMap<>();
        for (String key : result.getAllKeys()) {
            if (result.get(key) instanceof NumericTag number && Double.isFinite(number.getAsDouble())) {
                values.put(key.toUpperCase(Locale.ROOT), number.getAsDouble());
            }
        }
        return new Receipt(request, success, result.getInt("VALUE"), values);
    }

    private static IllegalStateException uncertain() {
        return new IllegalStateException("PLC_REQUEST_UNCONFIRMED");
    }

    void save(CompoundTag tag) {
        if (tickets.isEmpty()) return;
        var records = new ListTag();
        for (var ticket : tickets.values()) {
            var data = new CompoundTag();
            Request id = ticket.call.request();
            data.putInt("instance", id.instance());
            data.putInt("command", id.command());
            data.putLong("seq", id.sequence());
            data.putLong("scan", id.scan());
            data.putInt("arg0", id.arg0());
            data.putInt("arg1", id.arg1());
            if (ticket.uncertain) data.putBoolean("unknown", true);
            if (ticket.reply != null) {
                var result = new CompoundTag();
                ticket.reply.results().forEach(result::putDouble);
                data.put("result", result);
                data.putBoolean("ok", ticket.reply.success());
            } else {
                data.put("pending", ticket.state.copy());
            }
            records.add(data);
        }
        tag.put("plc_requests", records);
    }

    void restore(CompoundTag tag, PlcMachine cpu) {
        var records = tag.getList("plc_requests", Tag.TAG_COMPOUND);
        Set<Request> waiting = cpu.waiting();
        if (records.size() != waiting.size()) throw uncertain();
        Map<Request, Ticket> restored = new LinkedHashMap<>();
        for (int i = 0; i < records.size(); i++) {
            CompoundTag data = records.getCompound(i);
            var id = new Request(data.getInt("instance"), data.getInt("command"), data.getLong("seq"),
                    data.getLong("scan"), data.getInt("arg0"), data.getInt("arg1"));
            if (!waiting.contains(id) || restored.containsKey(id) || data.getBoolean("unknown")) throw uncertain();
            var ticket = new Ticket(cpu.describe(id), data.getCompound("pending").copy());
            if (data.contains("result", Tag.TAG_COMPOUND)) {
                ticket.reply = receipt(id, data.getBoolean("ok"), data.getCompound("result"));
            } else if (!data.contains("pending", Tag.TAG_COMPOUND)) throw uncertain();
            restored.put(id, ticket);
        }
        tickets.clear();
        tickets.putAll(restored);
    }
}
