package dev.kingdomsofmc.fabric;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.fabric.medieval.settlement.SettlementService.MonarchOccupation;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Territory;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Physical capture objectives and mutual diplomatic agreements. Only the server thread mutates them. */
final class Campaigns {
    enum Disposition { ANNEX, BASE }

    private record Seat(UUID realm, GlobalPos point) {
        private static final Codec<Seat> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("realm").forGetter(Seat::realm),
                GlobalPos.CODEC.fieldOf("point").forGetter(Seat::point)).apply(instance, Seat::new));
    }

    private record Pair(UUID first, UUID second) {
        private static Pair between(UUID first, UUID second) {
            return first.compareTo(second) < 0 ? new Pair(first, second) : new Pair(second, first);
        }
    }

    private record Treaty(UUID first, UUID second, UUID proposedBy, boolean active) {
        private static final Codec<Treaty> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("first").forGetter(Treaty::first),
                UUIDUtil.CODEC.fieldOf("second").forGetter(Treaty::second),
                UUIDUtil.CODEC.fieldOf("issuer").forGetter(Treaty::proposedBy),
                Codec.BOOL.fieldOf("active").forGetter(Treaty::active)).apply(instance, Treaty::new));

        private Pair pair() { return Pair.between(first, second); }
    }

    private record Hold(UUID defender, UUID capital, GlobalPos point, Disposition disposition, long started, long sampled) { }
    private record Claimant(UUID owner, ServerPlayer notifier) { }

    private static final class Store extends SavedData {
        private static final Codec<Store> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Seat.CODEC.listOf(0, Kingdoms.MAX_REALMS).fieldOf("seats")
                        .forGetter(data -> List.copyOf(data.seats.values())),
                Treaty.CODEC.listOf(0, 2016).fieldOf("treaties")
                        .forGetter(data -> List.copyOf(data.treaties.values())),
                UUIDUtil.CODEC.listOf(0, Kingdoms.MAX_REALMS * Kingdoms.MAX_CITIZENS)
                        .optionalFieldOf("discarded_duties", List.of()).forGetter(data -> List.copyOf(data.discharged)))
                .apply(instance, Store::new));
        private static final SavedDataType<Store> TYPE = new SavedDataType<>(
                Identifier.fromNamespaceAndPath("kingdomsofmc", "campaigns"),
                () -> new Store(List.of(), List.of(), List.of()), CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

        final Map<UUID, Seat> seats = new HashMap<>();
        final Map<Pair, Treaty> treaties = new HashMap<>();
        final Set<UUID> discharged = new HashSet<>();

        Store(List<Seat> seats, List<Treaty> treaties, List<UUID> discharged) {
            this.discharged.addAll(discharged);
            for (Seat seat : seats) this.seats.put(seat.realm(), seat);
            for (Treaty treaty : treaties) {
                if (!treaty.first().equals(treaty.second())
                        && (treaty.proposedBy().equals(treaty.first()) || treaty.proposedBy().equals(treaty.second()))) {
                    this.treaties.put(treaty.pair(), treaty);
                }
            }
        }
    }

    private final Session session;
    private final Store data;
    private final Map<UUID, Hold> holds = new LinkedHashMap<>();

    Campaigns(Session session) {
        this.session = session;
        data = session.server.overworld().getDataStorage().computeIfAbsent(Store.TYPE);
    }

    boolean allied(UUID first, UUID second) {
        var pact = data.treaties.get(Pair.between(first, second));
        return pact != null && pact.active() && session.kingdoms.hasRealm(first) && session.kingdoms.hasRealm(second)
                && !atWar(first, second);
    }

    boolean alliancePending(UUID first, UUID second) {
        var pact = data.treaties.get(Pair.between(first, second));
        return pact != null && !pact.active();
    }

    boolean offerAlliance(ServerPlayer actor, String rival) {
        var realm = session.actions.require(actor, Permission.MANAGE_DIPLOMACY);
        var partner = rival(realm, rival);
        if (atWar(realm.owner(), partner.owner())) throw new IllegalStateException("End the war before offering an alliance.");
        var pair = Pair.between(realm.owner(), partner.owner());
        var existing = data.treaties.get(pair);
        boolean active = existing != null && (existing.active() || !existing.proposedBy().equals(realm.owner()));
        UUID issuer = existing == null ? realm.owner() : existing.proposedBy();
        data.treaties.put(pair, new Treaty(pair.first(), pair.second(), issuer, active));
        data.setDirty();
        return active;
    }

    void endAlliance(ServerPlayer actor, String rival) {
        var realm = session.actions.require(actor, Permission.MANAGE_DIPLOMACY);
        sever(realm.owner(), rival(realm, rival).owner());
    }

    void afterWarDeclared(UUID realm, String rival) {
        session.kingdoms.find(rival).ifPresent(target -> sever(realm, target.owner()));
    }

    private void sever(UUID realm, UUID rival) {
        if (data.treaties.remove(Pair.between(realm, rival)) != null) data.setDirty();
    }

    void removeRealm(UUID realm) {
        boolean removed = data.seats.remove(realm) != null;
        if (data.treaties.keySet().removeIf(pair -> pair.first().equals(realm) || pair.second().equals(realm)) || removed) {
            data.setDirty();
        }
    }

    void registerSeat(ServerPlayer player, BlockPos point) {
        var realm = session.actions.requireOwner(player, Permission.MANAGE_TERRITORY);
        var territory = session.territories.at(player.level(), point).orElseThrow(
                () -> new IllegalStateException("Place the command post within your capital territory."));
        if (!territory.capital() || !territory.realmId().equals(realm.owner())
                || !isSeatBlock(player.level(), point)) {
            throw new IllegalStateException("Select a bell, lectern or lodestone inside your designated capital.");
        }
        data.seats.put(realm.owner(), new Seat(realm.owner(), GlobalPos.of(player.level().dimension(), point.immutable())));
        data.setDirty();
    }

    Optional<GlobalPos> seat(UUID realm, ServerLevel level) {
        Seat existing = data.seats.get(realm);
        if (existing != null) {
            BlockPos point = existing.point().pos();
            return existing.point().dimension().equals(level.dimension()) && isSeatBlock(level, point)
                    && session.territories.at(level, point).filter(area -> area.capital() && area.realmId().equals(realm)).isPresent()
                    ? Optional.of(existing.point()) : Optional.empty();
        }
        return capital(realm, level).flatMap(area -> {
            var b = area.bounds();
            int x = b.minX() + (b.maxX() - b.minX()) / 2;
            int z = b.minZ() + (b.maxZ() - b.minZ()) / 2;
            if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) return Optional.empty();
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (b.minY() != null) y = Math.clamp(y, b.minY(), b.maxY());
            return Optional.of(GlobalPos.of(level.dimension(), new BlockPos(x, y, z)));
        });
    }

    private static boolean isSeatBlock(ServerLevel level, BlockPos point) {
        if (level.getChunkSource().getChunkNow(point.getX() >> 4, point.getZ() >> 4) == null) return false;
        var state = level.getBlockState(point);
        return state.is(Blocks.BELL) || state.is(Blocks.LECTERN) || state.is(Blocks.LODESTONE);
    }

    private Optional<Territory> capital(UUID realm, ServerLevel level) {
        return session.territories.list(realm).stream().filter(area -> area.capital()
                && area.bounds().dimension().equals(level.dimension().identifier())).findFirst();
    }

    void start(ServerPlayer player, String rivalName, Disposition disposition) {
        var attacker = session.actions.requireOwner(player, Permission.COMMAND_ARMY);
        var defender = rival(attacker, rivalName);
        if (session.settlements.hasMonarch(defender.owner())) {
            player.sendSystemMessage(Component.translatable("kingdomsofmc.conquest.royal_objective"));
            return;
        }
        if (session.settlements.occupationPending(defender.owner())) {
            player.sendSystemMessage(Component.translatable("kingdomsofmc.conquest.royal_transfer_pending"));
            return;
        }
        if (!Settings.current().capture() || !Settings.current().war()) throw new IllegalStateException("Capture is disabled.");
        if (session.settlements.isSovereignRealm(defender.owner())) {
            player.sendSystemMessage(Component.translatable("kingdomsofmc.conquest.hold_throne",
                    session.settlements.startConquest(player, defender.owner(), session.time(), disposition == Disposition.ANNEX).toShortString()));
            return;
        }
        var focus = seat(defender.owner(), player.level()).orElseThrow(() -> new IllegalStateException("Load the opposing capital first."));
        var capital = capital(defender.owner(), player.level()).orElseThrow(() -> new IllegalStateException("The rival has no capital in this dimension."));
        long now = session.time();
        var hold = new Hold(defender.owner(), capital.id(), focus, disposition, now, now);
        String reason = check(player, hold);
        if (reason != null) throw new IllegalStateException(reason);
        if (holds.values().stream().anyMatch(other -> other.defender().equals(hold.defender()))) {
            throw new IllegalStateException("A force is already contesting this capital.");
        }
        holds.put(player.getUUID(), hold);
        player.sendSystemMessage(Component.translatable("kingdomsofmc.conquest.hold_capital", Kingdoms.CAPTURE_TICKS / 20));
    }

    void tick(long now) {
        if (now % 200 == 0) {
            session.settlements.pendingOccupations().forEach((defeated, winner) -> {
                try {
                    session.settlements.resolvePendingOccupation(defeated).ifPresent(result ->
                            finishMonarchOccupation(result, winner, session.server.getPlayerList().getPlayer(winner)));
                } catch (Kingdoms.Failure failure) {
                    if (!limitedCapacity(failure)) throw failure;
                }
            });
        }
        if (now % 1200 == 0) {
            boolean obsoleteSeat = data.seats.keySet().removeIf(realm -> !session.kingdoms.hasRealm(realm));
            boolean obsoletePact = data.treaties.keySet().removeIf(pair -> !session.kingdoms.hasRealm(pair.first())
                    || !session.kingdoms.hasRealm(pair.second()));
            if (obsoleteSeat || obsoletePact) data.setDirty();
        }
        var it = holds.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            var hold = entry.getValue();
            var actor = session.server.getPlayerList().getPlayer(entry.getKey());
            String issue = actor == null ? "The commander left the siege." : check(actor, hold);
            if (issue != null || now - hold.sampled() > 40 || now < hold.sampled()) {
                it.remove();
                if (actor != null) actor.sendSystemMessage(Component.translatable("kingdomsofmc.conquest.interrupted"));
            } else if (now - hold.started() >= Kingdoms.CAPTURE_TICKS) {
                it.remove();
                try {
                    finish(actor, hold);
                } catch (IllegalArgumentException | IllegalStateException failure) {
                    actor.sendSystemMessage(Component.translatable("kingdomsofmc.conquest.failed", failure.getMessage()));
                }
            } else {
                entry.setValue(new Hold(hold.defender(), hold.capital(), hold.point(), hold.disposition(), hold.started(), now));
            }
        }
    }

    private String check(ServerPlayer actor, Hold hold) {
        ServerLevel level = actor.level();
        if (!Settings.current().capture() || !actor.isAlive() || actor.isCreative() || actor.isSpectator()
                || !hold.point().dimension().equals(level.dimension()) || !atWar(actor.getUUID(), hold.defender())
                || actor.distanceToSqr(Vec3.atCenterOf(hold.point().pos())) > 25) {
            return "Hold the enemy capital in Survival or Adventure during an active war.";
        }
        var current = capital(hold.defender(), level);
        if (current.filter(area -> area.id().equals(hold.capital())).isEmpty()
                || seat(hold.defender(), level).filter(hold.point()::equals).isEmpty()) {
            return "The opponent's command post has changed.";
        }
        var around = new AABB(hold.point().pos()).inflate(36);
        var units = level.getEntitiesOfClass(LivingEntity.class, around, entity -> entity.isAlive() && !entity.isSpectator());
        boolean supports = units.stream().anyMatch(entity -> entity instanceof Villager
                && military(entity) && session.territories.realmOf(entity).filter(actor.getUUID()::equals).isPresent()
                && entity.distanceToSqr(actor) <= 24 * 24);
        if (!supports) return "A trained soldier from your kingdom must remain within 24 blocks.";
        if (units.stream().anyMatch(entity -> session.territories.realmOf(entity).filter(hold.defender()::equals).isPresent()
                && (entity instanceof ServerPlayer defender && !defender.isCreative() || military(entity) || entity instanceof IronGolem))) {
            return "The defending army contests the capital.";
        }
        return null;
    }

    private boolean military(LivingEntity entity) {
        return session.roster.find(entity.getUUID()).map(profile -> profile.role().military()).orElse(false)
                || entity instanceof Villager npc && VillageDefense.assignment(npc) != null
                && VillageDefense.assignment(npc).role().military();
    }

    private void finish(ServerPlayer actor, Hold hold) {
        Realm defender = session.kingdoms.realm(hold.defender()).orElseThrow();
        Set<UUID> residents = hold.disposition() == Disposition.BASE ? Set.of() : defender.citizens().stream()
                .filter(id -> session.roster.find(id)
                        .map(profile -> !profile.role().military() && profile.training() == null
                                && (profile.stage() == NpcRoster.Stage.ADULT || profile.stage() == NpcRoster.Stage.ELDER))
                        .orElse(false)).collect(Collectors.toUnmodifiableSet());
        UUID winner = actor.getUUID();
        session.territories.annexRealmVerified(winner, defender.owner(),
                () -> session.kingdoms.annex(winner, defender.owner(), residents));
        for (UUID id : defender.citizens()) {
            if (residents.contains(id)) continue;
            if (session.roster.find(id).isEmpty()) continue;
            session.roster.standDown(id);
            if (data.discharged.add(id)) data.setDirty();
            for (var level : session.server.getAllLevels()) {
                if (level.getEntity(id) instanceof Villager npc) {
                    onLoad(npc);
                    break;
                }
            }
        }
        session.army.remove(defender.owner());
        session.work.remove(defender.owner());
        removeRealm(defender.owner());
        actor.sendSystemMessage(Component.translatable("kingdomsofmc.conquest.complete", defender.name(), residents.size()));
    }

    void onLoad(Villager npc) {
        if (!data.discharged.remove(npc.getUUID())) return;
        VillageDefense.clearAssignment(npc);
        VillageDefense.clearOrderedAttack(npc);
        session.wanderers.onRelease(npc);
        data.setDirty();
    }

    void onDeath(LivingEntity npc) {
        if (data.discharged.remove(npc.getUUID())) data.setDirty();
    }

    private Claimant claimant(LivingEntity monarch, DamageSource source) {
        UUID defender = session.settlements.monarchRealm(monarch);
        if (defender == null) return null;
        var credited = source.getEntity();
        if (credited == null && source.getDirectEntity() instanceof TraceableEntity projectile) credited = projectile.getOwner();
        if (credited == null || session.territories.shareCombatAlliance(defender, session.territories.combatRealm(credited))) return null;
        UUID winner;
        if (credited instanceof ServerPlayer player) {
            winner = player.getUUID();
        } else if (credited instanceof Villager soldier && military(soldier)) {
            winner = session.kingdoms.citizenOwner(soldier.getUUID()).orElse(null);
            if (winner == null || session.settlements.isSovereignRealm(winner)
                    || !ArmyOrders.canCommand(session, winner, winner, soldier.getUUID())) return null;
        } else {
            return null;
        }
        var conqueror = session.server.getPlayerList().getPlayer(winner);
        if (conqueror == null && credited instanceof ServerPlayer player) conqueror = player;
        return new Claimant(winner, conqueror);
    }

    void onMonarchKilled(LivingEntity monarch, DamageSource source) {
        var claimant = claimant(monarch, source);
        if (claimant == null) return;
        UUID winner = claimant.owner();
        ServerPlayer conqueror = claimant.notifier();
        try {
            session.settlements.occupyAfterMonarchDeath(monarch, winner)
                    .ifPresent(result -> finishMonarchOccupation(result, winner, conqueror));
        } catch (IllegalArgumentException | IllegalStateException rejected) {
            if (conqueror != null && rejected instanceof Kingdoms.Failure failure && limitedCapacity(failure)) {
                conqueror.sendSystemMessage(Component.translatable("kingdomsofmc.conquest.royal_transfer_pending"), true);
            } else if (conqueror != null) {
                conqueror.sendSystemMessage(Component.translatable("kingdomsofmc.conquest.failed", rejected.getMessage()));
            }
        }
    }

    private static boolean limitedCapacity(Kingdoms.Failure failure) {
        return switch (failure.reason()) {
            case CLAIM_LIMIT, CITIZEN_LIMIT, RESOURCE_LIMIT -> true;
            default -> false;
        };
    }

    private void finishMonarchOccupation(MonarchOccupation result, UUID winner, ServerPlayer conqueror) {
        Seat formerSeat = data.seats.get(result.defeated());
        if (formerSeat != null && !data.seats.containsKey(winner)) {
            data.seats.put(winner, new Seat(winner, formerSeat.point()));
            data.setDirty();
        }
        holds.values().removeIf(hold -> hold.defender().equals(result.defeated()));
        session.army.remove(result.defeated());
        session.work.remove(result.defeated());
        removeRealm(result.defeated());
        if (conqueror != null) {
            conqueror.sendSystemMessage(Component.translatable("kingdomsofmc.conquest.complete",
                    result.realmName(), result.civilians()));
        }
    }

    private Realm rival(Realm realm, String id) {
        return session.kingdoms.find(id).filter(other -> !other.owner().equals(realm.owner()))
                .orElseThrow(() -> new IllegalArgumentException("Select another active kingdom."));
    }

    private boolean atWar(UUID first, UUID second) {
        return session.kingdoms.realm(first).flatMap(a -> session.kingdoms.realm(second).filter(b -> session.kingdoms.atWar(a.id(), b.id())))
                .isPresent();
    }
}
