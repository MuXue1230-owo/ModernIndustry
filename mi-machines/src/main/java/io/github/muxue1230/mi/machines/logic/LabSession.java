package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.multiblock.StructureState;
import io.github.muxue1230.mi.core.registry.MiSounds;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.gui.LabPayload;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import io.github.muxue1230.mi.machines.research.Experiment;
import io.github.muxue1230.mi.machines.research.LabProject;
import io.github.muxue1230.mi.machines.research.Prototype;
import io.github.muxue1230.mi.machines.research.Prototype.Mode;
import io.github.muxue1230.mi.machines.research.Prototype.Subject;
import io.github.muxue1230.mi.machines.research.ResearchTopics;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.multiblock.match.StructureMatcher;
import io.github.muxue1230.mi.multiblock.world.StructureWorlds;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static io.github.muxue1230.mi.machines.gui.LabPayload.*;
import static io.github.muxue1230.mi.machines.logic.ResearchLabLogic.*;

/**
 * One server menu, at most one disposable confirmation. Everything except the electricity
 * belongs to the same controller NBT. A quote never reserves stock or starts an order.
 */
public final class LabSession {
    private final ControllerBlockEntity be;
    private final ResearchLabLogic lab;
    private Quote pending;
    private CompoundTag bill;
    private String message = "";
    private int event, subject;
    private static final int EXPIRY = 400;

    public LabSession(ControllerBlockEntity be, ResearchLabLogic lab) {
        this.be = be;
        this.lab = lab;
    }

    private record Quote(LabPayload request, long until, Object structure, ResearchTopics.Topic topic,
                         List<ItemStack> before, List<ItemStack> outputs, EnergyPortBlockEntity energy) {
        boolean matches(Plan plan) {
            return topic == plan.topic && energy == plan.energy && same(before, plan.input.items()) && same(outputs, plan.output.items());
        }

        private static boolean same(List<ItemStack> a, List<ItemStack> b) {
            if (a.size() != b.size()) return false;
            for (int i = 0; i < a.size(); i++) if (!ItemStack.matches(a.get(i), b.get(i))) return false;
            return true;
        }
    }

    private static List<ItemStack> snapshot(ItemPortBlockEntity slots) {
        return slots.items().stream().map(ItemStack::copy).toList();
    }

    public CompoundTag view() {
        if (pending != null && be.context().gameTime() > pending.until) {
            pending = null;
            bill = null;
            message = "expired";
            event++;
        }
        CompoundTag data = lab.snapshot();
        data.putInt("clean", cleanliness(be.context(), be.context().capabilities()));
        data.putInt("event", event);
        data.putInt("subject", subject);
        data.putString("message", message);
        if (bill != null) data.put("bill", bill.copy());
        return data;
    }

    public String handle(LabPayload packet) {
        Quote quote = pending;
        pending = null;
        bill = null;
        event++;
        subject = packet.subject();
        message = process(packet, quote);
        return message;
    }

    private String process(LabPayload packet, Quote quote) {
        if (!packet.valid() || packet.action() == CANCEL) return "";
        var ctx = be.context();
        var inst = be.instance();
        if (be.isRemoved() || inst == null || be.logic() != lab || be.state() != StructureState.FORMED
                || !inst.allChunksLoaded() || ctx.level().getBlockEntity(ctx.controllerPos()) != be) return "broken";
        var s = Subject.values()[packet.subject()];
        var mode = Mode.values()[packet.mode()];
        var p = lab.project(s);
        if (p.revision() != packet.revision()) return "conflict";
        var draft = new Prototype(s, packet.code());
        var reference = new Prototype(s, packet.reference());
        if (packet.action() == SAVE) {
            if (packet.ticket() != 0 || !p.started()) return "locked";
            p.saveDraft(draft, reference);
            ctx.markDirty();
            return "saved";
        }
        if (packet.ticket() != 0 && (quote == null || !quote.request.equals(packet)
                || quote.structure != inst || ctx.gameTime() > quote.until)) return "expired";
        if (packet.action() == START && p.started()) return "started";
        if (packet.action() == RESTORE && (s != Subject.CPU || (p.passed() & Mode.STANDARD.bit()) != 0)) return "locked";
        if (packet.action() == VERIFY && !p.available(mode)) return "locked";

        var fs = FacilityStorage.of(ctx.level(), ctx.controllerPos());
        if (fs == null || fs.itemIn() == null || fs.itemOut() == null) return "broken";
        var topic = ResearchTopics.INSTANCE.get(MiConstants.id(s.id + (packet.action() == VERIFY ? mode.suffix : ""))).orElse(null);
        if (topic == null || topic.trial().isEmpty() || topic.sample().filter(MiConstants.id(s.sample)::equals).isEmpty()) return "rules";
        var ports = PortSet.of(ctx);
        var energy = ports.energy.stream().filter(e -> e.medium().equals(EnergyMedium.ELECTRIC)).findFirst().orElse(null);
        Plan plan = new Plan(topic, fs.itemIn(), fs.itemOut(), energy, packet, draft, mode);
        if (packet.ticket() != 0 && !quote.matches(plan)) return "changed";
        if (!running(ctx)) return "off";
        // Do a live match before charging. Module changes can precede the scheduled structure recheck.
        var world = StructureWorlds.getIfPresent(ctx.level());
        if (world == null) return "broken";
        var match = StructureMatcher.tryForm(ctx.level(), ctx.controllerPos(), be.facing(), inst.definition(), world.index(), inst.id());
        if (!match.success() || !equipped(match.capabilities()) || !match.ports().equals(inst.ports())) return "broken";
        if (cleanliness(ctx, match.capabilities()) < 2) return "clean";
        String problem = plan.problem();
        if (packet.ticket() == 0) {
            long ticket = 0;
            if (problem.isEmpty()) {
                ticket = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
                pending = new Quote(packet.withTicket(ticket), ctx.gameTime() + EXPIRY, inst, topic,
                        snapshot(plan.input), snapshot(plan.output), energy);
            }
            bill = plan.preview(packet, ticket);
            return problem;
        }
        if (!problem.isEmpty()) return problem;
        if (plan.joules > 0 && !energy.drawExact(plan.joules)) return "energy";
        // No external handlers or deferred callbacks between the inventory changes and the receipt.
        String result = plan.commit(p, reference, packet.action());
        fs.changed();
        // Quotes, virtual experiments and restored dossiers consume no
        // physical sample. Only a committed opening or trial makes a sound.
        if (packet.action() == START || packet.action() == VERIFY) {
            var cue = packet.action() == START ? MiSounds.LAB_OPEN
                    : plan.test.pass() ? MiSounds.LAB_PASS : MiSounds.LAB_FAIL;
            ctx.level().playSound(null, ctx.controllerPos(), cue.get(), net.minecraft.sounds.SoundSource.BLOCKS, 0.67f, 1f);
        }
        return result;
    }

