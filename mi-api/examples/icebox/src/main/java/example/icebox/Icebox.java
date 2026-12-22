package example.icebox;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.plc.PlcApi;
import io.github.muxue1230.mi.api.plc.PlcCall;
import io.github.muxue1230.mi.api.plc.PlcCommand;
import io.github.muxue1230.mi.api.plc.PlcContext;
import io.github.muxue1230.mi.api.storage.StorageCondition;
import io.github.muxue1230.mi.api.storage.StorageEnvironment;
import io.github.muxue1230.mi.api.unit.Temperature;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

import java.util.Map;

@Mod(Icebox.MOD_ID)
public final class Icebox {
    public static final String MOD_ID = "mi_icebox";
    private static final ResourceLocation SEALED = ResourceLocation.fromNamespaceAndPath("mi_storage", "sealed");

    public Icebox(IEventBus bus) {
        bus.addListener(this::setup);
    }

    private void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            MiApi.storage().registerCondition(new ColdChain());
            MiApi.plc().registerCall(new CountBelow());
        });
    }

    private record ColdChain() implements StorageCondition {
        @Override public ResourceLocation id() { return ResourceLocation.fromNamespaceAndPath(MOD_ID, "cold_chain"); }
        @Override public boolean appliesTo(ItemStack stack) { return stack.is(Items.BLUE_ICE); }

        @Override public boolean test(StorageEnvironment environment, ItemStack stack) {
            return environment.has(SEALED) && environment.temperature() <= Temperature.ofCelsius(-18);
        }
    }

    private record CountBelow() implements PlcCommand {
        private static final PlcCall SCHEMA = PlcCall.of(12, PlcCall.Effect.READ, Map.of(), Map.of());

        @Override public ResourceLocation id() { return ResourceLocation.fromNamespaceAndPath(MOD_ID, "count"); }
        @Override public PlcCall schema() { return SCHEMA; }

        @Override public Status execute(PlcContext ctx, CompoundTag args, CompoundTag out) {
            // Limit the read to the adjacent block. No player-supplied world coordinates or chunk loads.
            var below = ctx.plcPos().below();
            var view = MiApi.inventory().view(ctx.level(), below, net.minecraft.core.Direction.UP);
            int cost = PlcApi.inventoryCost(view.slots());
            if (cost > MiApi.plc().budgetPerScan()) {
                out.putString("error", "mi_icebox.error.too_large");
                return Status.FAILED;
            }
            if (!ctx.spend(cost)) return Status.PENDING;
            out.putLong("count", view.count(s -> s.is(Items.BLUE_ICE)));
            return Status.DONE;
        }
    }
}
