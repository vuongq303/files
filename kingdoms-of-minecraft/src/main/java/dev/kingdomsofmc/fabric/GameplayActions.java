package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.badge.BadgePresentation;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.recruitment.RecruitmentService;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.fabric.wanderer.Wanderers.Career;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.Objects;
import java.util.UUID;

/** Shared, server-authoritative gameplay operations. It has no command or packet parsing. */
final class GameplayActions {
    private final Session session;

    GameplayActions(Session session) {
        this.session = session;
    }

    Realm realm(ServerPlayer player) {
        return session.territories.realmOf(player.getUUID()).flatMap(session.kingdoms::realm)
                .orElseThrow(() -> new IllegalStateException("Join or found a kingdom first."));
    }

    Realm require(ServerPlayer player, Permission permission) {
        Realm realm = realm(player);
        if (!session.territories.mayRealm(player.getUUID(), realm.owner(), permission)) {
            throw new IllegalStateException("Your badge and assigned duties do not allow this action.");
        }
        return realm;
    }

    void release(ServerPlayer player, Villager npc) {
        Realm realm = require(player, Permission.MANAGE_MEMBERS);
        requireCitizen(realm, npc);
        if (session.territories.member(npc.getUUID()).isPresent()) {
            session.territories.expel(player.getUUID(), npc.getUUID());
        } else {
            var rank = session.territories.badge(npc).orElseThrow(() -> new IllegalStateException("Missing village credentials.")).rank();
            var actorRank = session.territories.badge(player).orElseThrow(() -> new IllegalStateException("Missing active badge.")).rank();
            if (!actorRank.outranks(rank)) throw new IllegalStateException("You can only release a lower-ranked villager.");
            session.kingdoms.release(realm.owner(), npc.getUUID());
        }
        session.settlements.onReleased(npc);
        session.wanderers.onRelease(npc);
    }

    Career career(Villager npc) {
        return session.wanderers.currentCareer(npc);
    }

    boolean military(Villager npc) {
        return session.roster.find(npc.getUUID()).map(ArmyOrders::isSoldier).orElse(false)
                || VillageDefense.militaryRole(npc) != null;
    }

    String careerLock(ServerPlayer player, UUID owner, Villager npc, Career requested) {
        if (!session.territories.mayRealm(player.getUUID(), owner, Permission.RECRUIT)) return "panel.need_permission";
        if (npc.isBaby() || session.territories.badge(npc).filter(badge -> badge.rank() == Rank.RUBY && badge.active()).isPresent()) {
            return "recruitment.eligible_civilian";
        }
        if (session.roster.find(npc.getUUID()).filter(profile -> profile.training() != null).isPresent()) return "profession.training";
        if (session.territories.badge(npc).filter(badge -> badge.active() && badge.realmId().equals(owner)).isEmpty()) {
            return "profession.need_badge";
        }
        if (career(npc) != null) return "profession.fixed";
        if (!session.settlements.hasAssignedHome(npc)) return "profession.need_bed";
        if (requested != null) {
            if (requested.role().military()
                    && !session.territories.mayRealm(player.getUUID(), owner, Permission.TRAIN)) return "panel.need_permission";
            if (requested.role().military() && !Settings.current().army()) return "recruitment.military_disabled";
            if (!requested.role().military() && !Settings.current().work()) return "recruitment.work_disabled";
            return session.wanderers.selectionLock(owner, npc, requested);
        }
        return "";
    }

    void changeCareer(ServerPlayer player, Villager npc, Career career) {
        Realm realm = require(player, Permission.RECRUIT);
        requireCitizen(realm, npc);
        requireNearby(player, npc);
        String error = careerLock(player, realm.owner(), npc, career);
        if (!error.isEmpty()) throw new IllegalStateException("kingdomsofmc." + error);
        session.wanderers.chooseCareer(player, npc, career);
        if (career.role().military()) {
            VillageDefense.chooseService(npc, RecruitmentService.combatRole(career.role()), false);
        }
        BadgePresentation.refresh(npc, session.territories);
    }

    void demobilize(ServerPlayer player, Villager soldier, BlockPos armory) {
        throw new IllegalStateException("kingdomsofmc.profession.fixed");
    }

    void deposit(ServerPlayer player, Resource resource, int amount) {
        Realm realm = require(player, Permission.MANAGE_ECONOMY);
        if (amount < 1 || amount > 64) throw new IllegalArgumentException("Deposit between one and 64 items.");
        Item item = resourceItem(resource);
        if (count(player, item) < amount) throw new IllegalStateException("The required items are missing from your inventory.");
        session.kingdoms.add(realm.owner(), resource, amount);
        take(player, item, amount);
    }

    void disband(ServerPlayer player) {
        Realm realm = requireOwner(player, Permission.MANAGE_TERRITORY);
        if (!session.warehouse.isEmpty(realm.owner())) {
            throw new IllegalStateException("kingdomsofmc.warehouse.empty_before_disband");
        }
        session.territories.removeRealm(realm.owner());
        session.kingdoms.disband(realm.owner());
        session.warehouse.discardEmpty(realm.owner());
        session.progression.remove(realm.owner());
        session.campaigns.removeRealm(realm.owner());
        session.army.remove(realm.owner());
        session.work.remove(realm.owner());
        realm.citizens().forEach(session.roster::remove);
    }

    Realm requireOwner(ServerPlayer player, Permission permission) {
        Realm realm = require(player, permission);
        if (!realm.owner().equals(player.getUUID())) throw new IllegalStateException("This action requires the ruler.");
        return realm;
    }

    void requireCitizen(Realm realm, Villager villager) {
        if (!Objects.equals(session.kingdoms.citizenOwner(villager.getUUID()).orElse(null), realm.owner())) {
            throw new IllegalStateException("This villager belongs to a different kingdom.");
        }
    }

    static void requireNearby(ServerPlayer player, Villager villager) {
        if (villager.level() != player.level() || !villager.isAlive() || player.distanceToSqr(villager) > 25
                || !player.hasLineOfSight(villager)) {
            throw new IllegalStateException("Approach the visible villager within five blocks.");
        }
    }

    static Item resourceItem(Resource resource) {
        return switch (resource) {
            case FOOD -> Items.WHEAT;
            case WOOD -> Items.OAK_LOG;
            case STONE -> Items.COBBLESTONE;
            case IRON -> Items.IRON_INGOT;
            case GOLD -> Items.GOLD_INGOT;
            case TREASURY -> Items.EMERALD;
        };
    }

    static int count(ServerPlayer player, Item item) {
        int count = 0;
        var items = player.getInventory();
        for (int slot = 0; slot < items.getContainerSize(); slot++) {
            var stack = items.getItem(slot);
            if (stack.is(item)) count += stack.getCount();
        }
        return count;
    }

    private static void take(ServerPlayer player, Item item, int amount) {
        var items = player.getInventory();
        for (int slot = 0; slot < items.getContainerSize() && amount > 0; slot++) {
            var stack = items.getItem(slot);
            if (stack.is(item)) amount -= items.removeItem(slot, amount).getCount();
        }
    }
}
