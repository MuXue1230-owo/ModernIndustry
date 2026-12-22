package io.github.muxue1230.mi.material;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.material.FormKind;
import io.github.muxue1230.mi.api.material.MaterialForm;
import io.github.muxue1230.mi.core.registry.MiRegistries;
import io.github.muxue1230.mi.material.alloy.AlloyManager;
import io.github.muxue1230.mi.material.item.MaterialItem;
import io.github.muxue1230.mi.platform.FluidHandle;
import io.github.muxue1230.mi.platform.FluidSpec;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.platform.Registrar;
import io.github.muxue1230.mi.platform.RegistryRef;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** mi-material 的初始化：加载材料、自动注册材料物品、注册合金数据。 */
public final class MiMaterials {
    private static final Map<ResourceLocation, Map<ResourceLocation, RegistryRef<MaterialItem>>> ITEMS = new LinkedHashMap<>();
    private static final Map<ResourceLocation, Map<ResourceLocation, FluidHandle>> FLUIDS = new LinkedHashMap<>();
    private static final Map<ResourceLocation, Map<ResourceLocation, RegistryRef<MaterialItem>>> ITEMS_VIEW = readOnly(ITEMS);
    private static final Map<ResourceLocation, Map<ResourceLocation, FluidHandle>> FLUIDS_VIEW = readOnly(FLUIDS);

    /** 两层都只读的视图（内层在注册期仍会增长，视图随之可见）。 */
    private static <V> Map<ResourceLocation, Map<ResourceLocation, V>> readOnly(Map<ResourceLocation, Map<ResourceLocation, V>> map) {
        return new java.util.AbstractMap<>() {
            @Override
            public java.util.Set<Entry<ResourceLocation, Map<ResourceLocation, V>>> entrySet() {
                return new java.util.AbstractSet<>() {
                    @Override
                    public java.util.Iterator<Entry<ResourceLocation, Map<ResourceLocation, V>>> iterator() {
                        var it = map.entrySet().iterator();
                        return new java.util.Iterator<>() {
                            @Override public boolean hasNext() { return it.hasNext(); }
                            @Override public Entry<ResourceLocation, Map<ResourceLocation, V>> next() {
                                var e = it.next();
                                return Map.entry(e.getKey(), java.util.Collections.unmodifiableMap(e.getValue()));
                            }
                        };
                    }

                    @Override public int size() { return map.size(); }
                };
            }

            @Override
            public Map<ResourceLocation, V> get(Object key) {
                var v = map.get(key);
                return v == null ? null : java.util.Collections.unmodifiableMap(v);
            }

            @Override public boolean containsKey(Object key) { return map.containsKey(key); }
        };
    }
    private static MaterialRegistryImpl registry;

    private MiMaterials() {}

    public static void init() {
        registry = MaterialLoader.load();
        MiApi.Internal.install(registry);
        MaterialCatalogue.load(registry);
        Map<String, Registrar<Item>> registrars = new HashMap<>();
        for (MaterialDefinition material : registry.materials()) {
            String ns = material.id().getNamespace();
            Registrar<Item> registrar = ns.equals(MiConstants.MOD_ID) ? MiRegistries.ITEMS
                    : registrars.computeIfAbsent(ns, n -> MiPlatform.get().registrar(Registries.ITEM, n));
            for (ResourceLocation formId : material.forms()) {
                MaterialForm form = MaterialForms.get(formId).orElseThrow();
                if (form.kind() == FormKind.FLUID) {
                    registerFluid(material, form);
                    continue;
                }
                if (material.existingItems().containsKey(formId)) continue; // 映射到已有物品（如原版铁锭）
                String path = material.id().getPath() + form.itemSuffix();
                RegistryRef<MaterialItem> ref = registrar.register(path,
                        () -> new MaterialItem(material, form, new Item.Properties()));
                ITEMS.computeIfAbsent(material.id(), k -> new LinkedHashMap<>()).put(formId, ref);
                MiRegistries.addToCreativeTab(ref);
            }
        }
        MiPlatform.get().events().registerServerReloadListener(MiConstants.id("alloys"), AlloyManager.INSTANCE);
    }

    /**
     * 流体形态（熔融态）：由平台层注册流体，命名为 {@code <形态前缀>_<材料>}，例如 mi:molten_pig_iron。
     * 默认温度 = 熔点 + 100 °C（外部注入、没有温度信息时使用）。
     */
    private static void registerFluid(MaterialDefinition material, MaterialForm form) {
        String name = form.id().getPath() + "_" + material.id().getPath();
        int melt = material.properties().meltingPoint();
        int temp = melt > 0 ? melt + 1000 : io.github.muxue1230.mi.api.unit.Temperature.ofCelsius(1000);
        int density = material.properties().density() > 0 ? material.properties().density() : 3000;
        FluidHandle h = MiPlatform.get().registerFluid(material.id().getNamespace(),
                FluidSpec.liquid(name, brighten(material.color()), temp, density, 6000, 12));
        FLUIDS.computeIfAbsent(material.id(), k -> new LinkedHashMap<>()).put(form.id(), h);
    }

    /** 熔融金属偏亮偏暖。 */
    private static int brighten(int rgb) {
        int r = Math.min(255, ((rgb >> 16) & 0xFF) + 90);
        int g = Math.min(255, ((rgb >> 8) & 0xFF) + 40);
        int b = rgb & 0xFF;
        return (r << 16) | (g << 8) | b;
    }

    /** 某材料某流体形态的流体（熔融态）。 */
    public static Optional<FluidHandle> fluid(ResourceLocation material, ResourceLocation form) {
        var forms = FLUIDS.get(material);
        return forms == null ? Optional.empty() : Optional.ofNullable(forms.get(form));
    }

    /** 只读视图。 */
    public static Map<ResourceLocation, Map<ResourceLocation, FluidHandle>> fluids() {
        return FLUIDS_VIEW;
    }

    public static MaterialRegistryImpl registry() {
        return registry;
    }

    /** 查找某材料某形态对应的物品：自动生成的材料物品，或 existing_items 映射的已有物品。 */
    public static Optional<Item> item(ResourceLocation material, ResourceLocation form) {
        var def = registry.materials().stream().filter(m -> m.id().equals(material)).findFirst();
        if (def.isPresent() && def.get().existingItems().containsKey(form)) {
            return BuiltInRegistries.ITEM.getOptional(def.get().existingItems().get(form));
        }
        var forms = ITEMS.get(material);
        if (forms == null) return Optional.empty();
        var ref = forms.get(form);
        return ref == null ? Optional.empty() : Optional.of(ref.get());
    }

    /** 只读视图。 */
    public static Map<ResourceLocation, Map<ResourceLocation, RegistryRef<MaterialItem>>> items() {
        return ITEMS_VIEW;
    }
}
