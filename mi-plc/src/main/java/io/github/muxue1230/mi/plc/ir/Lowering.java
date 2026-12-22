package io.github.muxue1230.mi.plc.ir;

import io.github.muxue1230.mi.plc.frontend.SourceInfo.Role;
import io.github.muxue1230.mi.plc.frontend.SourceInfo.Span;
import io.github.muxue1230.mi.plc.ir.MiIr.*;
import io.github.muxue1230.mi.plc.ir.Scalar.Type;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.frontend.ParsedProgram.*;
import static io.github.muxue1230.mi.plc.ir.IrCompiler.*;
import static io.github.muxue1230.mi.plc.ir.MiIr.Op.*;
import static io.github.muxue1230.mi.plc.ir.Scalar.Type.*;

final class Lowering extends Expressions {
    private final ArrayDeque<Integer> exits = new ArrayDeque<>();
    private int epilogue;
    private String function;

    Lowering(IrCompiler compiler) { super(compiler); }

    Routine main() {
        for (Network n : p.networks()) statement(n.stmt());
        sfc();
        for (TaskDef t : p.tasks()) {
            if (t.trigger() == null) continue;
            at = origin(t);
            assign(c.tasks.get(upper(t.name())).trigger(), value(t.trigger(), BOOL));
        }
        return new Routine("scan", Kind.SCAN, List.of(), null, peak, code, false);
    }

    Routine function(String name, FuncDef def) {
        List<Slot> args = new ArrayList<>();
        Slot destination = null;
        for (var entry : c.definitions.get(name).entrySet()) {
            var d = entry.getValue();
            at = d.span();
            if (d.role() == Role.OUTPUT) throw error(at, "function_output", d.name());
            if (d.text() != null) {
                var buf = strings.buffer(d.text().capacity());
                strings.locals.put(entry.getKey(), buf);
                if (d.role() == Role.INPUT || d.role() == Role.RESULT) {
                    var pointer = temp(ADDRESS);
                    args.add(pointer);
                    if (d.role() == Role.RESULT) destination = pointer;
                    else strings.transfer(pointer, buf, true);
                }
                if (d.role() != Role.INPUT) strings.initialize(buf, d.text().initial());
                continue;
            }
            Slot field = temp(type(d));
            locals.put(entry.getKey(), field);
            if (d.role() == Role.INPUT) args.add(field);
            else assign(field, number(d.initial(), field.type()));
        }
        for (String key : def.locals()) {
            if (!locals.containsKey(upper(key)) && !strings.locals.containsKey(upper(key))) locals.put(upper(key), temp(INDEX));
        }
        function = name;
        statements(def.body());
        if (epilogue != 0) place(epilogue);
        if (destination != null) strings.transfer(destination, strings.locals.get(name), false);
        return new Routine("fn:" + name, Kind.FUNCTION, args, locals.get(name), peak, code, def.externalRom());
    }

    Routine instance(String name, FbDef fb) {
        for (String field : c.definitions.getOrDefault(upper(fb.name()), Map.of()).keySet()) {
            String key = name + "." + field;
            if (c.texts.containsKey(key)) strings.locals.put(field, c.texts.get(key));
            else locals.put(field, c.symbols.get(key));
        }
        statements(fb.body());
        if (epilogue != 0) place(epilogue);
        return new Routine("fb:" + name, Kind.INSTANCE, List.of(), null, peak, code, fb.externalRom());
    }

    Routine task(TaskDef t) {
        statements(t.body());
        return new Routine("task:" + t.name(), Kind.BACKGROUND, List.of(), null, peak, code, false);
    }

    private void statements(List<Stmt> body) { body.forEach(this::statement); }

