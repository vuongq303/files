package dev.kingdomsofmc.fabric.client.badge;

import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import net.fabricmc.fabric.api.client.model.loading.v1.ExtraModelKey;
import net.fabricmc.fabric.api.client.model.loading.v1.FabricModelManager;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.SimpleUnbakedExtraModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class BadgeModels {
    private static final Map<Rank, Asset> PLATES = new EnumMap<>(Rank.class);
    private static final Map<String, Asset> CRESTS = new HashMap<>();
    private static final Map<Rank, Map<String, BakedBadge>> BAKED = new EnumMap<>(Rank.class);
    private static final RandomSource MODEL_RANDOM = RandomSource.create(0);

    private record Asset(Identifier path, ExtraModelKey<BlockStateModel> key) {
        static Asset at(String path) {
            var id = Identifier.fromNamespaceAndPath("kingdomsofmc", path);
            return new Asset(id, ExtraModelKey.create(id::toString));
        }

        void register(ModelLoadingPlugin.Context context) {
            context.addModel(key, SimpleUnbakedExtraModel.blockStateModel(path));
        }
    }

    private record BakedBadge(BlockStateModel plate, BlockStateModel crest, List<BlockStateModelPart> parts) {}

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
    }

    static List<BlockStateModelPart> parts(Rank rank, String icon) {
        Asset crestAsset = CRESTS.get(icon);
        if (crestAsset == null) {
            return List.of();
        }
        var modelManager = (FabricModelManager) Minecraft.getInstance().getModelManager();
        BlockStateModel plate = modelManager.getModel(PLATES.get(rank).key());
        BlockStateModel crest = modelManager.getModel(crestAsset.key());
        if (plate == null || crest == null) {
            return List.of();
        }
        Map<String, BakedBadge> byIcon = BAKED.computeIfAbsent(rank, unused -> new HashMap<>());
        BakedBadge baked = byIcon.get(icon);
        if (baked == null || baked.plate() != plate || baked.crest() != crest) {
            var parts = new ArrayList<BlockStateModelPart>(2);
            plate.collectParts(MODEL_RANDOM, parts);
            crest.collectParts(MODEL_RANDOM, parts);
            baked = new BakedBadge(plate, crest, List.copyOf(parts));
            byIcon.put(icon, baked);
        }
        return baked.parts();
    }
}
