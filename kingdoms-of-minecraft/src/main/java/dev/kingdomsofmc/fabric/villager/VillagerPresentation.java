package dev.kingdomsofmc.fabric.villager;

import com.mojang.serialization.Codec;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.npc.villager.Villager;

import java.util.Locale;

/** Server-selected villager appearance, with vanilla attribute and Fabric attachment synchronization. */
public final class VillagerPresentation {
    private static final Identifier STATURE_SCALE = Identifier.fromNamespaceAndPath("kingdomsofmc", "villager_stature");

    private static final AttachmentType<Outfit> OUTFIT = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "villager_outfit"), builder -> builder
                    .persistent(Outfit.CODEC)
                    .syncWith(ByteBufCodecs.STRING_UTF8.map(Outfit::byName, Outfit::getSerializedName),
                            AttachmentSyncPredicate.all()));

    private static final AttachmentType<Boolean> SHOW_NAME = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "villager_show_name"), builder -> builder
                    .syncWith(ByteBufCodecs.BOOL, AttachmentSyncPredicate.all()));
    private static final AttachmentType<ProfessionLook> PROFESSION_LOOK = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "villager_profession_look"), builder -> builder
                    .persistent(ProfessionLook.CODEC)
                    .syncWith(ByteBufCodecs.STRING_UTF8.map(ProfessionLook::byName, ProfessionLook::getSerializedName),
                            AttachmentSyncPredicate.all()));

    private static double adultHeight = 1.85;
    private static boolean showName;
    private static boolean generatePersonalName;

    public enum Outfit implements StringRepresentable {
        CIVILIAN, WANDERER, KING, ROYAL_GUARD, KNIGHT, GUARD, INFANTRY, ARCHER;

        private static final Codec<Outfit> CODEC = StringRepresentable.fromEnum(Outfit::values);

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }

        private static Outfit byName(String name) {
            return valueOf(name.toUpperCase(Locale.ROOT));
        }

        public boolean military() {
            return this != CIVILIAN && this != WANDERER && this != KING;
        }
    }

    public enum ProfessionLook implements StringRepresentable {
        CIVILIAN, FARMER, SMITH, MINER, LUMBERJACK, BUILDER, CARPENTER, HUNTER, RANCHER,
        TRADER, COOK, PORTER, STOREKEEPER, HEALER, FISHERMAN, SHEPHERD, BUTCHER, LEATHERWORKER,
        ARMORER, TOOLSMITH, WEAPONSMITH, MASON, CARTOGRAPHER, CLERIC, LIBRARIAN, FLETCHER,
        SOLDIER, INFANTRY, GUARD, ARCHER, CROSSBOWMAN, SHIELD_GUARD, CAVALRY, ELITE;

        private static final Codec<ProfessionLook> CODEC = StringRepresentable.fromEnum(ProfessionLook::values);
        private final String name = name().toLowerCase(Locale.ROOT);

        @Override
        public String getSerializedName() {
            return name;
        }

        private static ProfessionLook byName(String name) {
            return valueOf(name.toUpperCase(Locale.ROOT));
        }

        public boolean military() {
            return switch (this) {
                case SOLDIER, INFANTRY, GUARD, ARCHER, CROSSBOWMAN, SHIELD_GUARD, CAVALRY, ELITE -> true;
                default -> false;
            };
        }
    }

    private VillagerPresentation() {}

    public static void configure(double height, boolean displayNames, boolean generateNames) {
        if (!Double.isFinite(height) || height < 1.80 || height > 1.90) {
            throw new IllegalArgumentException("Villager adultHeight must be between 1.80 and 1.90");
        }
        adultHeight = height;
        showName = displayNames;
        generatePersonalName = generateNames;
    }

    public static void onLoad(Villager villager) {
        var scale = villager.getAttribute(Attributes.SCALE);
        if (scale != null) {
            double statureMultiplier = adultHeight / EntityTypes.VILLAGER.getDimensions().height();
            scale.addOrUpdateTransientModifier(new AttributeModifier(
                    STATURE_SCALE, statureMultiplier - 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            villager.refreshDimensions();
        }

        Component legacyName = Component.literal(NpcRoster.legacyGeneratedName(villager.getUUID()));
        if (!generatePersonalName && legacyName.equals(villager.getCustomName())) {
            villager.setCustomName(null);
        } else if (generatePersonalName && !villager.hasCustomName()) {
            villager.setCustomName(legacyName);
        }
        AttachmentTarget attachments = (AttachmentTarget) villager;
        if (showName) {
            attachments.setAttached(SHOW_NAME, true);
        } else {
            attachments.removeAttached(SHOW_NAME);
            villager.setCustomNameVisible(false);
        }
    }

    public static boolean showName(Villager villager) {
        return outfit(villager) != Outfit.WANDERER && ((AttachmentTarget) villager).getAttachedOrElse(SHOW_NAME, false);
    }

    public static void setOutfit(Villager villager, Outfit outfit) {
        AttachmentTarget attachments = (AttachmentTarget) villager;
        if (outfit == Outfit.CIVILIAN) {
            attachments.removeAttached(OUTFIT);
        } else if (outfit != outfit(villager)) {
            attachments.setAttached(OUTFIT, outfit);
        }
    }

    public static Outfit outfit(Villager villager) {
        return ((AttachmentTarget) villager).getAttachedOrElse(OUTFIT, Outfit.CIVILIAN);
    }

    public static void setProfessionLook(Villager villager, ProfessionLook look) {
        AttachmentTarget attachments = (AttachmentTarget) villager;
        ProfessionLook previous = attachments.getAttached(PROFESSION_LOOK);
        if (look == null || look == ProfessionLook.CIVILIAN) {
            if (previous != null) {
                ProfessionActions.stop(villager);
                attachments.removeAttached(PROFESSION_LOOK);
            }
        } else if (look != previous) {
            ProfessionActions.stop(villager);
            attachments.setAttached(PROFESSION_LOOK, look);
        }
    }

    public static ProfessionLook professionLook(Villager villager) {
        return ((AttachmentTarget) villager).getAttached(PROFESSION_LOOK);
    }
}