    private void statement(Stmt s) {
        Span previous = at;
        int mark = frame;
        at = origin(s);
        switch (s) {
            case Assign a -> {
                if (a.kind() == AssignKind.NORMAL) write(a.target(), a.value());
                else {
                    int skip = label();
                    branch(value(a.value(), BOOL), false, skip);
                    write(a.target(), new Num(a.kind() == AssignKind.SET ? 1 : 0));
                    place(skip);
                }
            }
            case Act a -> action(a);
            case Rung r -> rung(r);
            case If f -> conditional(f);
            case Case cs -> cases(cs);
            case For f -> counted(f);
            case While w -> {
                int head = label(), end = label();
                place(head);
                branch(value(w.condition(), BOOL), false, end);
                loop(w.body(), end);
                emit(new Boundary(Reason.LOOP));
                jump(head);
                place(end);
            }
            case Repeat r -> {
                int head = label(), end = label();
                place(head);
                loop(r.body(), end);
                branch(value(r.until(), BOOL), true, end);
                emit(new Boundary(Reason.LOOP));
                jump(head);
                place(end);
            }
            case Exit ignored -> jump(exits.getFirst());
            case Return r -> {
                if (r.value() != null) write(new Ref(function, null), r.value());
                if (epilogue == 0) epilogue = label();
                jump(epilogue);
            }
            case Yield ignored -> emit(new Boundary(Reason.YIELD));
            case FbCall fb -> industrial(fb, null);
            case UserFbCall fb -> userBlock(fb, null);
            case TaskCtrl ctrl -> {
                var task = c.tasks.get(upper(ctrl.taskName()));
                if (task == null) throw error(at, "task", ctrl.taskName());
                assign(task.control(), number(ctrl.verb().equals("START") ? 1 : -1, INT));
            }
        }
        frame = mark;
        at = previous;
    }

    private void write(Ref r, Expr e) {
        if (r.index() == null) {
            var text = strings.lookup(r, true);
            if (text != null) {
                strings.write(text, e);
                return;
            }
            Slot target = resolve(r, true);
            assign(target, value(e, target.type()));
        } else {
            strings.checkIndex(r);
            Array a = c.arrays.get(r.name());
            Value v = cast(value(e, a.first().type()), a.first().type());
            emit(new Store(a, index(r.index()), v));
        }
    }

    private void action(Act a) {
        switch (a.verb()) {
            case "START", "STOP" -> assign(c.io(a.target(), "RUN", true, at), bit(a.verb().equals("START")));
            case "SIGNAL", "VALVE", "RECIPE" -> {
                String field = a.verb().equals("VALVE") ? "OPEN" : a.verb();
                Slot target = c.io(a.target(), field, true, at);
                assign(target, value(a.value(), target.type()));
            }
            default -> throw error(at, "action", a.verb());
        }
    }

    private void conditional(If f) {
        int end = label();
        for (int i = 0; i < f.conditions().size(); i++) {
            int next = label();
            branch(value(f.conditions().get(i), BOOL), false, next);
            statements(f.bodies().get(i));
            jump(end);
            place(next);
        }
        statements(f.otherwise());
        place(end);
    }

    private void cases(Case cs) {
        Value selector = freeze(cast(value(cs.selector(), INT), INT));
        int end = label();
        for (var arm : cs.arms()) {
            int run = label(), skip = label();
            for (Range r : arm.labels()) {
                var lo = number((int) r.lo(), INT);
                if (r.lo() == r.hi()) branch(compare(EQ, selector, lo), true, run);
                else {
                    int no = label();
                    branch(compare(LT, selector, lo), true, no);
                    branch(compare(LE, selector, number((int) r.hi(), INT)), true, run);
                    place(no);
                }
            }
            jump(skip);
            place(run);
            statements(arm.body());
            jump(end);
            place(skip);
        }
        statements(cs.otherwise());
        place(end);
    }

    private void loop(List<Stmt> body, int end) {
        exits.push(end);
        statements(body);
        exits.pop();
    }

