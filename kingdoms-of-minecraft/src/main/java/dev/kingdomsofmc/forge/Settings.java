package dev.kingdomsofmc.forge;

import net.minecraftforge.common.ForgeConfigSpec;

final class Settings {
    static final ForgeConfigSpec SPEC;
    static final ForgeConfigSpec.BooleanValue WORK;
    static final ForgeConfigSpec.BooleanValue ARMY;
    static final ForgeConfigSpec.BooleanValue ARMED_ZOMBIES;
    static final ForgeConfigSpec.IntValue TRAINING_TICKS;
    static final ForgeConfigSpec.IntValue ACTIVE_SOLDIERS;
    static final ForgeConfigSpec.IntValue IRON_ZOMBIE_PERCENT;

    static {
        var builder = new ForgeConfigSpec.Builder();
        WORK = builder.comment("Enable player-assigned field and construction tasks.").define("work", true);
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
