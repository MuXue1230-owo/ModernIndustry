package io.github.muxue1230.mi.neoforge.client;

import io.github.muxue1230.mi.plc.peripheral.SpiHid;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

import static io.github.muxue1230.mi.machines.control.plc.MatrixInput.*;
import static org.lwjgl.glfw.GLFW.*;

/** Per-screen consent, bounded key edges and heartbeats. No access to other windows or clipboard. */
final class MatrixControls {
    private final BlockPos pos;
    private final Consumer<Request> send;
    private final List<Integer> pending = new ArrayList<>(MAX_EVENTS);
    private final BitSet keys = new BitSet(349);
    private long session;
    private int sequence, silent, heartbeat, x = 320, y = 180, buttons;
    private boolean active, moved, virtualWin;
    private double horizontal, vertical;
    private String hint = "mi.matrix.warn";

    MatrixControls(BlockPos pos, Consumer<Request> send) {
        this.pos = pos;
        this.send = send;
    }

    boolean active() { return active; }
    boolean waiting() { return session != 0 && !active; }
    boolean win() { return virtualWin; }
    String hint() { return hint; }

    void request() {
        if (session != 0) return;
        session = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        silent = heartbeat = sequence = 0;
        hint = "mi.matrix.pending";
        send.accept(new Request(pos, session, OPEN, x, y, List.of()));
    }

    void reply(Reply reply) {
        if (session == 0 || reply.session() != session || !reply.pos().equals(pos)) return;
        if (reply.state() != GRANTED) {
            release(reply.state() == BUSY ? "mi.matrix.busy" : "mi.matrix.denied");
            return;
        }
        silent = 0;
        active = true;
        hint = "mi.matrix.locked";
    }

    void release() { release("mi.matrix.released"); }

    private void release(String message) {
        if (session == 0) return;
        long closing = session;
        session = 0;
        active = moved = virtualWin = false;
        buttons = 0;
        x = 320;
        y = 180;
        horizontal = vertical = 0;
        pending.clear();
        keys.clear();
        hint = message;
        // Release locally before talking to the server, including on a lost connection.
        send.accept(new Request(pos, closing, CLOSE, 0, 0, List.of()));
    }

    void tick(boolean focused) {
        if (session == 0) return;
        if (!focused || ++silent >= TIMEOUT) {
            release(focused ? "mi.matrix.denied" : "mi.matrix.released");
            return;
        }
        if (!active || ++heartbeat < 10 && !moved && pending.isEmpty()) return;
        heartbeat = 0;
        moved = false;
        var request = new Request(pos, session, ++sequence, x, y, pending);
        pending.clear();
        send.accept(request);
    }

    private void edge(int word) {
        if (!active || !SpiHid.valid(word)) return;
        if (pending.size() == MAX_EVENTS) {
            // Do not deliver half of a key chord when the local frame is full.
            release("mi.matrix.denied");
            return;
        }
        pending.add(word);
    }

    boolean key(int key, int action, int modifiers) {
        if (session == 0) return false;
        int escape = GLFW_MOD_CONTROL | GLFW_MOD_ALT;
        if (key == GLFW_KEY_Z && action != GLFW_RELEASE && (modifiers & escape) == escape) {
            release();
            return true;
        }
        if (!active) return false;
        if (action == GLFW_REPEAT || key < 0 || key > GLFW_KEY_LAST || !SpiHid.valid(SpiHid.DOWN | key))
            return true;
        boolean down = action == GLFW_PRESS;
        if (keys.get(key) == down) return true;
        keys.set(key, down);
        if (key != GLFW_KEY_LEFT_SUPER || !virtualWin) edge((down ? SpiHid.DOWN : SpiHid.UP) | key);
        return true;
    }

    void move(int px, int py) {
        if (!active || !SpiHid.position(px, py) || x == px && y == py) return;
        x = px;
        y = py;
        moved = true;
    }

    void button(int button, boolean down) {
        if (!active || button < 0 || button > 7) return;
        int mask = down ? buttons | (1 << button) : buttons & ~(1 << button);
        if (mask != buttons) edge(SpiHid.BUTTONS | (buttons = mask));
    }

    void wheel(double dx, double dy) {
        if (!active || !Double.isFinite(dx) || !Double.isFinite(dy)) return;
        horizontal += dx;
        vertical += dy;
        int h = (int) Math.clamp(horizontal, -2048, 2047);
        int v = (int) Math.clamp(vertical, -2048, 2047);
        horizontal -= (int) horizontal;
        vertical -= (int) vertical;
        if (h != 0) edge(SpiHid.HORIZONTAL | (h & 4095));
        if (v != 0) edge(SpiHid.WHEEL | (v & 4095));
    }

    void toggleWin() {
        if (!active) return;
        virtualWin = !virtualWin;
        if (!keys.get(GLFW_KEY_LEFT_SUPER)) edge((virtualWin ? SpiHid.DOWN : SpiHid.UP) | GLFW_KEY_LEFT_SUPER);
    }

    /** Synthesize only guest words. Do not release a modifier held by a physical key. */
    void chord(int... chord) {
        for (int code : chord) if (!keys.get(code)) edge(SpiHid.DOWN | code);
        for (int i = chord.length - 1; i >= 0; i--)
            if (!keys.get(chord[i])) edge(SpiHid.UP | chord[i]);
    }
}
