package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.capability.CapabilitySet;
import io.github.muxue1230.mi.api.capability.StructureCapability;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.machine.MachineStatus;
import io.github.muxue1230.mi.api.multiblock.DropSink;
import io.github.muxue1230.mi.api.multiblock.StructureContext;
import io.github.muxue1230.mi.api.multiblock.StructureLogic;
import io.github.muxue1230.mi.api.multiblock.SuspendReason;
import io.github.muxue1230.mi.api.room.RoomApi;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.ControlWritable;
import io.github.muxue1230.mi.machines.research.Experiment;
import io.github.muxue1230.mi.machines.research.LabProject;
import io.github.muxue1230.mi.machines.research.Prototype;
import io.github.muxue1230.mi.machines.research.Prototype.Mode;
import io.github.muxue1230.mi.machines.research.Prototype.Subject;
import io.github.muxue1230.mi.machines.research.TechnicalDossierItem;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.EnumMap;
import java.util.List;

/** The lab never starts a job on tick. Only LabSession can authorize a physical trial. */
public final class ResearchLabLogic implements StructureLogic, ControlWritable {
    public static final ResourceLocation TYPE = MiConstants.id("research_lab");
    private static final List<StructureCapability> TOOLS = List.of("sectioning", "microscopy", "spectrometry").stream()
            .map(s -> StructureCapability.byId(MiConstants.id("analysis/" + s))).toList();

    private final EnumMap<Subject, LabProject> projects = new EnumMap<>(Subject.class);
    private StructureContext context;
    private Subject owed;
    private CompoundTag review;
    private int run, test, failStep, probe, observed, metric;
    private long lastTick = Long.MIN_VALUE;

    public ResearchLabLogic(CompoundTag parameters) {
        for (Subject s : Subject.values()) projects.put(s, new LabProject(s));
    }

    public LabProject project(Subject s) { return projects.get(s); }

    static ItemStack dossier(Subject s, Mode m) {
        return TechnicalDossierItem.of(MiItems.TECHNICAL_DOSSIER.get(), MiConstants.id(s.id + m.suffix));
    }

    static int cleanliness(StructureContext ctx, CapabilitySet caps) {
        return (int) Math.min(10, caps.getOrZero(ProcessMachineLogic.CLEANLINESS)
                + (long) MiApi.rooms().property(ctx.level(), ctx.controllerPos(), RoomApi.CLEANLINESS));
    }

    static boolean equipped(CapabilitySet caps) {
        return TOOLS.stream().allMatch(cap -> caps.getOrZero(cap) > 0);
    }

    static boolean running(StructureContext ctx) {
        return ctx.status() != MachineStatus.OFF && ctx.status() != MachineStatus.FAULT;
    }

    @Override public int tickInterval() { return 20; }
    @Override public void onFormed(StructureContext ctx) { context = ctx; }
    @Override public void onSuspended(StructureContext ctx, SuspendReason reason) { context = null; }

    @Override
    public void tick(StructureContext ctx, int dt) {
        if (owed != null) {
            var fs = FacilityStorage.of(ctx.level(), ctx.controllerPos());
            if (fs != null && fs.itemOut() != null) {
                var out = fs.itemOut();
                for (int slot = 0; slot < out.getContainerSize(); slot++) {
                    if (!out.getItem(slot).isEmpty()) continue;
                    out.setItem(slot, dossier(owed, Mode.STANDARD));
                    owed = null;
                    fs.changed();
                    break;
                }
            }
        }
        ctx.idle();
        ctx.setActive(false);
    }

    @Override
    public void onDismantled(StructureContext ctx, DropSink drops) {
        if (owed != null) drops.item(dossier(owed, Mode.STANDARD));
        owed = null;
        context = null;
    }

    /** LAB_TEST 1..30 selects a saved draft and condition. There is no inventory operation here. */
    @Override
    public boolean writeControl(String field, double value) {
        if (!"LAB_TEST".equals(field)) return false;
        if (value == 0) return true; // Safe state / idle command. Keep the previous reading.
        if (!Double.isFinite(value) || value < 1 || value != Math.rint(value)
                || context == null || !running(context) || lastTick == context.gameTime()) return false;
        int i = 0;
        for (Subject s : Subject.values()) {
            for (Mode m : s.modes()) {
                if (++i != value) continue;
                LabProject p = project(s);
                if (!p.started()) return false;
                var trace = Experiment.run(p.draft(), m);
                var failure = trace.failure();
                test = i;
                run = run == Integer.MAX_VALUE ? 1 : run + 1;
                failStep = failure == null ? 0 : trace.clock(failure.step());
                probe = failure == null ? 0 : failure.probe() + 1;
                observed = failure == null ? 0 : failure.observed();
                metric = failure == null ? 0 : failure.metric().ordinal() + 1;
                lastTick = context.gameTime();
                context.markDirty();
                return true;
            }
        }
        return false;
    }

    @Override
    public void writeDataPoints(DataPointSink sink) {
        sink.put("lab_run", run);
        sink.put("lab_test", test);
        sink.put("lab_pass", run > 0 && metric == 0);
        sink.put("lab_step", failStep);
        sink.put("lab_probe", probe);
        sink.put("lab_value", observed);
        sink.put("lab_metric", metric);
        if (review != null) sink.put("lab_review", true);
    }

    @Override
    public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
        for (Subject s : Subject.values()) tag.putInt(s.id, project(s).draft().code());
    }

    @Override
    public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
        for (Subject s : Subject.values()) {
            if (tag.contains(s.id, net.minecraft.nbt.Tag.TAG_INT)) project(s).importDraft(tag.getInt(s.id));
        }
    }

    CompoundTag snapshot() {
        CompoundTag tag = new CompoundTag();
        for (Subject s : Subject.values()) tag.put(s.id, project(s).save());
        tag.putBoolean("review", review != null);
        tag.putIntArray("test", new int[]{run, test, failStep, probe, observed, metric});
        return tag;
    }

    @Override
    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put("lab", snapshot());
        if (owed != null) tag.putString("owed", owed.id);
        if (review != null) tag.put("legacy_review", review.copy());
    }

    @Override
    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag data = tag.getCompound("lab");
        owed = null;
        review = tag.contains("legacy_review") ? tag.getCompound("legacy_review").copy() : null;
        for (Subject s : Subject.values()) {
            project(s).load(data.getCompound(s.id));
            if (s.id.equals(tag.getString("owed")) && project(s).started()) owed = s;
        }
        int[] history = data.getIntArray("test");
        if (history.length != 6) history = new int[6];
        run = history[0];
        test = history[1];
        failStep = history[2];
        probe = history[3];
        observed = history[4];
        metric = history[5];
        if (!tag.contains("lab") && (tag.getInt("batches") != 0 || tag.getBoolean("finished"))) migrate(tag);
    }

    /** Old process batches were persisted only after taking the star and sample. A blocked
     * completed batch is owed exactly one dossier. Preserve ambiguous custom jobs for review. */
    private void migrate(CompoundTag tag) {
        String recipe = tag.getCompound("progress").getString("recipe");
        // Only these four batch recipes existed before the interactive laboratory.
        for (Subject s : new Subject[]{Subject.CELL, Subject.IGBT, Subject.SPINDLE, Subject.CPU}) {
            if (tag.getInt("batches") == 1 && recipe.equals("mi:reverse_engineering/" + s.id)) {
                project(s).start();
                if (tag.getBoolean("finished")) owed = s;
                return;
            }
        }
        review = tag.copy();
    }
}
