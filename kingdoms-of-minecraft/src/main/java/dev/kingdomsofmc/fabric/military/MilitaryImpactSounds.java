package dev.kingdomsofmc.fabric.military;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.ChunkPos;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Keeps the impact audio local and prevents a group hit from playing dozens of copies at once. */
public final class MilitaryImpactSounds {
    private static final int REGION_SHIFT = 5;
    private static final int REGION_COOLDOWN = 4;
    private static final int MAX_SIMULTANEOUS_REGIONS = 12;
    private static final int SOLDIER_COOLDOWN = 10;
    private static final int SOLDIER_STAGGER = 6;
    private static final float VOLUME = 0.65F;
    private static final List<SoundEvent> IMPACTS = List.of(SoundEvents.ANVIL_HIT, SoundEvents.SHIELD_BLOCK.value(),
            SoundEvents.IRON_GOLEM_HURT, SoundEvents.ARMOR_EQUIP_IRON.value());
    private static final AttachmentType<Budget> BUDGET = AttachmentRegistry.createDefaulted(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "military_impact_budget"), Budget::new);

    private MilitaryImpactSounds() {}

    public static void play(ServerLevel level, Villager soldier) {
        if (soldier.isSilent()) return;
        var budget = ((AttachmentTarget) level).getAttachedOrCreate(BUDGET);
        if (!budget.acquire(soldier, level.getGameTime())) return;
        var random = soldier.getRandom();
        SoundEvent sound = IMPACTS.get(random.nextInt(IMPACTS.size()));
        soldier.playSound(sound, VOLUME, 0.90F + random.nextFloat() * 0.25F);
    }

    private static final class Budget {
        private final Map<Long, Long> regions = new HashMap<>();
        private final Map<Villager, Long> soldiers = new WeakHashMap<>();
        private long lastTick = Long.MIN_VALUE;

        boolean acquire(Villager soldier, long tick) {
            if (lastTick != tick) {
                lastTick = tick;
                regions.values().removeIf(until -> until <= tick);
            }
            long region = ChunkPos.pack(soldier.getBlockX() >> REGION_SHIFT, soldier.getBlockZ() >> REGION_SHIFT);
            if (regions.size() >= MAX_SIMULTANEOUS_REGIONS || regions.containsKey(region)
                    || soldiers.getOrDefault(soldier, Long.MIN_VALUE) > tick) return false;
            regions.put(region, tick + REGION_COOLDOWN);
            soldiers.put(soldier, tick + SOLDIER_COOLDOWN + Math.floorMod(soldier.getUUID().hashCode(), SOLDIER_STAGGER));
            return true;
        }
    }
}
