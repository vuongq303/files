package dev.kingdomsofmc.fabric.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.entity.EntityTypes;

/** Installs the optional villager appearance on the Java client. */
public final class KingdomsClient implements ClientModInitializer {
    @Override
    @SuppressWarnings("deprecation")
    public void onInitializeClient() {
        var configPath = FabricLoader.getInstance().getConfigDir().resolve("kingdomsofmc-client.json");
        var options = VillagerClientOptions.load(configPath);
        if (options.replaceVanillaModel() && options.independentArms()) {
            EntityRendererRegistry.register(EntityTypes.VILLAGER, context -> new KingdomVillagerRenderer(context, options));
        }
    }
}