    private void counted(For f) {
        Slot variable = resolve(f.variable(), true);
        Type t = variable.type() == REAL ? REAL : INT;
        Slot index = temp(t);
        assign(index, value(f.from(), t));
        Value limit = freeze(cast(value(f.to(), t), t));
        Value by = f.by() == null ? number(1, t) : freeze(cast(value(f.by(), t), t));
        int head = label(), end = label();
        if (by instanceof Literal l) {
            double amount = t == REAL ? l.value().asReal() : l.bits();
            if (amount == 0) by = number(1, t);
            place(head);
            branch(compare(amount < 0 ? LT : GT, index, limit), true, end);
        } else {
            int ready = label(), negative = label(), body = label();
            branch(by, true, ready);
            assign((Slot) by, number(1, t));
            place(ready);
            place(head);
            branch(compare(LT, by, number(0, t)), true, negative);
            branch(compare(GT, index, limit), true, end);
            jump(body);
            place(negative);
            branch(compare(LT, index, limit), true, end);
            place(body);
        }
        assign(variable, index);
        loop(f.body(), end);
        emit(new Compute(ADD, index, cast(variable, t), by));
        emit(new Boundary(Reason.LOOP));
        jump(head);
        place(end);
    }

    private void rung(Rung rung) {
        Value power = freeze(contact(rung.condition()));
        for (Out out : rung.outputs()) {
            at = origin(out);
            switch (out.kind()) {
                case "COIL", "NCOIL" -> {
                    Value v = out.kind().equals("COIL") ? power : op(NOT, BOOL, power, null);
                    if (out.target().index() == null) assign(resolve(out.target(), true), v);
                    else {
                        var array = c.arrays.get(out.target().name());
                        emit(new Store(array, index(out.target().index()), cast(v, array.first().type())));
                    }
                }
                case "FB" -> industrial(out.fb(), power);
                case "USER_FB" -> userBlock(out.userFb(), power);
                default -> {
                    int skip = label();
                    branch(power, false, skip);
                    switch (out.kind()) {
                        case "SET", "RESET" -> write(out.target(), new Num(out.kind().equals("SET") ? 1 : 0));
                        case "MOVE" -> write(out.target(), out.value());
                        case "ACT" -> action(out.act());
                        default -> throw error(at, "coil", out.kind());
                    }
                    place(skip);
                }
            }
        }
    }

    private Value contact(Contact contact) {
        if (contact instanceof Element e) {
            at = origin(e);
            var signal = cast(value(e.expr(), BOOL), BOOL);
            if (e.kind().equals("NO")) return signal;
            if (e.kind().equals("NC")) return op(NOT, BOOL, signal, null);
            Slot last = c.global(e.edgeKey(), BOOL, 0, at);
            Value edge = e.kind().equals("P") ? op(AND, BOOL, signal, op(NOT, BOOL, last, null))
                    : op(AND, BOOL, last, op(NOT, BOOL, signal, null));
            assign(last, signal);
            return edge;
        }
        boolean series = contact instanceof Series;
        List<Contact> members = series ? ((Series) contact).items() : ((Parallel) contact).branches();
        Value result = null;
        for (var member : members) {
            var next = contact(member);
            result = result == null ? next : op(series ? AND : OR, BOOL, result, next);
        }
        return result == null ? bit(series) : result;
    }

