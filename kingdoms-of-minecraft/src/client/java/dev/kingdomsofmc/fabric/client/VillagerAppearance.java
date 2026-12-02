package dev.kingdomsofmc.fabric.client;

import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation.Outfit;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation.ProfessionLook;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerData;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.npc.villager.VillagerType;
import net.minecraft.world.item.Items;

final class VillagerAppearance {
    private static final String DIRECTORY = "textures/entity/villager/";
    private static final Identifier ROYAL_ROBES = texture("royal/robes");
    private static final Identifier GUARD_TABARD = texture("royal/guard");
    private static final Identifier NITWIT = texture("profession/nitwit");
    private static final int VARIANTS = 3;
    private static final Map<ResourceKey<VillagerType>, Biome> BIOMES = Map.of(
            VillagerType.PLAINS, Biome.PLAINS, VillagerType.DESERT, Biome.DESERT,
            VillagerType.JUNGLE, Biome.JUNGLE, VillagerType.SAVANNA, Biome.SAVANNA,
            VillagerType.SNOW, Biome.SNOW, VillagerType.SWAMP, Biome.SWAMP, VillagerType.TAIGA, Biome.TAIGA);
    private static final Map<ResourceKey<VillagerProfession>, ProfessionLook> NATIVE_JOBS = Map.ofEntries(
            Map.entry(VillagerProfession.ARMORER, ProfessionLook.ARMORER),
            Map.entry(VillagerProfession.BUTCHER, ProfessionLook.BUTCHER),
            Map.entry(VillagerProfession.CARTOGRAPHER, ProfessionLook.CARTOGRAPHER),
            Map.entry(VillagerProfession.CLERIC, ProfessionLook.CLERIC),
            Map.entry(VillagerProfession.FARMER, ProfessionLook.FARMER),
            Map.entry(VillagerProfession.FISHERMAN, ProfessionLook.FISHERMAN),
            Map.entry(VillagerProfession.FLETCHER, ProfessionLook.FLETCHER),
            Map.entry(VillagerProfession.LEATHERWORKER, ProfessionLook.LEATHERWORKER),
            Map.entry(VillagerProfession.LIBRARIAN, ProfessionLook.LIBRARIAN),
            Map.entry(VillagerProfession.MASON, ProfessionLook.MASON),
            Map.entry(VillagerProfession.SHEPHERD, ProfessionLook.SHEPHERD),
            Map.entry(VillagerProfession.TOOLSMITH, ProfessionLook.TOOLSMITH),
            Map.entry(VillagerProfession.WEAPONSMITH, ProfessionLook.WEAPONSMITH));

    private VillagerAppearance() {
    }

    static Identifier skin(UUID id, Biome biome, boolean child, boolean genderEnabled) {
        int seed = id.hashCode();
        // The roster assigns a villager's persistent sex using the low bit of the same UUID hash.
        int sex = genderEnabled ? seed & 1 : 0;
        int style = (child ? 2 : 0) + sex;
        int variant = (seed >>> 1) % VARIANTS;
        return biome.skins[style][variant];
    }

    static Identifier outfit(Villager villager, VillagerData data, Biome biome, VillagerClientOptions options,
                             Outfit outfit, ProfessionLook job) {
        if (outfit == Outfit.WANDERER) {
            return biome.wanderer;
        }
        if (outfit == Outfit.KING) {
            return ROYAL_ROBES;
        }
        if (options.enableMilitary() && outfit == Outfit.ROYAL_GUARD) {
            return GUARD_TABARD;
        }
        if (job != null && options.enableProfessionVariants() && !job.military()) {
            return ProfessionStyle.forJob(job).texture();
        }
        if (options.enableMilitary() && (outfit.military() || job != null && job.military() || isArmed(villager))) {
            return biome.military;
        }
        if (!options.enableProfessionVariants()) {
            return null;
        }
        if (data.profession().is(VillagerProfession.NITWIT)) {
            return NITWIT;
        }
        ProfessionLook nativeJob = nativeJob(data);
        return nativeJob == null ? null : ProfessionStyle.forJob(nativeJob).texture();
    }

    static ProfessionLook workLook(VillagerData data, Action action) {
        return switch (action) {
            case BUILD, BUILD_CLEAR, BUILD_PLACE -> ProfessionLook.BUILDER;
            case CHOP, PLANT_TREE -> data.profession().is(VillagerProfession.FLETCHER)
                    ? ProfessionLook.CARPENTER : ProfessionLook.LUMBERJACK;
            case MINE -> ProfessionLook.MINER;
            case SOW, HARVEST -> ProfessionLook.FARMER;
            case SMITH -> ProfessionLook.SMITH;
            case CAST_ROD, REEL_ROD -> ProfessionLook.FISHERMAN;
            case AIM_BOW, FIRE_BOW -> ProfessionLook.HUNTER;
            case WORK -> nativeJob(data);
        };
    }

    private static ProfessionLook nativeJob(VillagerData data) {
        return data.profession().unwrapKey().map(NATIVE_JOBS::get).orElse(null);
    }

    private static boolean isArmed(Villager villager) {
        var mainHand = villager.getMainHandItem();
        return mainHand.is(ItemTags.SWORDS) || mainHand.is(ItemTags.SPEARS)
                || mainHand.is(Items.BOW) || mainHand.is(Items.CROSSBOW)
                || mainHand.is(Items.TRIDENT) || villager.getOffhandItem().is(Items.SHIELD);
    }

    static Biome biome(VillagerData data, boolean enabled) {
        return enabled ? data.type().unwrapKey().map(BIOMES::get).orElse(Biome.PLAINS) : Biome.PLAINS;
    }

    private static Identifier texture(String name) {
        return Identifier.fromNamespaceAndPath("kingdomsofmc", DIRECTORY + name + ".png");
    }

    enum Biome {
        PLAINS, DESERT, JUNGLE, SAVANNA, SNOW, SWAMP, TAIGA;

        private final Identifier[][] skins = new Identifier[4][VARIANTS];
        private final Identifier military;
        private final Identifier wanderer;

        Biome() {
            String biome = name().toLowerCase(Locale.ROOT);
            String[] styles = {"female", "male", "girl", "boy"};
            for (int style = 0; style < styles.length; style++) {
                for (int variant = 0; variant < VARIANTS; variant++) {
                    skins[style][variant] = texture(biome + "/" + styles[style] + "_" + variant);
                }
            }
            military = texture("military/" + biome);
            wanderer = texture("wanderer/" + biome);
        }
    }
}
