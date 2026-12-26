package io.github.muxue1230.mi.plc.cpu;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cisc.CiscInstruction;
import io.github.muxue1230.mi.plc.isa.EncodingException;
import io.github.muxue1230.mi.plc.runtime.Binary;

import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.WeakHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** Tier 1 is advisory. Neither the server nor the scan worker waits for the compiler.
 * Only the CPU owns a strong reference to its active image outside a short compile request. */
final class BlockCache {
    static final int WARM_SCANS = 8, WARM_CYCLES = 4096;
    static final int MAX_BLOCKS = 128;
    private static final int MAX_IMAGES = 128, MAX_LIVE = 4096, SLOTS = 2048;
    private static final LinkedHashMap<Key, WeakReference<BlockCache>> IMAGES = new LinkedHashMap<>();
    private static final WeakHashMap<HotBlock, Boolean> LIVE = new WeakHashMap<>();
    private static final int MAX_REQUESTS = 64;
    private static final Semaphore REQUESTS = new Semaphore(MAX_REQUESTS);
    private static final ThreadPoolExecutor COMPILER = new ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(MAX_REQUESTS), Thread.ofPlatform().daemon().name("mi-plc-compiler").factory());

    private record Key(String text, String mask, int base, Target active, Target installed,
                       Processor.Schedule schedule, long version, int waits) {}
    private record Entry(int pc, HotBlock block) {}

    private final AtomicReferenceArray<Entry> slots = new AtomicReferenceArray<>(SLOTS);
    private final AtomicBoolean pending = new AtomicBoolean();
    private final Key key;
    private final byte[] text, mask;
    private final int shift;
    private volatile boolean full;
    private int compiled;

    private BlockCache(Key key, byte[] text, byte[] mask) {
        this.key = key;
        this.text = text;
        this.mask = mask;
        shift = key.active.isa() == Target.Isa.RISC ? 2 : 0;
    }

    static BlockCache acquire(Processor cpu, Processor.Schedule schedule, long version) {
        var active = cpu.bus.target();
        var section = cpu.boot.firmware().text(active.isa());
        int base = section.address();
        var text = cpu.bus.executableCopy(base);
        var mask = cpu.risc ? cpu.bus.executableCopy(Region.MASK_ROM.base) : new byte[0];
        var key = new Key(Binary.digest(text), Binary.digest(mask), base, active,
                cpu.boot.hardware().cpu(), schedule, version, cpu.bus.bridge().waits());
        synchronized (IMAGES) {
            var ref = IMAGES.get(key);
            var cached = ref == null ? null : ref.get();
            if (cached != null) return cached;
            IMAGES.values().removeIf(value -> value.refersTo(null));
            if (IMAGES.size() >= MAX_IMAGES) IMAGES.pollFirstEntry();
            var table = new BlockCache(key, text, mask);
            IMAGES.put(key, new WeakReference<>(table));
            return table;
        }
    }

    private int index(int pc) { return (pc >>> shift) & (SLOTS - 1); }

    HotBlock at(int pc) {
        var slot = slots.get(index(pc));
        if (slot != null) return slot.pc == pc ? slot.block : null;
        // A burst of different images can saturate the compiler. Fall through to
        // Tier 0 until a slot opens, keeping the image eligible on its next hit.
        if (!full && !pending.get() && mapped(pc) && REQUESTS.availablePermits() > 0
                && pending.compareAndSet(false, true)) {
            if (!REQUESTS.tryAcquire()) {
                pending.set(false);
                return null;
            }
            try {
                COMPILER.execute(() -> {
                    try {
                        populate(pc);
                    } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
                        full = true;
                        System.getLogger(BlockCache.class.getName()).log(System.Logger.Level.WARNING,
                                "PLC block compilation disabled for this image", failure);
                    } finally {
                        REQUESTS.release();
                        pending.set(false);
                    }
                });
            } catch (RejectedExecutionException busy) {
                REQUESTS.release();
                pending.set(false);
            }
        }
        return null;
    }

    // Only complete aligned instructions in the two immutable RISC images.
    boolean containsWord(int pc) {
        return (pc & 3) == 0 && (pc >= key.base && pc - key.base <= text.length - 4
                || pc >= Region.MASK_ROM.base && pc - Region.MASK_ROM.base <= mask.length - 4);
    }

    private boolean mapped(int pc) {
        return pc >= key.base && pc - key.base < text.length
                || pc >= Region.MASK_ROM.base && pc - Region.MASK_ROM.base < mask.length;
    }

    private static synchronized boolean retain(HotBlock block) {
        if (LIVE.size() >= MAX_LIVE) return false;
        LIVE.put(block, Boolean.TRUE);
        return true;
    }

    // A bounded linear decode after a hot miss also covers short fall-throughs.
    // Indirect destinations are discovered on later misses. A slot collision only
    // loses acceleration. It can never select a block for another address.
    synchronized void populate(int pc) throws ReflectiveOperationException {
        if (!mapped(pc) || full) return;
        int base = pc >= key.base ? key.base : Region.MASK_ROM.base;
        var bytes = pc >= key.base ? text : mask;
        int end = Math.min(base + bytes.length, pc + 192);
        while (pc < end && slots.get(index(pc)) == null) {
            var block = new BlockCompiler(key.active, key.schedule, key.waits).compile(bytes, base, pc);
            if (block != null && !retain(block)) {
                full = true;
                return;
            }
            slots.set(index(pc), new Entry(pc, block));
            if (block != null) {
                if (++compiled >= MAX_BLOCKS) { full = true; return; }
                pc = block.last.next();
            } else if (shift == 2) pc += 4;
            else {
                try {
                    pc += CiscInstruction.decode(key.active, bytes, pc - base).length();
                } catch (EncodingException truncated) {
                    return;
                }
            }
        }
    }
}
