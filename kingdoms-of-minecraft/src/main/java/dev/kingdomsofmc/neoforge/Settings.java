package dev.kingdomsofmc.neoforge;

import net.neoforged.neoforge.common.ModConfigSpec;

final class Settings {
    static final ModConfigSpec SPEC;
    static final ModConfigSpec.BooleanValue WORK;
    static final ModConfigSpec.BooleanValue FAMILIES;
    static final ModConfigSpec.BooleanValue ARMY;
    static final ModConfigSpec.BooleanValue ARMED_ZOMBIES;
    static final ModConfigSpec.IntValue TRAINING_TICKS;
    static final ModConfigSpec.IntValue ACTIVE_SOLDIERS;
    static final ModConfigSpec.IntValue IRON_ZOMBIE_PERCENT;

    static {
        var builder = new ModConfigSpec.Builder();
        WORK = builder.comment("Enable player-assigned field and construction tasks.").define("work", true);
        FAMILIES = builder.comment("Enable kingdom families and births in claimed settlements.").define("families", true);
        ARMY = builder.comment("Enable training, military orders and territorial capture.").define("army", true);
        ARMED_ZOMBIES = builder.comment("Ordinary zombies carry a melee weapon. Vanilla daylight rules still apply.")
                .define("armedZombies", true);
        TRAINING_TICKS = builder.defineInRange("trainingTicks", 600, 20, 72_000);
        ACTIVE_SOLDIERS = builder.defineInRange("activeSoldiersPerRealm", 8, 1, 24);
        IRON_ZOMBIE_PERCENT = builder.defineInRange("ironZombieWeaponPercent", 2, 0, 10);
        SPEC = builder.build();
    }

    private Settings() { }
}
