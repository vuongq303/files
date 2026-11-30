package dev.kingdomsofmc.fabric.client.badge;

import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import net.fabricmc.fabric.api.client.model.loading.v1.ExtraModelKey;
import net.fabricmc.fabric.api.client.model.loading.v1.FabricModelManager;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.SimpleUnbakedExtraModel;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.reloader.ResourceReloaderKeys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class BadgeModels {
    private static final Identifier RELOADER = Identifier.fromNamespaceAndPath("kingdomsofmc", "badge_models");
    private static final Map<Rank, Asset> PLATES = new EnumMap<>(Rank.class);
    private static final Map<String, Asset> CRESTS = new HashMap<>();
    private static Map<Rank, Map<String, List<BlockStateModelPart>>> baked = Map.of();

    private record Asset(Identifier path, ExtraModelKey<BlockStateModel> key) {
        static Asset at(String path) {
            var id = Identifier.fromNamespaceAndPath("kingdomsofmc", path);
            return new Asset(id, ExtraModelKey.create(id::toString));
        }

        void register(ModelLoadingPlugin.Context context) {
            context.addModel(key, SimpleUnbakedExtraModel.blockStateModel(path));
        }
    }

    private BadgeModels() {}

    static void register() {
        for (Rank rank : Rank.values()) {
            PLATES.put(rank, Asset.at("badge/" + rank.name().toLowerCase(Locale.ROOT)));
        }
        for (String icon : RealmStyle.ICONS) {
            CRESTS.put(icon, Asset.at("badge/crest/" + icon));
        }
        ModelLoadingPlugin.register(context -> {
            PLATES.values().forEach(asset -> asset.register(context));
            CRESTS.values().forEach(asset -> asset.register(context));
        });
        var loader = ResourceLoader.get(PackType.CLIENT_RESOURCES);
        loader.registerReloadListener(RELOADER, (ResourceManagerReloadListener) resources -> bakeBadges());
        loader.addListenerOrdering(ResourceReloaderKeys.Client.MODELS, RELOADER);
    }

    static List<BlockStateModelPart> parts(Rank rank, String icon) {
        return baked.getOrDefault(rank, Map.of()).getOrDefault(icon, List.of());
    }

    private static void bakeBadges() {
        var modelManager = (FabricModelManager) Minecraft.getInstance().getModelManager();
        var random = RandomSource.create(0);
        Map<String, List<BlockStateModelPart>> crests = new HashMap<>();
        CRESTS.forEach((icon, asset) -> crests.put(icon, collectParts(modelManager.getModel(asset.key()), random)));
        Map<Rank, Map<String, List<BlockStateModelPart>>> badges = new EnumMap<>(Rank.class);
        PLATES.forEach((rank, asset) -> {
            var plate = collectParts(modelManager.getModel(asset.key()), random);
            if (plate.isEmpty()) {
                return;
            }
            Map<String, List<BlockStateModelPart>> byIcon = new HashMap<>();
            crests.forEach((icon, crest) -> {
                if (!crest.isEmpty()) {
                    var parts = new ArrayList<BlockStateModelPart>(plate.size() + crest.size());
                    parts.addAll(plate);
                    parts.addAll(crest);
                    byIcon.put(icon, List.copyOf(parts));
                }
            });
            badges.put(rank, Map.copyOf(byIcon));
        });
        baked = badges;
    }

    private static List<BlockStateModelPart> collectParts(BlockStateModel model, RandomSource random) {
        if (model == null) {
            return List.of();
        }
        var parts = new ArrayList<BlockStateModelPart>(1);
        model.collectParts(random, parts);
        return parts;
    }
}