    private static final class Plan {
        final ResearchTopics.Topic topic;
        final ItemPortBlockEntity input, output;
        final EnergyPortBlockEntity energy;
        final List<ItemStack> after;
        final ListTag materials = new ListTag();
        final Experiment test;
        final ItemStack reward;
        final int joules;
        int destination = -1;
        boolean missing;

        Plan(ResearchTopics.Topic topic, ItemPortBlockEntity input, ItemPortBlockEntity output, EnergyPortBlockEntity energy,
             LabPayload packet, Prototype design, Mode mode) {
            this.topic = topic;
            this.input = input;
            this.output = output;
            this.energy = energy;
            after = snapshot(input);
            test = packet.action() == VERIFY ? Experiment.run(design, mode) : null;
            joules = packet.action() == RESTORE ? 0 : 100_000 * (test == null ? 1 : mode.sets);
            if (packet.action() == RESTORE) {
                require(dossier(Subject.CPU, Mode.STANDARD), 1, true);
            } else if (packet.action() == START) {
                require(new ItemStack(Items.NETHER_STAR), 1, false);
                require(new ItemStack(BuiltInRegistries.ITEM.get(topic.sample().orElseThrow())), 1, false);
            } else {
                for (var part : topic.trial()) {
                    require(new ItemStack(BuiltInRegistries.ITEM.get(part.item())), part.count() * mode.sets, false);
                }
            }
            reward = test != null && test.pass() ? dossier(design.subject(), mode) : ItemStack.EMPTY;
            if (!reward.isEmpty()) {
                for (int i = 0; i < output.getContainerSize(); i++) {
                    var current = output.getItem(i);
                    if (current.isEmpty() || (ItemStack.isSameItemSameComponents(current, reward)
                            && current.getCount() < output.getMaxStackSize(reward))) {
                        destination = i;
                        break;
                    }
                }
            }
        }

        private void require(ItemStack exact, int count, boolean keep) {
            int have = 0, left = count;
            for (ItemStack stack : after) {
                if (!ItemStack.isSameItemSameComponents(stack, exact)) continue;
                have += stack.getCount();
                int n = Math.min(left, stack.getCount());
                if (!keep) stack.shrink(n);
                left -= n;
            }
            missing |= left != 0;
            var cost = new CompoundTag();
            cost.putString("item", BuiltInRegistries.ITEM.getKey(exact.getItem()).toString());
            cost.putInt("need", count);
            cost.putInt("have", have);
            cost.putBoolean("keep", keep);
            materials.add(cost);
        }

        String problem() {
            if (missing) return "short";
            if (joules > 0 && (energy == null || energy.buffer().stored() < joules)) return "energy";
            if (!reward.isEmpty() && destination < 0) return "full";
            return "";
        }

        CompoundTag preview(LabPayload packet, long ticket) {
            var tag = new CompoundTag();
            tag.putInt("action", packet.action());
            tag.putInt("subject", packet.subject());
            tag.putInt("mode", packet.mode());
            tag.putInt("code", packet.code());
            tag.putInt("ref", packet.reference());
            tag.putInt("rev", packet.revision());
            tag.putLong("ticket", ticket);
            tag.putInt("energy", joules);
            tag.putLong("stored", energy == null ? 0 : energy.buffer().stored());
            tag.putBoolean("pass", test != null && test.pass());
            tag.put("materials", materials);
            return tag;
        }

        String commit(LabProject project, Prototype reference, int action) {
            if (action == RESTORE) {
                project.restoreProcessor();
                return "restored";
            }
            for (int i = 0; i < after.size(); i++) {
                var next = after.get(i);
                if (!ItemStack.matches(input.getItem(i), next)) input.items().set(i, next.isEmpty() ? ItemStack.EMPTY : next);
            }
            if (action == START) {
                project.start();
                return "opened";
            }
            if (destination >= 0) {
                var stack = output.getItem(destination);
                if (stack.isEmpty()) output.items().set(destination, reward);
                else stack.grow(1);
            }
            project.record(test, reference);
            return test.pass() ? "passed" : "failed";
        }
    }
}
