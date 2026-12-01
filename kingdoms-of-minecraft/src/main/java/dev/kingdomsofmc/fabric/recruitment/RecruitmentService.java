package dev.kingdomsofmc.fabric.recruitment;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.fabric.badge.BadgePresentation;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.simulation.NpcRoster;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Items;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/** Server-thread recruitment of independent villagers within kingdom territory. */
public final class RecruitmentService {
    public static final int DIRECT_VILLAGER_PRICE = 10;
    private static final int DIRECT_INTERACTION_RANGE = 5;
    private static final AttachmentType<Boolean> RECRUITED = AttachmentRegistry.createPersistent(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "recruited_villager"), Codec.BOOL);

    private final MinecraftServer server;
    private final Kingdoms kingdoms;
    private final NpcRoster roster;
    private final Wanderers wanderers;
    private final TerritoryService territories;
    private final Supplier<Options> options;

    public RecruitmentService(MinecraftServer server, Kingdoms kingdoms, NpcRoster roster, Wanderers wanderers,
                              TerritoryService territories, Supplier<Options> options) {
        this.server = Objects.requireNonNull(server);
        this.kingdoms = Objects.requireNonNull(kingdoms);
        this.roster = Objects.requireNonNull(roster);
        this.wanderers = Objects.requireNonNull(wanderers);
        this.territories = Objects.requireNonNull(territories);
        this.options = Objects.requireNonNull(options);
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
        return candidateIssue(player, villager, authorizedRealm(player));
    }

    public void recruitExistingCivilian(ServerPlayer player, Villager villager) {
        if (!server.isSameThread()) throw new IllegalStateException(key("candidate_missing"));
        Realm realm = authorizedRealm(player);
        String issue = candidateIssue(player, villager, realm);
        if (!issue.isEmpty()) throw new IllegalStateException(issue);
        UUID owner = realm.owner();
        UUID id = villager.getUUID();
        kingdoms.recruit(owner, id);
        try {
            roster.recruitCivilian(id, -(long) villager.getAge(), () -> {
                wanderers.receiveDirectCivilian(villager);
                BadgePresentation.refresh(villager, territories);
            });
        } catch (RuntimeException failure) {
            kingdoms.release(owner, id);
            throw failure;
        }
        villager.setAttached(RECRUITED, true);
        takeEmeralds(player.getInventory(), DIRECT_VILLAGER_PRICE);
    }

    private String candidateIssue(ServerPlayer player, Villager villager, Realm realm) {
        var settings = options.get();
        if (!settings.enabled()) return key("disabled");
        if (realm == null) return key("unauthorized");
        if (!isIndependentVillager(villager) || villager.isBaby() || villager.isNoAi()
                || villager.isTrading() || villager.isPassenger() || villager.isVehicle()
                || villager.level() != player.level()
                || player.level().getEntity(villager.getUUID()) != villager
                || player.distanceToSqr(villager) > DIRECT_INTERACTION_RANGE * DIRECT_INTERACTION_RANGE
                || !player.hasLineOfSight(villager)) return key("candidate_missing");
        if (!territories.owns(player.level(), villager.blockPosition(), realm.owner())) return key("outside_territory");
        if (realm.citizens().size() >= settings.populationCap()
                || (roster.remainingCapacity() == 0 && roster.find(villager.getUUID()).isEmpty())) return key("population_limit");
        return emeralds(player.getInventory()) < DIRECT_VILLAGER_PRICE ? key("insufficient_emerald") : "";
    }

    private Realm authorizedRealm(ServerPlayer player) {
        if (player.isSpectator() || !player.isAlive() || player.level().getServer() != server) return null;
        return territories.realmOf(player.getUUID())
                .filter(realm -> territories.mayRealm(player.getUUID(), realm, Permission.RECRUIT))
                .flatMap(kingdoms::realm)
                .orElse(null);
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