    /** All transitions see the same previous step set. Reset leaving actions before activating new steps. */
    private void sfc() {
        if (p.steps().isEmpty()) return;
        int mark = frame;
        Map<String, Slot> leaving = new LinkedHashMap<>(), entering = new LinkedHashMap<>();
        for (Step s : p.steps()) {
            at = origin(s);
            Slot leave = temp(BOOL), enter = temp(BOOL);
            leaving.put(s.name(), leave);
            entering.put(s.name(), enter);
            assign(leave, bit(false));
            assign(enter, bit(false));
        }
        for (Transition t : p.transitions()) {
            at = origin(t);
            int skip = label();
            branch(c.symbols.get(t.from() + ".X"), false, skip);
            branch(leaving.get(t.from()), true, skip);
            branch(value(t.condition(), BOOL), false, skip);
            assign(leaving.get(t.from()), bit(true));
            assign(entering.get(t.to()), bit(true));
            place(skip);
        }
        for (Step s : p.steps()) {
            at = origin(s);
            int skip = label();
            branch(leaving.get(s.name()), false, skip);
            assign(c.symbols.get(s.name() + ".X"), bit(false));
            for (Stmt action : s.actions()) {
                if (action instanceof Assign a && a.kind() == AssignKind.NORMAL) write(a.target(), new Num(0));
                if (action instanceof Act a && (a.verb().equals("START") || a.verb().equals("VALVE"))) {
                    var output = c.io(a.target(), a.verb().equals("START") ? "RUN" : "OPEN", true, at);
                    assign(output, number(0, output.type()));
                }
            }
            place(skip);
        }
        for (Step s : p.steps()) {
            at = origin(s);
            int skip = label();
            branch(entering.get(s.name()), false, skip);
            assign(c.symbols.get(s.name() + ".X"), bit(true));
            assign(c.symbols.get(s.name() + ".T"), number(0, REAL));
            place(skip);
        }
        for (Step s : p.steps()) {
            at = origin(s);
            int skip = label(), actions = label();
            branch(c.symbols.get(s.name() + ".X"), false, skip);
            branch(entering.get(s.name()), true, actions);
            Slot elapsed = c.symbols.get(s.name() + ".T");
            emit(new Compute(ADD, elapsed, elapsed, number(p.scanTicks() / 20.0, REAL)));
            place(actions);
            statements(s.actions());
            place(skip);
        }
        frame = mark;
    }

    private void userBlock(UserFbCall call, Value power) {
        FbDef def = p.functionBlocks().get(call.fbType());
        if (def == null || !call.fbType().equals(c.instances.get(call.instance()))) {
            throw error(at, "instance", call.instance(), call.fbType());
        }
        checkArguments(def.inputs(), call.positionalArgs(), call.namedArgs());
        int skip = label();
        if (power != null && !def.inputs().contains("EN")) branch(power, false, skip);
        // Evaluate all actuals before updating formal inputs, including swapped input pairs.
        Map<Slot, Value> pending = new LinkedHashMap<>();
        Map<Array, Array> pendingText = new LinkedHashMap<>();
        for (int i = 0; i < def.inputs().size(); i++) {
            String key = def.inputs().get(i);
            String field = call.instance() + "." + key;
            Slot slot = c.symbols.get(field);
            Expr supplied = argument(key, i, call.positionalArgs(), call.namedArgs());
            if (c.texts.containsKey(field)) {
                var dst = c.texts.get(field);
                if (supplied != null) pendingText.put(dst, strings.snapshot(supplied, dst.count() - 1));
            } else if (power != null && key.equals("EN")) pending.put(slot, power);
            else if (supplied != null) pending.put(slot, freeze(value(supplied, slot.type())));
        }
        pending.forEach(this::assign);
        pendingText.forEach(strings::copy);
        call("fb:" + call.instance(), List.of(), null);
        place(skip);
    }

    private void industrial(FbCall f, Value power) {
        var layout = c.builtins.get(f.instance());
        if (layout == null || !layout.name().equals(f.type())) throw error(at, "instance", f.instance(), f.type());
        var base = c.bases.get(f.instance());
        if (layout == BlockLayout.CALL) {
            command(f, power, base);
            return;
        }
        var inputs = new LinkedHashMap<String, BlockLayout.Pin>();
        for (var pin : layout.pins) if (pin.input()) inputs.put(pin.name(), pin);
        String primary = FB_TYPES.get(f.type());
        var pending = new LinkedHashMap<Slot, Value>();
        for (var e : f.args().entrySet()) {
            if (power != null && e.getKey().equals(primary)) continue;
            var pin = inputs.remove(e.getKey());
            if (pin == null) throw error(origin(e.getValue()), "argument", e.getKey());
            Value v;
            if (pin.name().equals("PT")) {
                Value seconds = value(e.getValue(), REAL);
                if (seconds instanceof Literal lit) v = number(Math.rint(lit.value().asReal() * 1000.0), INT);
                else {
                    Value ms = op(MUL, REAL, cast(seconds, REAL), number(1000, REAL));
                    v = op(TO_INT, INT, op(ROUND, REAL, ms, null), null);
                }
            } else v = value(e.getValue(), pin.type());
            pending.put(pin.slot(base), v);
        }
        for (var pin : inputs.values()) {
            Value v = power != null && pin.name().equals(primary) ? power : number(pin.defaultValue(), pin.type());
            pending.put(pin.slot(base), v);
        }
        // Inputs may refer to previous values of this very block.
        pending.replaceAll((dst, v) -> v instanceof Slot slot && pending.containsKey(slot) ? freeze(v) : v);
        pending.forEach(this::assign);
        emit(new Industrial(layout.opcode, base.offset()));
    }

