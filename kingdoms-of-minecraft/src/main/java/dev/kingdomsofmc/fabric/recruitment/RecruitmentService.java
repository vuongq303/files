package dev.kingdomsofmc.fabric.recruitment;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.fabric.IronChains;
import dev.kingdomsofmc.fabric.badge.BadgePresentation;
import dev.kingdomsofmc.fabric.medieval.settlement.SettlementService;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.simulation.NpcRoster;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.Container;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/** Server-thread recruitment of transported village residents. */
public final class RecruitmentService {
    public static final int DIRECT_VILLAGER_PRICE = 10;
    private static final int DIRECT_INTERACTION_RANGE = 5;
    private static final int BARRACKS_RADIUS = 6;
    private static final long ARRIVAL_TIMEOUT = 6_000;
    private static final AttachmentType<Boolean> RECRUITED = AttachmentRegistry.createPersistent(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "recruited_villager"), Codec.BOOL);

    private final MinecraftServer server;
    private final Kingdoms kingdoms;
    private final NpcRoster roster;
    private final Wanderers wanderers;
    private final TerritoryService territories;
    private final SettlementService settlements;
    private final Supplier<Options> options;
    private final BarracksCheck builtBarracks;
    private final BarracksData registeredBarracks;

    @FunctionalInterface
    public interface BarracksCheck {
        boolean contains(ServerPlayer player, Villager villager, UUID realm);
    }

    public RecruitmentService(MinecraftServer server, Kingdoms kingdoms, NpcRoster roster, Wanderers wanderers,
                              TerritoryService territories, SettlementService settlements, Supplier<Options> options,
                              BarracksCheck builtBarracks) {
        this.server = Objects.requireNonNull(server);
        this.kingdoms = Objects.requireNonNull(kingdoms);
        this.roster = Objects.requireNonNull(roster);
        this.wanderers = Objects.requireNonNull(wanderers);
        this.territories = Objects.requireNonNull(territories);
        this.settlements = Objects.requireNonNull(settlements);
        this.options = Objects.requireNonNull(options);
        this.builtBarracks = Objects.requireNonNull(builtBarracks);
        registeredBarracks = server.overworld().getDataStorage().computeIfAbsent(BarracksData.TYPE);
    }

    public static final class Arrival {
        private final UUID manager;
        private final UUID villager;
        private final UUID realm;
        private final ResourceKey<Level> dimension;
        private final long expires;

        private Arrival(UUID manager, UUID villager, UUID realm, ResourceKey<Level> dimension, long expires) {
            this.manager = manager;
            this.villager = villager;
            this.realm = realm;
            this.dimension = dimension;
            this.expires = expires;
        }

        public UUID villager() { return villager; }
    }

    private record Barracks(UUID realm, GlobalPos bell, BlockPos bed) {
        private static final Codec<Barracks> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("realm").forGetter(Barracks::realm),
                GlobalPos.CODEC.fieldOf("bell").forGetter(Barracks::bell),
                BlockPos.CODEC.fieldOf("bed").forGetter(Barracks::bed)
        ).apply(instance, Barracks::new));
    }

    private static final class BarracksData extends SavedData {
        private static final SavedDataType<BarracksData> TYPE = new SavedDataType<>(
                Identifier.fromNamespaceAndPath("kingdomsofmc", "recruitment_barracks"), () -> new BarracksData(List.of()),
                Barracks.CODEC.listOf(0, 1_024).fieldOf("barracks").xmap(BarracksData::new, BarracksData::snapshot).codec(),
                DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

        final Map<UUID, Barracks> byRealm = new HashMap<>();

        BarracksData(List<Barracks> saved) {
            for (Barracks site : saved) byRealm.put(site.realm(), site);
        }

        private List<Barracks> snapshot() { return List.copyOf(byRealm.values()); }
    }

    public record Options(boolean enabled, int populationCap) {
        public Options {
            if (populationCap < 1 || populationCap > Kingdoms.MAX_CITIZENS) {
                throw new IllegalArgumentException("Invalid recruitment population limit.");
            }
        }

        public static Options fromJson(JsonObject section, boolean enabled) {
            return new Options(enabled,
                    section.has("populationCap") ? section.get("populationCap").getAsInt() : Kingdoms.MAX_CITIZENS);
        }

        public static JsonObject defaultsJson() {
            var section = new JsonObject();
            section.addProperty("populationCap", Kingdoms.MAX_CITIZENS);
            return section;
        }
    }

    public boolean isIndependentVillager(Villager villager) {
        if (villager == null || !villager.isAlive() || Wanderers.isWanderer(villager)
                || villager.getAttachedOrElse(RECRUITED, false)
                || Wanderers.selectedCareer(villager) != null || Wanderers.profession(villager) != null
                || Wanderers.intendedProfession(villager) != null) return false;
        UUID id = villager.getUUID();
        return kingdoms.citizenOwner(id).isEmpty() && territories.member(id).isEmpty() && territories.combatRealm(villager) == null
                && roster.find(id).map(profile -> profile.role() == Role.CIVILIAN && profile.training() == null).orElse(true);
    }

    public String directRecruitIssue(ServerPlayer player, Villager villager) {
        UUID owner = authorized(player, Permission.RECRUIT);
        String issue = candidateIssue(player, villager, owner);
        if (!issue.isEmpty()) return issue;
        if (player.distanceToSqr(villager) > DIRECT_INTERACTION_RANGE * DIRECT_INTERACTION_RANGE
                || !player.hasLineOfSight(villager)) return key("candidate_missing");
        if (!territories.owns(player.level(), villager.blockPosition(), owner)
                || !(isRegisteredBarracks(player.level(), villager.blockPosition(), owner)
                || builtBarracks.contains(player, villager, owner))) return key("need_barracks");
        return "";
    }

    /** The inspected and still chained villager must first arrive at a real barracks. */
    public Arrival beginRecruitment(ServerPlayer player, Villager villager) {
        if (!server.isSameThread()) throw new IllegalStateException(key("site_changed"));
        String issue = directRecruitIssue(player, villager);
        if (!issue.isEmpty()) throw new IllegalStateException(issue);
        return new Arrival(player.getUUID(), villager.getUUID(), authorized(player, Permission.RECRUIT),
                player.level().dimension(), server.overworld().getGameTime() + ARRIVAL_TIMEOUT);
    }

    /** Bind this physical arrival to one exclusive bed, then collect payment and release the rope. */
    public void recruitExistingCivilian(ServerPlayer player, Arrival arrival, BlockPos bed) {
        if (!server.isSameThread() || arrival == null || !arrival.manager.equals(player.getUUID())
                || !arrival.dimension.equals(player.level().dimension())
                || server.overworld().getGameTime() > arrival.expires) {
            throw new IllegalStateException(key("site_changed"));
        }
        UUID owner = authorized(player, Permission.RECRUIT);
        if (!arrival.realm.equals(owner)) throw new IllegalStateException(key("unauthorized"));
        Villager villager = player.level().getEntity(arrival.villager) instanceof Villager resident ? resident : null;
        String issue = candidateIssue(player, villager, owner);
        if (!issue.isEmpty()) throw new IllegalStateException(issue);
        if (!territories.owns(player.level(), villager.blockPosition(), owner)) {
            throw new IllegalStateException(key("need_barracks"));
        }
        UUID id = arrival.villager;
        Container payment = player.getInventory();
        kingdoms.recruit(owner, id);
        try {
            roster.recruitCivilian(id, -(long) villager.getAge(), () -> {
                if (emeralds(payment) < DIRECT_VILLAGER_PRICE) throw new IllegalStateException(key("insufficient_emerald"));
                settlements.designateHome(player, villager, bed);
            });
        } catch (RuntimeException failure) {
            kingdoms.release(owner, id);
            throw failure;
        }
        takeEmeralds(payment, DIRECT_VILLAGER_PRICE);
        villager.setAttached(RECRUITED, true);
        wanderers.receiveDirectCivilian(villager);
        BadgePresentation.refresh(villager, territories);
        IronChains.finishVillageTransport(player, villager);
    }

    private String candidateIssue(ServerPlayer player, Villager villager, UUID owner) {
        var settings = options.get();
        if (!settings.enabled()) return key("disabled");
        Realm realm = owner == null ? null : kingdoms.realm(owner).orElse(null);
        if (realm == null) return key("unauthorized");
        if (!isIndependentVillager(villager) || villager.isBaby() || villager.isNoAi()
                || villager.isTrading() || villager.isPassenger() || villager.isVehicle()
                || villager.level() != player.level()
                || player.level().getEntity(villager.getUUID()) != villager) return key("candidate_missing");
        if (!IronChains.isVillageTransport(player, villager)) return key("transport_from_village");
        if (realm.citizens().size() >= settings.populationCap()
                || (roster.remainingCapacity() == 0 && roster.find(villager.getUUID()).isEmpty())) return key("population_limit");
        return emeralds(player.getInventory()) < DIRECT_VILLAGER_PRICE ? key("insufficient_emerald") : "";
    }

    /** Register a roofed, physically built starter room before the realm has builders. */
    public void designateBarracks(ServerPlayer player, BlockPos bell) {
        UUID owner = authorized(player, Permission.RECRUIT);
        var level = player.level();
        if (!server.isSameThread() || owner == null) throw new IllegalStateException(key("unauthorized"));
        if (!bell.closerToCenterThan(player.position(), 9) || !loaded(level, bell)
                || !territories.owns(level, bell, owner) || !level.getBlockState(bell).is(Blocks.BELL)
                || level.canSeeSky(bell.above())) throw new IllegalStateException(key("invalid_barracks"));
        for (BlockPos candidate : BlockPos.betweenClosed(bell.offset(-BARRACKS_RADIUS, -2, -BARRACKS_RADIUS),
                bell.offset(BARRACKS_RADIUS, 2, BARRACKS_RADIUS))) {
            if (!candidate.closerThan(bell, BARRACKS_RADIUS)) continue;
            BlockPos bed = SettlementService.completeBedHead(level, candidate);
            if (bed == null || !barracksBed(level, owner, bed)) continue;
            if (!registeredBarracks.byRealm.containsKey(owner) && registeredBarracks.byRealm.size() >= 1_024) {
                throw new IllegalStateException(key("invalid_barracks"));
            }
            registeredBarracks.byRealm.put(owner, new Barracks(owner, GlobalPos.of(level.dimension(), bell.immutable()), bed));
            registeredBarracks.setDirty();
            return;
        }
        throw new IllegalStateException(key("invalid_barracks"));
    }

    public boolean isRegisteredBarracks(ServerLevel level, BlockPos position, UUID owner) {
        Barracks site = registeredBarracks.byRealm.get(owner);
        if (site == null || !site.bell().dimension().equals(level.dimension())) return false;
        BlockPos bell = site.bell().pos();
        return position.closerThan(bell, BARRACKS_RADIUS) && Math.abs(position.getY() - bell.getY()) <= 2
                && loaded(level, bell) && loaded(level, position)
                && territories.owns(level, bell, owner) && territories.owns(level, position, owner)
                && level.getBlockState(bell).is(Blocks.BELL)
                && !level.canSeeSky(position.above()) && barracksBed(level, owner, site.bed());
    }

    private boolean barracksBed(ServerLevel level, UUID owner, BlockPos bed) {
        if (SettlementService.completeBedHead(level, bed) == null || level.canSeeSky(bed.above())) return false;
        BlockPos foot = bed.relative(level.getBlockState(bed).getValue(BedBlock.FACING).getOpposite());
        return territories.owns(level, bed, owner) && territories.owns(level, foot, owner);
    }

    private UUID authorized(ServerPlayer player, Permission permission) {
        if (player.isSpectator() || !player.isAlive() || player.level().getServer() != server) return null;
        return territories.realmOf(player.getUUID())
                .filter(realm -> kingdoms.hasRealm(realm) && territories.mayRealm(player.getUUID(), realm, permission))
                .orElse(null);
    }

    private static boolean loaded(ServerLevel level, BlockPos point) {
        return level.getChunkSource().getChunkNow(point.getX() >> 4, point.getZ() >> 4) != null;
    }

    static int emeralds(Container payment) {
        int count = 0;
        for (int slot = 0; slot < payment.getContainerSize(); slot++) {
            var stack = payment.getItem(slot);
            if (stack.is(Items.EMERALD)) count += stack.getCount();
        }
        return count;
    }

    private static void takeEmeralds(Container payment, int amount) {
        int remaining = amount;
        for (int slot = 0; slot < payment.getContainerSize() && remaining > 0; slot++) {
            var stack = payment.getItem(slot);
            if (stack.is(Items.EMERALD)) remaining -= payment.removeItem(slot, remaining).getCount();
        }
        payment.setChanged();
    }

    private static String key(String suffix) {
        return "kingdomsofmc.recruitment." + suffix;
    }

    public static VillageDefense.Role combatRole(Role role) {
        return switch (role) {
            case GUARD -> VillageDefense.Role.GATE_GUARD;
            case INFANTRY -> VillageDefense.Role.INFANTRY;
            case ARCHER -> VillageDefense.Role.ARCHER;
            case CROSSBOWMAN -> VillageDefense.Role.CROSSBOWMAN;
            case SHIELD_GUARD -> VillageDefense.Role.SHIELD_GUARD;
            case CAVALRY -> VillageDefense.Role.CAVALRY;
            case ELITE -> VillageDefense.Role.CAPTAIN;
            default -> null;
        };
    }
}
