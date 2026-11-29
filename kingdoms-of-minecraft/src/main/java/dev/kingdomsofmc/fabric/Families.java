package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.simulation.NpcRoster.Profile;
import dev.kingdomsofmc.simulation.NpcRoster.Stage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.block.BedBlock;

import java.util.ArrayList;
import java.util.List;

/** Population growth for active, player-owned kingdoms alongside vanilla village behavior. */
final class Families {
    private static final int CHECK_INTERVAL = 100;
    private static final int FOOD_COST = 6;
    private static final int BED_RADIUS = 12;
    private static final int ADULT_RADIUS = 32;
    private static final int PARTNER_RADIUS = 4;
    private static final int THREAT_RADIUS = 8;
    private static final int MAX_ADULTS = 32;
    private static final int MAX_BED_PATHS = 8;
    private static final int VANILLA_ADULTHOOD = 24_000;
    private static final int VANILLA_PARENT_COOLDOWN = 6_000;

    private record Adult(Villager entity, Profile profile) {}

    private int nextOwner;
    private int nextAdult;

    void tick(Session session, long now) {
        if (now % CHECK_INTERVAL != 0) {
            return;
        }
        List<ServerPlayer> players = session.server.getPlayerList().getPlayers();
        if (players.isEmpty()) {
            return;
        }
        int index = Math.floorMod(nextOwner++, players.size());
        ServerPlayer owner = players.get(index);
        if (owner.isSpectator() || !owner.isAlive()) {
            return;
        }
        Realm realm = session.kingdoms.realm(owner.getUUID()).orElse(null);
        if (realm == null || realm.citizens().size() >= Kingdoms.MAX_CITIZENS || realm.balance(Resource.FOOD) < FOOD_COST) {
            return;
        }

        ServerLevel level = owner.level();
        List<Adult> adults = nearbyAdults(session, owner, realm, level);
        if (adults.size() < 2) {
            return;
        }
        int start = Math.floorMod(nextAdult++, adults.size());
        for (int offset = 0; offset < adults.size(); offset++) {
            Adult first = adults.get((start + offset) % adults.size());
            for (int i = 0; i < adults.size(); i++) {
                Adult second = adults.get((start + i) % adults.size());
                if (eligiblePair(first, second)) {
                    if (first.profile().partner() == null) {
                        try {
                            session.roster.linkPartners(first.profile().id(), second.profile().id());
                        } catch (IllegalStateException ex) {
                            // The roster rejects close relatives and other ineligible relationships.
                            continue;
                        }
                    }
                    growFamily(session, level, realm, first, second);
                    return;
                }
            }
        }
    }

    private static List<Adult> nearbyAdults(Session session, ServerPlayer owner, Realm realm, ServerLevel level) {
        List<Adult> adults = new ArrayList<>();
        for (var citizen : realm.citizens()) {
            if (level.getEntity(citizen) instanceof Villager villager && villager.isAlive() && villager.getAge() == 0
                    && !villager.isSleeping() && villager.getHealth() >= villager.getMaxHealth() * 0.75F
                    && owner.distanceToSqr(villager) <= ADULT_RADIUS * ADULT_RADIUS
                    && session.territories.owns(level, villager.blockPosition(), realm.owner())
                    && villager.getBrain().getMemory(MemoryModuleType.BREED_TARGET).isEmpty()) {
                Profile profile = session.roster.find(citizen).orElse(null);
                if (profile != null && profile.stage() == Stage.ADULT && profile.birthCooldownTicks() == 0
                        && profile.training() == null && safe(level, villager)) {
                    adults.add(new Adult(villager, profile));
                    if (adults.size() >= MAX_ADULTS) {
                        break;
                    }
                }
            }
        }
        return adults;
    }

    private static boolean eligiblePair(Adult one, Adult two) {
        return one.profile().sex() != two.profile().sex()
                && one.entity().distanceToSqr(two.entity()) <= PARTNER_RADIUS * PARTNER_RADIUS
                && ((one.profile().partner() == null && two.profile().partner() == null)
                    || (two.profile().id().equals(one.profile().partner())
                        && one.profile().id().equals(two.profile().partner())));
    }

    private static boolean safe(ServerLevel level, Villager villager) {
        return level.getEntitiesOfClass(LivingEntity.class, villager.getBoundingBox().inflate(THREAT_RADIUS),
                entity -> entity.isAlive() && entity instanceof Enemy).isEmpty();
    }

    private static void growFamily(Session session, ServerLevel level, Realm realm, Adult first, Adult second) {
        Villager parent = first.entity();
        int[] remainingPaths = {MAX_BED_PATHS};
        BlockPos bed = level.getPoiManager().take(holder -> holder.is(PoiTypes.HOME), (holder, pos) -> {
            if (remainingPaths[0] == 0 || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null
                    || !session.territories.owns(level, pos, realm.owner())
                    || !(level.getBlockState(pos).getBlock() instanceof BedBlock)) {
                return false;
            }
            remainingPaths[0]--;
            var path = parent.getNavigation().createPath(pos, holder.value().validRange());
            return path != null && path.canReach();
        }, parent.blockPosition(), BED_RADIUS).orElse(null);
        if (bed == null) {
            return;
        }

        Villager child = null;
        boolean enrolled = false;
        boolean foodSpent = false;
        boolean grown = false;
        try {
            child = parent.getBreedOffspring(level, second.entity());
            if (child == null) {
                return;
            }
            child.setAge(-VANILLA_ADULTHOOD);
            child.snapTo(parent.getX(), parent.getY(), parent.getZ(), 0, 0);
            if (!level.addFreshEntity(child) || !child.isAlive()) {
                return;
            }
            try {
                session.kingdoms.recruit(realm.owner(), child.getUUID());
                enrolled = true;
                session.kingdoms.spend(realm.owner(), Resource.FOOD, FOOD_COST);
                foodSpent = true;
                session.roster.registerChild(child.getUUID(), null, first.profile().id(), second.profile().id());
            } catch (IllegalStateException ex) {
                // Capacity or state can change during another mod's callback for the entity add.
                return;
            }
            grown = true;
            child.getBrain().setMemory(MemoryModuleType.HOME, GlobalPos.of(level.dimension(), bed));
            first.entity().setAge(VANILLA_PARENT_COOLDOWN);
            second.entity().setAge(VANILLA_PARENT_COOLDOWN);
            level.broadcastEntityEvent(child, (byte) 12);
        } finally {
            if (!grown) {
                if (foodSpent) {
                    session.kingdoms.add(realm.owner(), Resource.FOOD, FOOD_COST);
                }
                if (enrolled) {
                    session.kingdoms.release(realm.owner(), child.getUUID());
                }
                if (child != null) {
                    child.discard();
                }
                level.getPoiManager().release(bed);
                level.debugSynchronizers().updatePoi(bed);
            }
        }
    }
}