    private void command(FbCall f, Value power, Slot base) {
        var spec = c.commands.get(f.instance());
        if (!(f.args().get("CMD") instanceof Str command) || command.value().isBlank() || spec.name != null) {
            throw error(at, "command", f.instance());
        }
        spec.name = command.value();
        // Built-in command replies are named observation points even when only another PLC
        // or the debugger reads them. STATUS belongs to the device, CALL_STATUS to the CPU.
        String fields = switch (spec.name) {
            case "mi:order_count" -> "COUNT";
            case "mi:order_read" -> "ID ITEM QTY DELIVERED REMAIN PRIORITY DEADLINE";
            case "mi:order_deliver" -> "REMAIN FINISHED";
            case "mi:item_id", "mi:inventory_reserve" -> "ID";
            case "mi:recipe_query" -> "COUNT INPUTS FLUIDS OUTPUT DURATION MIN_TEMP";
            case "mi:recipe_input" -> "ITEM QTY";
            case "mi:inventory_count" -> "COUNT AVAILABLE SLOTS";
            case "mi:inventory_commit", "mi:maintain" -> "STATUS";
            case "mi:inventory_release" -> "RELEASED";
            case "mi:device_status" -> "STATUS RECIPE QUOTA BATCHES POWER MAINT";
            case "mi:plc_status", "mi:plc_flash", "mi:plc_start", "mi:plc_stop" ->
                    "GROUP RUNNING FAULT ENABLED CURRENT TRANSFERRING ACCEPTED CONTROL RATE WIRELESS SENT TOTAL TICKS FAILED";
            case "mi:spi" -> "RX CLOCKS CARD";
            case "mi:energy_status" -> "STORED_KJ CAPACITY_KJ SOC";
            default -> "";
        };
        for (String field : ("OK ERR BUSY " + fields).strip().split(" ")) c.commandResult(f.instance(), field, at);
        spec.id = c.mailboxIds.computeIfAbsent(spec.name, ignored -> c.mailboxIds.size() + 1);
        int skip = label();
        Value enabled = power == null ? value(f.args().getOrDefault("EN", new Num(1)), BOOL) : power;
        branch(enabled, false, skip);
        for (var e : f.args().entrySet()) {
            String key = e.getKey();
            if (key.equals("CMD") || key.equals("EN")) continue;
            if (e.getValue() instanceof Str str) spec.strings.put(key, str.value());
            else {
                Type hint = switch (upper(key)) {
                    case "ID", "ITEM", "FLUID", "RECIPE" -> ID;
                    case "HANDLE", "ORDER" -> ORDER_HANDLE;
                    case "INDEX" -> INDEX;
                    default -> REAL;
                };
                Value v = value(e.getValue(), hint);
                Slot arg = c.global("$call." + f.instance() + "." + key, v.type(), 0, at);
                spec.inputs.put(key, arg);
                assign(arg, v);
            }
        }
        assign(base, number(1, INT));
        assign(base.plus(8), number(spec.id, INT));
        assign(base.plus(12), number(base.offset(), INT));
        assign(base.plus(16), number(spec.inputs.size(), INT));
        emit(new Boundary(Reason.CALL));
        emit(new Industrial("MBOX", base.offset()));
        emit(new Boundary(Reason.RETURN));
        place(skip);
    }
}
