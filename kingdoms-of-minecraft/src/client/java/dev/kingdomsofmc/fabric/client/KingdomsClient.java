package dev.kingdomsofmc.fabric.client;

import dev.kingdomsofmc.fabric.client.badge.BadgeLayer;
import dev.kingdomsofmc.fabric.client.blueprint.BlueprintPreview;
import dev.kingdomsofmc.fabric.client.golem.RunestoneWardenRenderer;
import dev.kingdomsofmc.fabric.client.management.ManagementClient;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.entity.EntityTypes;

/** Installs rendering extensions and the management interface on the Java client. */
public final class KingdomsClient implements ClientModInitializer {
    @Override
    @SuppressWarnings("deprecation")
    public void onInitializeClient() {
        ManagementClient.registerReceivers();
        BadgeLayer.register();
        BlueprintPreview.register();
        EntityRendererRegistry.register(EntityTypes.IRON_GOLEM, RunestoneWardenRenderer::new);
        var configPath = FabricLoader.getInstance().getConfigDir().resolve("kingdomsofmc-client.json");
        var options = VillagerClientOptions.load(configPath);
        if (options.replaceVanillaModel() && options.independentArms()) {
            EntityRendererRegistry.register(EntityTypes.VILLAGER, context -> new KingdomVillagerRenderer(context, options));
        }
    }
}
