package io.github.muxue1230.mi.neoforge.compat.kubejs;

import dev.latvian.mods.kubejs.plugin.KubeJSPlugin;
import dev.latvian.mods.kubejs.recipe.component.RecipeComponentTypeRegistry;
import dev.latvian.mods.kubejs.recipe.schema.RecipeSchemaRegistry;
import io.github.muxue1230.mi.api.MiConstants;

/**
 * KubeJS 插件入口（通过资源根目录 {@code kubejs.plugins.txt} 发现；
 * 仅在安装了 KubeJS 时加载）。只注册 {@code mi:process} 配方结构定义（D5）。
 */
public final class MiKubeJsPlugin implements KubeJSPlugin {
    @Override
    public void registerRecipeComponents(RecipeComponentTypeRegistry registry) {
        for (var type : ProcessRecipeSchema.componentTypes()) {
            registry.register(type);
        }
    }

    @Override
    public void registerRecipeSchemas(RecipeSchemaRegistry registry) {
        registry.register(MiConstants.id("process"), ProcessRecipeSchema.SCHEMA);
    }
}
