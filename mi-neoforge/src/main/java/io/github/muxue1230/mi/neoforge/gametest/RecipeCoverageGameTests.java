package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;

/** 每个现代工业的物品都要有获取途径：某个配方产出它（桶装流体看流体有没有配方产出），或是矿石、创造模式物品。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RecipeCoverageGameTests {
    private RecipeCoverageGameTests() {
    }

    public static Set<String> uncovered(net.minecraft.server.level.ServerLevel level) {
        Set<Item> items = new HashSet<>();
        Set<Fluid> fluids = new HashSet<>();
        var access = level.registryAccess();
        for (RecipeHolder<?> h : level.getRecipeManager().getRecipes()) {
            if (h.value() instanceof ProcessRecipe p) {
                p.itemOutputs().forEach(o -> items.add(o.stack().getItem()));
                p.fluidOutputs().forEach(o -> fluids.add(o.fluid()));
            } else {
                ItemStack r = h.value().getResultItem(access);
                if (!r.isEmpty()) items.add(r.getItem());
            }
        }
        Set<String> missing = new TreeSet<>();
        for (Item item : BuiltInRegistries.ITEM) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            if (!id.getNamespace().equals(MiConstants.MOD_ID) || items.contains(item)) continue;
            String path = id.getPath();
            if (path.startsWith("creative_") || path.endsWith("_ore")) continue;
            // 矿石方块掉落的原矿（闪锌矿、铝土矿……）
            if (BuiltInRegistries.BLOCK.containsKey(MiConstants.id(path + "_ore"))) continue;
            if (item instanceof BucketItem b && fluids.contains(b.content)) continue;
            // 海水由海水泵从世界里抽取，不靠配方
            if (path.equals("seawater_bucket")) continue;
            // 遗留占位方块只由重映射产生
            if (path.equals("legacy_placeholder")) continue;
            // 旧勘探笔记只在废弃矿井宝箱里找到
            if (path.equals("deposit_survey_note")) continue;
            // 不合格合金由电弧炉按实际投料成分判定产出（配比投料模式，见 AlloyGameTests）
            if (path.equals("off_spec_alloy")) continue;
            // 废旧易损钢件由换件产出（见 MaintenanceGameTests，可进电弧炉回炉）
            if (path.startsWith("worn_")) continue;
            // 产物统一：MI 物品被替代成外部模组同种物品后，改为校验替代目标物品有配方产出
            if (io.github.muxue1230.mi.process.OutputUnification.replaced(item)
                    && items.contains(io.github.muxue1230.mi.process.OutputUnification.apply(new ItemStack(item)).getItem())) continue;
            missing.add(path);
        }
        return missing;
    }

    @GameTest(template = TEMPLATE)
    public static void everyItemHasARecipe(GameTestHelper h) {
        Set<String> missing = uncovered(h.getLevel());
        if (!missing.isEmpty()) {
            System.out.println("[mi-coverage] " + missing.size() + " " + missing);
            h.fail("没有配方的物品 " + missing.size() + " 个：" + missing);
        }
        h.succeed();
    }
}
