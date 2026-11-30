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
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Shared, server-authoritative gameplay operations. It has no command or packet parsing. */
final class GameplayActions {
    private static final List<EquipmentSlot> MILITARY_KIT = List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST,
            EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND);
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

    void profession(ServerPlayer player, Villager npc, Role role) {
        Realm realm = require(player, Permission.RECRUIT);
        if (!Settings.current().work()) throw new IllegalStateException("World jobs are disabled.");
        requireCitizen(realm, npc);
        requireCivilianWork(npc);
        session.wanderers.assignWork(player, npc, role);
    }

    Career career(Villager npc) {
        Career selected = Wanderers.selectedCareer(npc);
        var profile = session.roster.find(npc.getUUID()).orElse(null);
        if (profile != null && profile.role().military()) return Career.valueOf(profile.role().name());
        if (selected != null) return selected;
        if (Wanderers.careerPending(npc)) return null;
        var assignment = Wanderers.profession(npc);
        if (assignment != null) return Career.valueOf(assignment.job().name());
        var intended = Wanderers.intendedProfession(npc);
        if (intended != null) return Career.valueOf(intended.name());
        if (profile != null && profile.role() != Role.CIVILIAN) return Career.valueOf(profile.role().name());
        return Career.fromVanilla(npc);
    }

    boolean needsArmory(Villager npc) {
        return military(npc) && (!VillageDefense.selfEquipped(npc) || session.gates.isPosted(npc.getUUID())
                || MILITARY_KIT.stream().anyMatch(slot -> !npc.getItemBySlot(slot).isEmpty()));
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
        if (requested != null) {
            boolean serving = military(npc);
            if ((requested.role().military() || serving)
                    && !session.territories.mayRealm(player.getUUID(), owner, Permission.TRAIN)) return "panel.need_permission";
            if (requested.role().military() && !Settings.current().army()) return "recruitment.military_disabled";
            if (!requested.role().military() && serving && needsArmory(npc)) return "profession.need_armory";
            if (!requested.role().military() && requested != Career.CIVILIAN && !Settings.current().work()) return "recruitment.work_disabled";
        }
        return "";
    }

    void changeCareer(ServerPlayer player, Villager npc, Career career) {
        Realm realm = require(player, Permission.RECRUIT);
        requireCitizen(realm, npc);
        requireNearby(player, npc);
        String error = careerLock(player, realm.owner(), npc, career);
        if (!error.isEmpty()) throw new IllegalStateException("kingdomsofmc." + error);
        if (career == career(npc) && Wanderers.selectedCareer(npc) != null) return;
        boolean serving = military(npc);
        session.wanderers.chooseCareer(player, npc, career);
        if (career.role().military()) {
            VillageDefense.chooseService(npc, RecruitmentService.combatRole(career.role()), serving);
        } else if (serving) {
            VillageDefense.clearOrderedAttack(npc);
            VillageDefense.clearAssignment(npc);
            VillageDefense.clearSelfEquipped(npc);
        }
        BadgePresentation.refresh(npc, session.territories);
    }

    void requireCivilianWork(Villager npc) {
        if (session.roster.find(npc.getUUID()).map(ArmyOrders::isSoldier).orElse(false)) {
            throw new IllegalStateException("Return the military equipment to an armory before assigning a civilian job.");
        }
    }

    void demobilize(ServerPlayer player, Villager soldier, BlockPos armory) {
        Realm realm = require(player, Permission.TRAIN);
        requireCitizen(realm, soldier);
        if (!session.roster.find(soldier.getUUID()).map(ArmyOrders::isSoldier).orElse(false)) {
            throw new IllegalStateException("This citizen is not serving in the army.");
        }
        if (!session.territories.owns(player.level(), armory, realm.owner())
                || !(player.level().getBlockEntity(armory) instanceof BarrelBlockEntity barrel)) {
            throw new IllegalStateException("Choose an armory barrel inside your own territory.");
        }
        if (session.gates.isPosted(soldier.getUUID())) {
            throw new IllegalStateException("Reassign this soldier from the gate before discharging them.");
        }
        var equipment = MILITARY_KIT.stream()
                .filter(slot -> !soldier.getItemBySlot(slot).isEmpty()).toList();
        var emptySlots = new ArrayList<Integer>(equipment.size());
        for (int slot = 0; slot < barrel.getContainerSize() && emptySlots.size() < equipment.size(); slot++) {
            if (barrel.getItem(slot).isEmpty()) emptySlots.add(slot);
        }
        if (emptySlots.size() != equipment.size()) throw new IllegalStateException("Make room in the armory barrel first.");

        session.roster.assign(soldier.getUUID(), Role.CIVILIAN);
        session.wanderers.onRelease(soldier);
        VillageDefense.clearOrderedAttack(soldier);
        VillageDefense.clearAssignment(soldier);
        VillageDefense.clearSelfEquipped(soldier);
        for (int index = 0; index < equipment.size(); index++) {
            var source = equipment.get(index);
            barrel.setItem(emptySlots.get(index), soldier.getItemBySlot(source));
            soldier.setItemSlot(source, ItemStack.EMPTY);
        }
        barrel.setChanged();
    }

    void deposit(ServerPlayer player, Resource resource, int amount) {
        Realm realm = require(player, Permission.MANAGE_ECONOMY);
        if (amount < 1 || amount > 64) throw new IllegalArgumentException("Deposit between one and 64 items.");
        Item item = resourceItem(resource);
        if (count(player, item) < amount) throw new IllegalStateException("The required items are missing from your inventory.");
        session.kingdoms.add(realm.owner(), resource, amount);
        take(player, item, amount);
    }

    void war(ServerPlayer player, String rival) {
        Realm realm = require(player, Permission.MANAGE_DIPLOMACY);
        if (!Settings.current().war()) throw new IllegalStateException("War declarations are disabled.");
        session.kingdoms.war(realm.owner(), rival);
        session.campaigns.afterWarDeclared(realm.owner(), rival);
    }

    boolean peace(ServerPlayer player, String rival) {
        Realm realm = require(player, Permission.MANAGE_DIPLOMACY);
        if (!Settings.current().diplomacy()) throw new IllegalStateException("Diplomacy is disabled.");
        return session.kingdoms.offerPeace(realm.owner(), rival)
                || session.settlements.respondToPeaceOffer(realm.owner(), rival);
    }

    void disband(ServerPlayer player) {
        Realm realm = requireOwner(player, Permission.MANAGE_TERRITORY);
        session.territories.removeRealm(realm.owner());
        session.kingdoms.disband(realm.owner());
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
