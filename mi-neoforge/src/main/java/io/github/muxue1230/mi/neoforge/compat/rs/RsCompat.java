package io.github.muxue1230.mi.neoforge.compat.rs;

import com.refinedmods.refinedstorage.api.network.Network;
import com.refinedmods.refinedstorage.api.network.impl.node.AbstractNetworkNode;
import com.refinedmods.refinedstorage.api.network.node.NetworkNode;
import com.refinedmods.refinedstorage.api.network.storage.StorageNetworkComponent;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.common.api.support.network.NetworkNodeContainerProvider;
import com.refinedmods.refinedstorage.common.support.resource.ItemResource;
import com.refinedmods.refinedstorage.neoforge.api.RefinedStorageNeoForgeApi;
import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.inventory.InventoryProvider;
import io.github.muxue1230.mi.api.inventory.InventoryView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Refined Storage 2 兼容（C1 / D2）：只读。
 * <p>
 * 与 AE2 对称：库存传感器 / PLC 贴着任意连在 RS2 网络上的方块（控制器、驱动器、线缆等）时，
 * 现代工业的库存接口看到的是整个 RS2 存储网络的物品；不提供取货句柄（仓储深度对接归 MI: Storage）。
 */
public final class RsCompat {
    /** 与 AE2 相同的优先级（50），高于平台内置物品能力（0）。 */
    public static final int PRIORITY = 50;

    private RsCompat() {}

    public static void init() {
        MiApi.inventory().registerProvider(PRIORITY, new InventoryProvider() {
            @Override
            public @Nullable InventoryView view(ServerLevel level, BlockPos pos, @Nullable Direction side) {
                return networkView(level, pos, side);
            }
        });
    }

    static @Nullable InventoryView networkView(ServerLevel level, BlockPos pos, @Nullable Direction side) {
        var cap = RefinedStorageNeoForgeApi.INSTANCE.getNetworkNodeContainerProviderCapability();
        NetworkNodeContainerProvider provider = side == null ? null : level.getCapability(cap, pos, side);
        if (provider == null) provider = level.getCapability(cap, pos, null);
        if (provider == null) {
            for (Direction d : Direction.values()) {
                provider = level.getCapability(cap, pos, d);
                if (provider != null) break;
            }
        }
        if (provider == null) return null;

        Network network = null;
        for (var container : provider.getContainers()) {
            NetworkNode node = container.getNode();
            if (node == null) continue;
            if (node instanceof AbstractNetworkNode ann && !ann.isActive()) continue;
            if (node.getNetwork() != null) {
                network = node.getNetwork();
                break;
            }
        }
        if (network == null) return null;

        StorageNetworkComponent storage = network.getComponent(StorageNetworkComponent.class);
        if (storage == null) return null;

        List<ItemStack> stacks = new ArrayList<>();
        for (ResourceAmount ra : storage.getAll()) {
            if (ra.resource() instanceof ItemResource itemRes && ra.amount() > 0) {
                stacks.add(itemRes.toItemStack((int) Math.min(Integer.MAX_VALUE, ra.amount())));
            }
        }
        return new InventoryView() {
            @Override public int slots() { return stacks.size(); }
            @Override public ItemStack get(int slot) { return stacks.get(slot).copy(); }
        };
    }
}
