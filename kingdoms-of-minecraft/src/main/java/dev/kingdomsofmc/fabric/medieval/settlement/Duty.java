package dev.kingdomsofmc.fabric.medieval.settlement;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

import java.util.Locale;

enum Duty implements StringRepresentable {
    KING, FARMER, SMITH, BUILDER, CARPENTER, MINER, MERCHANT, PORTER, CIVILIAN,
    GATE_GUARD, ROYAL_GUARD, WALL_GUARD, ARCHER, CROSSBOWMAN, PATROL, INFANTRY,
    SHIELD_GUARD, CAVALRY, CAPTAIN, COMMANDER, GENERAL, GOLEM, DISCHARGED,
    FISHERMAN, SHEPHERD, BUTCHER, LEATHERWORKER, ARMORER, TOOLSMITH, WEAPONSMITH, MASON,
    CARTOGRAPHER, CLERIC, LIBRARIAN, FLETCHER, HUNTER, RANCHER, COOK, STOREKEEPER, HEALER;

    static final Codec<Duty> CODEC = StringRepresentable.fromEnum(Duty::values);

    boolean military() {
        return switch (this) {
            case GATE_GUARD, ROYAL_GUARD, WALL_GUARD, ARCHER, CROSSBOWMAN, PATROL, INFANTRY,
                    SHIELD_GUARD, CAVALRY, CAPTAIN, COMMANDER, GENERAL -> true;
            default -> false;
        };
    }

    @Override
    public String getSerializedName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
