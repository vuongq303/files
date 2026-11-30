package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.ManagementService.Mode;
import dev.kingdomsofmc.fabric.ManagementService.View;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Action;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Choice;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Field;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.MapPoint;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Row;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Section;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Snapshot;
import dev.kingdomsofmc.fabric.medieval.golem.GolemController;
import dev.kingdomsofmc.fabric.medieval.golem.WardenGolem;
import dev.kingdomsofmc.fabric.recruitment.RecruitmentService;
import dev.kingdomsofmc.fabric.recruitment.RecruitmentService.Kind;
import dev.kingdomsofmc.fabric.territory.defense.BorderDefense.PostKind;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.Territory;
import dev.kingdomsofmc.fabric.territory.TerritoryStatus;
import dev.kingdomsofmc.fabric.territory.gate.GateService;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.fabric.wanderer.Wanderers.Career;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static dev.kingdomsofmc.fabric.management.net.ManagementPayloads.text;

/** Builds a bounded view and an explicit set of actions for the current server session. */
final class ManagementPages {
    private static final Field SITE_NAME = new Field(text("field.territory_name"), text("field.base_or_district"), "", 48);
    private static final Field HEIGHT = options("field.vertical_protection", "full", List.of(
            localizedChoice("full", text("choice.full_height")), localizedChoice("limited", text("choice.corner_heights"))));
    private static final Field RANK = enums("field.badge_rank", Rank.COPPER, Rank.COPPER, Rank.SILVER, Rank.GOLD, Rank.EMERALD, Rank.DIAMOND);
    private static final Field AUTHORITY = enums("field.permission", Permission.ENTER, Permission.values());
    private static final Field BOOLEAN = options("field.enabled", "true", List.of(
            localizedChoice("true", text("choice.enable")), localizedChoice("false", text("choice.disable"))));
    private static final Component RISK = text("panel.confirm");

    private final Session session;
    private final ServerPlayer player;
    private final View view;
    private final Realm realm;
    private final UUID owner;
    private final List<Territory> territories;
    private final Entity target;
    private List<Villager> villagers;

    ManagementPages(Session session, ServerPlayer player, View view) {
        this.session = session;
        this.player = player;
        this.view = view;
        realm = session.territories.realmOf(player.getUUID()).flatMap(session.kingdoms::realm).orElse(null);
        owner = realm == null ? null : realm.owner();
        territories = owner == null ? List.of() : session.territories.list(owner).stream().limit(100).toList();
        target = view.target == null ? null : player.level().getEntity(view.target);
    }

    Snapshot snapshot(long revision, Page initial) {
        if (initial == Page.CONTEXT && target instanceof Villager villager
                && session.recruitment.isIndependentVillager(villager)) {
            Component empty = Component.empty();
            var option = new Action("recruit_existing", text("recruitment.recruit_existing", RecruitmentService.DIRECT_VILLAGER_PRICE),
                    "minecraft:emerald", message(session.recruitment.directRecruitIssue(player, villager)), empty, List.of());
            var row = new Row(villager.getUUID().toString(), empty, empty, empty, List.of(), List.of(option));
            var section = new Section(Page.CONTEXT, empty, List.of(row), List.of());
            return new Snapshot(view.token, revision, false, Page.CONTEXT, view.mode != Mode.NONE, empty, empty,
                    List.of(section), List.of());
        }
        if (initial == Page.FOUNDING && realm == null) {
            return new Snapshot(view.token, revision, false, initial, view.closedForWorld,
                    text("panel.independent"), text("panel.visitor"), List.of(founding()), List.of());
        }
        if (initial == Page.CONTEXT && target instanceof Villager villager && owns(villager)) {
            return new Snapshot(view.token, revision, false, initial, false,
                    Component.empty(), Component.empty(), List.of(residentContext(villager)), List.of());
        }
        villagers = player.level().getEntitiesOfClass(Villager.class, player.getBoundingBox().inflate(18), Villager::isAlive)
                .stream().sorted(Comparator.comparingDouble(player::distanceToSqr)).limit(48).toList();
        var sections = new ArrayList<>(List.of(overview(), territory(), map(), population(Page.POPULATION),
                population(Page.WANDERERS), population(Page.PROFESSIONS), military(), ranks(), gates(), buildings(),
                resources(), golems(), diplomacy(Page.DIPLOMACY), diplomacy(Page.WAR), journal(), settings(), context(),
                quick(), defense(), AccessPages.section(session, player, view.accessPage), recruitment()));
        if (realm == null) sections.add(1, founding());
        var points = new ArrayList<MapPoint>();
        for (var area : territories) {
            var b = area.bounds();
            points.add(new MapPoint(area.id().toString(), area.name(), area.capital() ? "capital" : "territory",
                    b.dimension().toString(), b.minX(), b.minZ(), b.maxX(), b.maxZ(), session.territories.style(area.realmId()).color()));
        }
        for (var gate : session.gates.gates(player).stream().limit(60).toList()) {
            var point = gate.shape().center();
            points.add(new MapPoint(gate.id().toString(), GateService.title(gate), "gate", gate.dimension().toString(),
                    point.getX(), point.getZ(), ManagementService.YELLOW));
        }
        if (view.first != null && view.second != null) {
            var b = view.bounds(false);
            points.add(new MapPoint("selection", text("map.selection"), "selection", view.dimension.toString(), b.minX(), b.minZ(),
                    b.maxX(), b.maxZ(), view.selectionError.isEmpty() ? ManagementService.GREEN : ManagementService.RED));
        }
        var pos = player.blockPosition();
        points.add(new MapPoint("player", text("map.player"), "player", player.level().dimension().identifier().toString(),
                pos.getX(), pos.getZ(), 0xf6f3e8));
        return new Snapshot(view.token, revision, view.quick, initial, view.mode != Mode.NONE && !view.surveyedFounding(),
                realm == null ? text("panel.independent") : Component.literal(realm.name()),
                session.territories.badge(player).map(badge -> (Component) text("rank." + key(badge.rank())))
                        .orElseGet(() -> text("panel.visitor")), sections, points);
    }

    private Section overview() {
        List<Row> rows = realm == null ? List.of(translatedRow("realm", text("panel.independent"), text("hint.first_realm")))
                : List.of(translatedRow("realm", Component.literal(realm.name()), text("panel.realm_summary", realm.citizens().size(), territories.size())));
        return translatedSection(Page.OVERVIEW, text("hint.overview"), rows,
                localizedAction("disband", "action.dissolve_kingdom", "barrier", ownerLockText(Permission.MANAGE_TERRITORY),
                        text("panel.dissolve_confirmation")));
    }

    private Section founding() {
        var start = localizedAction("begin_found", "action.choose_two_corners", "wooden_axe", Component.empty(), Component.empty());
        if (!view.surveyedFounding()) {
            return new Section(Page.FOUNDING, text("hint.founding"), List.of(), List.of(start));
        }
        var b = view.bounds(false);
        var area = new Row("selection", text("panel.selected_area"), Component.literal(view.dimension.toString()),
                message(view.selectionError), List.of(text("panel.corner", 1, view.first.toShortString()),
                text("panel.corner", 2, view.second.toShortString()), text("panel.area", b.width(), b.depth(), b.area())), List.of());
        var confirm = localizedAction("found", "action.confirm_kingdom", "golden_helmet", Component.empty(), Component.empty());
        return new Section(Page.FOUNDING, Component.empty(), List.of(area), List.of(view.selectionError.isEmpty() ? confirm : start));
    }

    private Section territory() {
        var rows = new ArrayList<Row>(selectionRows());
        var actions = new ArrayList<Action>();
        actions.add(localizedAction("begin_claim", "action.add_a_territory", "map", lockText(Permission.MANAGE_TERRITORY), Component.empty()));
        if (view.second != null && view.mode == Mode.CLAIM) actions.add(localizedAction("claim", "action.confirm_land", "filled_map", lockText(Permission.MANAGE_TERRITORY), RISK, SITE_NAME, HEIGHT));
        if (view.second != null && view.mode == Mode.RESIZE) actions.add(localizedAction("resize", "action.confirm_change", "filled_map", lockText(Permission.MANAGE_TERRITORY), RISK, HEIGHT));
        Field others = choicesOfRealms();
        for (var area : territories) {
            Component reason = area.legacy() ? text("panel.legacy_claim") : lockText(Permission.MANAGE_TERRITORY);
            var buttons = new ArrayList<>(List.of(localizedAction("begin_resize", "action.expand_or_shrink", "wooden_axe", reason, Component.empty()),
                    localizedAction("capital", "action.designate_capital", "gold_block", lockText(Permission.MANAGE_TERRITORY), RISK),
                    localizedAction("status", "action.border_status", "shield", reason, RISK,
                            enums("field.status", TerritoryStatus.PEACE, TerritoryStatus.PEACE, TerritoryStatus.ALERT, TerritoryStatus.BLOCKADE)),
                    localizedAction("abandon", "action.abandon_territory", "barrier", reason, text("panel.release_confirmation"))));
            if (others != null) buttons.add(localizedAction("transfer", "action.offer_transfer", "paper", reason, RISK, others));
            var b = area.bounds();
            var status = enumText(area.status());
            rows.add(new Row(area.id().toString(), Component.literal(area.name()), Component.literal(b.dimension().toString()),
                    area.capital() ? text("panel.capital_status", status) : status,
                    List.of(text("panel.bounds", b.minX(), b.minZ(), b.maxX(), b.maxZ()), text("panel.size", b.width(), b.depth()),
                            b.minY() == null ? text("panel.all_heights") : text("panel.range_y", b.minY(), b.maxY())), buttons));
        }
        if (owner != null) session.territories.transfers(owner).stream().filter(offer -> offer.nextRealm().equals(owner))
                .limit(20).forEach(offer -> rows.add(translatedRow(offer.id().toString(), text("panel.incoming_transfer"), text("panel.from", offer.fromRealm().toString()),
                        localizedAction("accept_transfer", "action.accept_land", "filled_map", lockText(Permission.MANAGE_TERRITORY), RISK))));
        return new Section(Page.TERRITORY, text("hint.territory"), rows, actions);
    }

    private Section map() {
        return translatedSection(Page.MAP, text("hint.map"), List.of());
    }

    private List<Row> selectionRows() {
        if (view.first == null) return List.of();
        if (view.second == null) return List.of(translatedRow("selection", text("panel.first_corner_label"), Component.literal(view.first.toShortString())));
        var b = view.bounds(false);
        return List.of(new Row("selection", text("panel.selected_area"), Component.literal(view.dimension.toString()),
                text(view.selectionError.isEmpty() ? "panel.surveyed" : "panel.check_selection"),
                List.of(text("panel.corner", 1, view.first.toShortString()), text("panel.corner", 2, view.second.toShortString()),
                        text("panel.area", b.width(), b.depth(), b.area()),
                        view.selectionError.isEmpty() ? text("panel.validate_ownership") : message(view.selectionError)), List.of()));
    }

    private Section population(Page page) {
        boolean wanderersOnly = page == Page.WANDERERS;
        boolean workOnly = page == Page.PROFESSIONS;
        var rows = new ArrayList<Row>();
        if (page == Page.POPULATION && owner != null) {
            int shortage = session.settlements.housingShortage(owner);
            if (shortage > 0) rows.add(translatedRow("housing", text("panel.housing_shortage", shortage), Component.empty()));
        }
        for (var villager : villagers) {
            boolean owns = owns(villager);
            boolean wanderer = Wanderers.isWanderer(villager);
            if (wanderersOnly && !wanderer || workOnly && !owns || page == Page.POPULATION && !owns) continue;
            rows.add(villagerRow(villager));
        }
        if (page == Page.POPULATION && realm != null) {
            var local = new HashSet<UUID>();
            for (Villager villager : villagers) local.add(villager.getUUID());
            realm.citizens().stream().filter(id -> !local.contains(id))
                    .limit(76).forEach(id -> rows.add(translatedRow(id.toString(), text("panel.citizen", shortId(id)), text("panel.out_of_range"))));
        }
        return translatedSection(page, text(switch (page) {
            case WANDERERS -> "hint.wanderers";
            case PROFESSIONS -> "hint.professions";
            default -> "hint.population";
        }), rows);
    }

    private Row villagerRow(Villager villager) {
        String id = villager.getUUID().toString();
        var profile = session.roster.find(villager.getUUID()).orElse(null);
        var wanderer = Wanderers.profile(villager);
        boolean own = owns(villager);
        boolean free = session.kingdoms.citizenOwner(villager.getUUID()).isEmpty();
        var plannedWork = own ? Wanderers.intendedProfession(villager) : null;
        var details = new ArrayList<Component>();
        details.add(text("panel.health", Math.round(villager.getHealth()), Math.round(villager.getMaxHealth())));
        if (own && session.settlements.lackingHome(villager)) details.add(text("panel.home_missing"));
        if (plannedWork != null) details.add(text("panel.planned_work", text("recruitment.kind." + plannedWork.getSerializedName())));
        if (profile != null) {
            details.add(text("panel.profile", enumText(profile.sex()), enumText(profile.stage()), profile.experience()));
            if (profile.training() != null) details.add(text("panel.training", enumText(profile.training().role()), profile.training().remainingTicks()));
        }
        var personalBadge = session.territories.badge(villager);
        personalBadge.ifPresent(badge -> details.add(text(badge.active() ? "panel.badge_active" : "panel.badge_revoked", enumText(badge.rank()))));
        if (wanderer != null) {
            details.add(text("panel.former_job", enumText(Wanderers.sex(villager)), wanderer.age(), enumText(wanderer.pastJob())));
            details.add(text("panel.skills", wanderer.workSkill(), wanderer.combatSkill()));
        }
        var buttons = new ArrayList<Action>();
        boolean serving = profile != null && ArmyOrders.isSoldier(profile);
        if (own) {
            Component civilianWork = serving ? text("panel.need_armory") : lockText(Permission.RECRUIT);
            buttons.add(localizedAction("profession", "action.assign_civilian_job", "iron_hoe", civilianWork, Component.empty(),
                    enums("field.job", Role.CIVILIAN, Role.CIVILIAN, Role.FARMER, Role.BUILDER)));
            buttons.add(localizedAction("begin_workplace", "action.designate_workplace", "smithing_table", civilianWork, Component.empty(),
                    enums("field.job", plannedWork == null ? Wanderers.PastJob.SMITH : plannedWork, Wanderers.PastJob.values())));
            if (!serving) {
                buttons.add(localizedAction("begin_home", "action.assign_home", "red_bed", lockText(Permission.RECRUIT), Component.empty()));
            }
            buttons.add(labelAction("train_target", "recruitment.train_existing", "minecraft:iron_sword",
                    villager.isBaby() || serving || profile != null && profile.training() != null
                            ? text("recruitment.eligible_civilian") : lockText(Permission.TRAIN),
                    Component.empty(), kinds(Arrays.stream(Kind.values()).filter(Kind::military).toList())));
            buttons.add(localizedAction("release", "action.release_citizen", "barrier", lockText(Permission.MANAGE_MEMBERS), RISK));
            if (wanderer != null) {
                buttons.add(localizedAction("wanderer_follow", "action.follow_or_stop", "lead", lockText(Permission.RECRUIT), Component.empty(), BOOLEAN));
                Field bases = bases();
                if (bases != null) buttons.add(localizedAction("wanderer_base", "action.travel_to_a_base", "map", lockText(Permission.RECRUIT), Component.empty(), bases));
            }
        } else if (free && wanderer != null && !villager.isBaby()) {
            buttons.add(labelAction("recruit_target", "recruitment.select_resident", "minecraft:emerald",
                    lockText(Permission.RECRUIT), Component.empty(), kinds(List.of(Kind.WANDERER))));
        }
        if (personalBadge.map(badge -> badge.rank() == Rank.RUBY).orElse(false)) {
            session.territories.realmOf(villager).flatMap(session.kingdoms::realm).filter(rival -> !rival.owner().equals(owner))
                    .ifPresent(rival -> details.add(text("panel.ruler_of", Component.literal(rival.name()))));
        }
        if (own && profile != null && ArmyOrders.isSoldier(profile)) {
            buttons.add(localizedAction("select_soldier", "action.select_this_soldier", "shield", armyLockText(villager.getUUID()), Component.empty()));
            buttons.add(localizedAction("begin_armory", "action.discharge_at_an_armory_barrel", "barrel", lockText(Permission.TRAIN), RISK));
        }
        return new Row(id, text(wanderer != null && free ? "panel.wanderer" : "panel.resident", shortId(villager.getUUID())),
                profile == null ? villager.getType().getDescription() : enumText(profile.role()),
                text(own ? "status.citizen" : free ? "status.independent" : "status.foreign"), details, buttons);
    }

    private Section military() {
        var rows = new ArrayList<Row>();
        if (realm != null) for (var villager : villagers) {
            if (owns(villager) && session.roster.find(villager.getUUID()).map(ArmyOrders::isSoldier).orElse(false)) rows.add(villagerRow(villager));
        }
        var orders = new ArrayList<Action>();
        orders.add(localizedAction("select_soldier", "action.select_entire_company", "white_banner", armyLockText(null), Component.empty()));
        orders.addAll(unitOrders());
        return new Section(Page.MILITARY, text("hint.military", view.selectedSoldier == null
                ? text("panel.nearby_company") : text("panel.soldier", shortId(view.selectedSoldier))), rows, orders);
    }

    private List<Action> unitOrders() {
        return unitOrders(view.selectedSoldier);
    }

    private List<Action> unitOrders(UUID soldier) {
        var list = new ArrayList<Action>();
        Component reason = armyLockText(soldier);
        for (var order : List.of(ArmyOrders.Mode.FOLLOW, ArmyOrders.Mode.HOLD, ArmyOrders.Mode.DEFEND, ArmyOrders.Mode.RETREAT, ArmyOrders.Mode.BARRACKS)) {
            list.add(order("army_order", order, reason));
        }
        for (var order : List.of(ArmyOrders.Mode.PATROL, ArmyOrders.Mode.GUARD_GATE, ArmyOrders.Mode.GUARD_KING, ArmyOrders.Mode.GUARD_GOLEM)) {
            list.add(order("begin_order", order, reason));
        }
        return list;
    }

    private Section quick() {
        return new Section(Page.QUICK, text("hint.quick"), List.of(), unitOrders());
    }

    private Action order(String id, ArmyOrders.Mode mode, Component reason) {
        return localizedAction(id + ":" + mode.name(), "order." + key(mode), mode == ArmyOrders.Mode.FOLLOW ? "lead" : "shield",
                reason, Component.empty(), enums("field.order", mode, mode));
    }

    private Action order(String id, ArmyOrders.Mode mode, String reason) {
        return order(id, mode, mode == ArmyOrders.Mode.CAPTURE && view.selectedSoldier != null
                ? text("panel.need_company") : message(reason));
    }

    private Section ranks() {
        var rows = new ArrayList<Row>();
        if (owner == null) return translatedSection(Page.RANKS, text("hint.badge_ruler"), rows);
        session.territories.badge(owner).ifPresent(badge -> rows.add(translatedRow(owner.toString(), text("panel.ruler"), text("panel.ruby_admin"))));
        var unitChoices = villagers.stream().filter(this::owns)
                .filter(npc -> session.roster.find(npc.getUUID()).map(ArmyOrders::isSoldier).orElse(false))
                .limit(24).map(npc -> localizedChoice(npc.getUUID().toString(), text("panel.soldier", shortId(npc.getUUID())))).toList();
        Field unit = unitChoices.isEmpty() ? null : options("field.soldier", unitChoices.getFirst().id(), unitChoices);
        for (var member : session.territories.members(owner).stream().limit(76).toList()) {
            Component label = player.level().getEntity(member.holder()) instanceof ServerPlayer online
                    ? Component.literal(online.getGameProfile().name()) : text("panel.member", shortId(member.holder()));
            var actions = new ArrayList<>(List.of(
                            localizedAction("badge_rank", "action.promote_or_demote", "gold_ingot", lockText(Permission.MANAGE_BADGES), RISK, RANK),
                            localizedAction("badge_revoke", "action.revoke_badge", "barrier", lockText(Permission.MANAGE_BADGES), RISK),
                            localizedAction("badge_reissue", "action.reissue_badge", "paper", lockText(Permission.MANAGE_BADGES), RISK),
                            localizedAction("badge_grant", "action.delegate_permission", "writable_book", lockText(Permission.MANAGE_MEMBERS), RISK, AUTHORITY),
                            localizedAction("badge_ungrant", "action.remove_permission", "book", lockText(Permission.MANAGE_MEMBERS), RISK, AUTHORITY),
                            localizedAction("military_authority", "action.military_appointment", "iron_sword", lockText(Permission.MANAGE_MEMBERS), RISK, BOOLEAN),
                            localizedAction("expel", "action.expel_member", "barrier", lockText(Permission.MANAGE_MEMBERS), RISK)));
            if (unit != null) {
                Component reason = !member.military() || !member.rank().isAtLeast(Rank.GOLD)
                        ? text("panel.need_military_rank") : lockText(Permission.MANAGE_BADGES);
                actions.add(localizedAction("badge_unit", "action.assign_a_soldier", "shield", reason, RISK, unit));
                actions.add(localizedAction("badge_ununit", "action.unassign_soldier", "shears", reason, RISK, unit));
            }
            var details = new ArrayList<Component>();
            details.add(text("panel.credential", member.badge().id().toString()));
            details.add(text(member.military() ? "action.military_appointment" : "panel.civilian_appointment"));
            details.add(text("panel.grant_count", member.grants().size()));
            member.grants().stream().limit(17).forEach(grant -> details.add(grant.scope() == null ? enumText(grant.permission())
                    : text("panel.grant_scope", enumText(grant.permission()), session.territories.territory(grant.scope())
                            .map(site -> Component.literal(site.name())).orElseGet(() -> Component.literal(grant.scope().toString())))));
            rows.add(new Row(member.holder().toString(), label, enumText(member.rank()),
                    text(member.badge().active() ? "status.active" : "status.revoked"), details, actions));
        }
        for (var guest : session.server.getPlayerList().getPlayers().stream().limit(35).toList()) {
            if (!guest.getUUID().equals(player.getUUID()) && session.territories.realmOf(guest.getUUID()).isEmpty()) {
                rows.add(translatedRow(guest.getUUID().toString(), Component.literal(guest.getGameProfile().name()), text("panel.independent_player"),
                        localizedAction("badge_appoint", "action.issue_badge", "paper", lockText(Permission.MANAGE_MEMBERS), RISK, RANK)));
            }
        }
        for (var villager : villagers) {
            if (owns(villager) && session.territories.member(villager.getUUID()).isEmpty()) {
                rows.add(translatedRow(villager.getUUID().toString(), text("panel.resident", shortId(villager.getUUID())), text("panel.automatic_badge"),
                        localizedAction("badge_appoint", "action.set_individual_badge", "paper", lockText(Permission.MANAGE_MEMBERS), RISK, RANK)));
            }
        }
        return translatedSection(Page.RANKS, text("hint.ranks"), rows);
    }

    private Section gates() {
        var indexed = new LinkedHashMap<UUID, GateService.Gate>();
        session.gates.gates(player).stream().limit(70).forEach(gate -> indexed.put(gate.id(), gate));
        session.gates.nearby(player).ifPresent(gate -> indexed.putIfAbsent(gate.id(), gate));
        var rows = new ArrayList<Row>();
        for (var gate : indexed.values()) {
            boolean own = gate.realmId().equals(owner);
            boolean destroyed = gate.health() == 0;
            Component reason = !own ? text("panel.foreign_gate")
                    : session.territories.territory(gate.territoryId())
                            .filter(area -> session.territories.may(player.getUUID(), area, Permission.MANAGE_GATES)).isPresent()
                            ? Component.empty() : lockText(Permission.MANAGE_GATES);
            Component controls = destroyed ? text("gate.destroyed_manage") : reason;
            var buttons = new ArrayList<Action>();
            var details = new ArrayList<>(List.of(gateHealth(gate), text("panel.guards", gate.guards().size(), gate.requiredGuards()),
                    text("panel.gate_size", gate.shape().width(), gate.shape().height())));
            if (own) {
                buttons.add(localizedAction("gate_open", "action.open_gate", "oak_fence_gate", controls, Component.empty()));
                buttons.add(localizedAction("gate_close", "action.close_gate", "oak_fence_gate", controls, Component.empty()));
                if ((gate.large() || gate.natural()) && !destroyed) {
                    boolean automatic = gate.mode() == GateService.Mode.AUTO;
                    details.add(text(automatic ? "gate.automatic_hint" : "gate.automatic_override"));
                    if (!automatic) {
                        buttons.add(localizedAction("gate_auto", "action.gate_automatic", "clock", controls, Component.empty()));
                    }
                }
                buttons.add(localizedAction("gate_lock", "action.blockade", "iron_door", controls, RISK, BOOLEAN));
                if (destroyed) details.add(text(gate.large() ? "gate.rebuild_large_hint" : "gate.rebuild_hint"));
                else if (gate.health() < gate.maxHealth()) details.add(text("gate.repair_hint"));
                buttons.add(localizedAction("gate_repair", destroyed ? "action.rebuild_gate" : "action.repair_gate",
                        destroyed ? "oak_fence_gate" : "iron_ingot", gate.health() >= gate.maxHealth()
                                ? text("gate.full_health") : reason, RISK));
                buttons.add(localizedAction("gate_guard", "action.assign_selected_soldier", "shield", view.selectedSoldier == null
                        ? text("panel.choose_soldier") : controls, Component.empty()));
                if (!gate.natural() && !gate.multiblock() && !destroyed) {
                    buttons.add(localizedAction("gate_remove", "action.unregister_gate", "barrier", reason, RISK));
                }
                if (!gate.guards().isEmpty()) buttons.add(localizedAction("gate_unassign", "action.remove_guard", "shears", reason, RISK,
                        options("field.assigned_guard", gate.guards().getFirst().toString(), gate.guards().stream().limit(16)
                                .map(guard -> localizedChoice(guard.toString(), text("panel.guard", shortId(guard)))).toList())));
            } else {
                var rival = session.kingdoms.realm(gate.realmId()).orElse(null);
                Component blocked = realm != null && rival != null && session.kingdoms.atWar(realm.id(), rival.id())
                        ? Component.empty() : text("panel.need_war_for_gate");
                if (blocked.getString().isEmpty() && !destroyed) details.add(text("gate.attack_hint"));
                buttons.add(localizedAction("gate_siege", "action.capture_gate", "iron_sword",
                        destroyed ? text("gate.destroyed_manage") : blocked, RISK));
            }
            rows.add(new Row(gate.id().toString(), GateService.title(gate), Component.literal(gate.shape().center().toShortString()),
                    destroyed ? text("status.destroyed") : enumText(gate.state()), details, buttons));
        }
        var actions = new ArrayList<Action>();
        actions.add(localizedAction("begin_gate", "action.select_gate_blocks", "oak_fence_gate", lockText(Permission.MANAGE_GATES), Component.empty()));
        if (view.mode == Mode.GATE && view.second != null) actions.add(localizedAction("gate_register", "action.register_gate", "oak_fence_gate", lockText(Permission.MANAGE_GATES), RISK, SITE_NAME));
        return new Section(Page.GATES, text("gate.management_hint"), rows, actions);
    }

    private static Component gateHealth(GateService.Gate gate) {
        int filled = Math.clamp((int) Math.ceil(10.0 * gate.health() / gate.maxHealth()), 0, 10);
        return Component.empty().append(Component.literal("■".repeat(filled)).withStyle(ChatFormatting.GREEN))
                .append(Component.literal("■".repeat(10 - filled)).withStyle(ChatFormatting.DARK_GRAY))
                .append("  ").append(GateService.healthLabel(gate.health(), gate.maxHealth()));
    }

    private Section buildings() {
        Component reason = ownerLockText(Permission.BUILD);
        if (!Settings.current().work()) reason = text("panel.work_disabled");
        String active = session.work.buildStatus(player);
        return BlueprintMenu.section(session, player, view, owner,
                active.isEmpty() ? null : translatedRow("building", text("menu.construction"), Component.literal(active)), List.of(
                localizedAction("build", "action.start_a_building", "bricks", reason, RISK, options("field.blueprint", "hut", List.of(localizedChoice("hut", text("choice.hut")), localizedChoice("watchtower", text("choice.watchtower"))))),
                localizedAction("build_cancel", "action.cancel_project", "barrier", active.isEmpty() ? text("panel.no_active_project") : reason, RISK),
                localizedAction("field_mark", "action.mark_farm_here", "wheat", reason, Component.empty()), localizedAction("field_clear", "action.clear_farm", "shears", reason, RISK)));
    }

    private Section resources() {
        var rows = new ArrayList<Row>();
        if (realm != null) for (Resource resource : Resource.values()) {
            String item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(GameplayActions.resourceItem(resource)).getPath();
            int count = GameplayActions.count(player, GameplayActions.resourceItem(resource));
            rows.add(translatedRow(resource.name(), text("resource." + key(resource)), text("panel.inventory_balance", realm.balance(resource), count),
                    new Action("deposit", text("panel.deposit_item", new ItemStack(GameplayActions.resourceItem(resource)).getHoverName()), "minecraft:" + item,
                            count == 0 ? text("panel.missing_items") : lockText(Permission.MANAGE_ECONOMY),
                            Component.empty(), List.of(new Field(text("field.quantity"), Component.literal("1–64"), "1", 2)))));
        }
        return translatedSection(Page.RESOURCES, text("hint.resources"), rows);
    }

    private Section golems() {
        var rows = player.level().getEntitiesOfClass(IronGolem.class, player.getBoundingBox().inflate(14), IronGolem::isAlive)
                .stream().limit(20).map(golem -> translatedRow(golem.getUUID().toString(), WardenGolem.isWarden(golem)
                                ? Component.translatable(WardenGolem.NAME).append(" ").append(shortId(golem.getUUID()))
                                : text("panel.golem", shortId(golem.getUUID())),
                        GolemController.describeForClient(golem),
                        localizedAction("golem_repair", "action.request_repair", "iron_ingot", lockText(Permission.MANAGE_ANIMALS), Component.empty()),
                        localizedAction("register_animal", "action.register_golem", "iron_block", lockText(Permission.MANAGE_ANIMALS), RISK))).toList();
        return translatedSection(Page.GOLEMS, text("hint.golems"), rows,
                localizedAction("begin_link_forge", "action.select_forge_block", "smithing_table", ownerLockText(Permission.MANAGE_ANIMALS), Component.empty()));
    }

    private Section diplomacy(Page page) {
        var rows = new ArrayList<Row>();
        if (realm != null) for (var rival : session.kingdoms.all()) {
            if (realm.id().equals(rival.id())) continue;
            boolean war = session.kingdoms.atWar(realm.id(), rival.id());
            boolean ally = session.campaigns.allied(owner, rival.owner());
            boolean pending = session.campaigns.alliancePending(owner, rival.owner());
            var commands = new ArrayList<Action>();
            if (war) {
                commands.add(labelAction("peace", "conquest.offer_peace", "minecraft:paper", lockText(Permission.MANAGE_DIPLOMACY), text("panel.confirm")));
                commands.add(order("army_order", ArmyOrders.Mode.ATTACK, armyLock(view.selectedSoldier)));
                if (page == Page.WAR) {
                    commands.add(labelAction("siege_capital", "conquest.begin", "minecraft:golden_helmet",
                            ownerLockText(Permission.COMMAND_ARMY), text("conquest.confirm"),
                            localizedChoices("conquest.after_victory", Campaigns.Disposition.ANNEX.name(), List.of(
                                    new Choice(Campaigns.Disposition.ANNEX.name(), text("conquest.annex"), "", 0),
                                    new Choice(Campaigns.Disposition.BASE.name(), text("conquest.base"), "", 0)))));
                }
            } else {
                commands.add(labelAction("war", "conquest.declare_war", "minecraft:iron_sword",
                        lockText(Permission.MANAGE_DIPLOMACY), text("panel.confirm")));
                if (!ally) commands.add(labelAction("alliance_offer", "conquest.offer_alliance", "minecraft:paper",
                        lockText(Permission.MANAGE_DIPLOMACY), text("panel.confirm")));
                if (ally || pending) commands.add(labelAction("alliance_end", "conquest.end_alliance", "minecraft:shears",
                        lockText(Permission.MANAGE_DIPLOMACY), text("panel.confirm")));
            }
            var details = new ArrayList<Component>();
            if (war && page == Page.WAR) session.campaigns.seat(rival.owner(), player.level())
                    .ifPresent(at -> details.add(text("conquest.seat_at", at.pos().toShortString())));
            rows.add(new Row(rival.id(), Component.literal(rival.name()), text("conquest.relationship"),
                    text(war ? "conquest.war" : ally ? "conquest.allied" : pending ? "conquest.pending" : "conquest.peace"),
                    details, commands));
        }
        if (page == Page.DIPLOMACY) return new Section(page, text("conquest.relationship_hint"), rows, List.of());
        return new Section(page, text("conquest.war_hint"), rows, List.of(
                labelAction("capital_seat", "conquest.set_seat", "minecraft:bell", ownerLockText(Permission.MANAGE_TERRITORY), Component.empty()),
                labelAction("siege_undead", "conquest.undead", "minecraft:skeleton_skull", ownerLockText(Permission.COMMAND_ARMY), text("panel.confirm")),
                order("army_order", ArmyOrders.Mode.CAPTURE, view.selectedSoldier == null
                        ? armyLock(null) : "Select the whole company to occupy a legacy claim.")));
    }

    private Section defense() {
        var actions = new ArrayList<Action>();
        var rows = new ArrayList<Row>();
        var permission = lockText(Permission.MANAGE_GATES);
        var soldierLock = view.selectedSoldier == null ? text("defense.select_soldier") : permission;
        actions.add(labelAction("defense_new", "defense.add_wall", "minecraft:stone_bricks", permission, Component.empty()));
        actions.add(labelAction("defense_range", "defense.change_range", "minecraft:spyglass", permission, text("panel.confirm"),
                new Field(text("defense.range"), Component.literal("2–32"),
                        Integer.toString(session.defense.detectionRange(player)), 2)));
        actions.add(labelAction("defense_post", "defense.assign_post", "minecraft:shield", soldierLock, Component.empty(),
                localizedChoices("defense.post", PostKind.WALL.name(), Arrays.stream(PostKind.values()).filter(kind -> kind != PostKind.OUTER_PATROL)
                        .map(kind -> new Choice(kind.name(), text("defense.post." + key(kind)), "", 0)).toList())));
        actions.add(labelAction("defense_patrol", "defense.set_patrol", "minecraft:compass", soldierLock, Component.empty()));
        actions.add(labelAction("defense_clear_post", "defense.clear_post", "minecraft:shears", soldierLock, text("panel.confirm")));
        if (view.second != null && view.mode == Mode.DEFENSE_WALL) {
            actions.add(labelAction("defense_save", "defense.save_wall", "minecraft:stone_bricks", permission, text("panel.confirm"),
                    new Field(text("defense.wall_name"), Component.empty(), "", 48)));
        }
        if (view.second != null && view.mode == Mode.DEFENSE_PATROL) {
            actions.add(labelAction("defense_save_patrol", "defense.save_patrol", "minecraft:map", soldierLock, text("panel.confirm")));
        }
        for (var wall : session.defense.walls(player).stream().limit(120).toList()) {
            var lock = permission;
            rows.add(new Row(wall.id().toString(), wall.natural() ? text("defense.natural_wall") : Component.literal(wall.name()),
                    text("defense.wall_span", wall.first().toShortString(), wall.second().toShortString(), wall.height()),
                    wall.natural() ? text("defense.generated") : Component.empty(), List.of(), List.of(
                    labelAction("defense_edit", "defense.edit_wall", "minecraft:wooden_axe", lock, Component.empty()),
                    labelAction("defense_remove", "defense.remove_wall", "minecraft:shears", lock, text("panel.confirm")))));
        }
        return new Section(Page.DEFENSE, text("defense.hint", session.defense.detectionRange(player)), rows, actions);
    }

    private Section recruitment() {
        var entries = new ArrayList<Row>();
        int emeralds = GameplayActions.count(player, Items.EMERALD);
        for (Kind kind : Kind.values()) {
            var reason = !Settings.current().recruitment() ? text("recruitment.disabled")
                    : kind.military() && !Settings.current().army() ? text("recruitment.military_disabled")
                    : lockText(Permission.RECRUIT);
            int price = session.recruitment.price(kind);
            entries.add(new Row(kind.name(), kindName(kind), text("recruitment.price", price),
                    text(kind.military() ? "recruitment.military" : "recruitment.civilian"),
                    List.of(text("recruitment.arrival"), text("recruitment.equipment." + kind.key()),
                            text("recruitment.hired_health", kind.hp())),
                    List.of(labelAction("recruit_select", "recruitment.select_site", kind.icon(), reason, Component.empty()))));
        }
        if (view.recruitKind == null) {
            return new Section(Page.RECRUITMENT, text("recruitment.hint", emeralds), entries, List.of());
        }
        var kind = view.recruitKind;
        var actions = new ArrayList<Action>();
        var quote = view.trainCitizen
                ? session.recruitment.quoteExistingTraining(player,
                        player.level().getEntity(view.recruitCandidate) instanceof Villager citizen ? citizen : null,
                        kind)
                : session.recruitment.quote(player, kind, view.recruitQuantity, view.recruitCandidate);
        Component blocked = quote.ready() ? Component.empty() : message(quote.issue());
        Component summary = view.trainCitizen ? text("recruitment.price", quote.totalPrice())
                : text("recruitment.summary", quote.quantity(), quote.totalPrice(), quote.emeralds(), quote.available(), quote.room());
        List<Component> details = List.of(summary, text("recruitment.hired_health", kind.hp()),
                view.trainCitizen ? text("recruitment.training_time", quote.trainingTicks() / 20) : text("recruitment.arrival"));
        if (!view.trainCitizen) {
            if (view.recruitCandidate == null) actions.add(labelAction("recruit_quantity", "recruitment.set_quantity",
                    "minecraft:paper", Component.empty(), Component.empty(), new Field(text("recruitment.quantity"),
                            Component.literal("1–" + Settings.current().recruiting().batchLimit()),
                            Integer.toString(view.recruitQuantity), 1)));
            actions.add(labelAction("recruit_escrow", "recruitment.payment_slots", "minecraft:emerald", blocked, Component.empty()));
        }
        if (quote.ready() && !quote.affordable()) blocked = text("recruitment.insufficient_emerald");
        actions.add(labelAction("recruit_inventory", "recruitment.pay_inventory", "minecraft:emerald", blocked,
                text("recruitment.confirm_inventory", quote.totalPrice())));
        entries.addFirst(new Row("selected_recruitment", kindName(kind), text("recruitment.offer"), Component.empty(), details, List.of()));
        return new Section(Page.RECRUITMENT, text("recruitment.hint", emeralds), entries, actions);
    }

    private Section journal() {
        var rows = new ArrayList<Row>();
        int index = 0;
        for (Component event : ManagementService.journal(player)) {
            rows.add(translatedRow("activity-" + index++, text("panel.journal_action"), event));
        }
        if (owner != null) for (var event : session.territories.history(owner).stream().limit(95).toList()) {
            rows.add(row("audit-" + index++, title(event.operation()), event.detail()));
        }
        return translatedSection(Page.JOURNAL, text("hint.journal"), rows);
    }

    private Section settings() {
        return new Section(Page.SETTINGS, text("panel.settings_hint"), List.of(), List.of(
                labelAction("view_border", ManagementService.viewBorder(player) ? "panel.hide_bounds" : "panel.show_bounds",
                        "minecraft:map", Component.empty(), Component.empty())));
    }

    private Section context() {
        if (target instanceof Villager villager) {
            if (owns(villager)) return residentContext(villager);
            var row = villagerRow(villager);
            var actions = new ArrayList<>(row.actions());
            actions.addAll(AccessPages.targetActions(session, player, target));
            return section(Page.CONTEXT, "Inspect this resident, recruit or manage their work.",
                    List.of(new Row(row.id(), row.title(), row.subtitle(), row.status(), row.details(), actions)));
        }
        if (target instanceof ServerPlayer guest) {
            return new Section(Page.CONTEXT, text("panel.context_player"),
                    List.of(new Row(guest.getUUID().toString(), Component.literal(guest.getGameProfile().name()),
                            text("panel.visitor"), Component.empty(), List.of(), AccessPages.targetActions(session, player, guest))), List.of());
        }
        if (target instanceof Mob mob && !(mob instanceof Enemy)) {
            var actions = new ArrayList<>(AccessPages.targetActions(session, player, target));
            actions.add(action("register_animal", "Register creature", "lead", lock(Permission.MANAGE_ANIMALS), RISK));
            return new Section(Page.CONTEXT, text("panel.context_creature"),
                    List.of(new Row(mob.getUUID().toString(), mob.getType().getDescription(),
                            Component.literal(shortId(mob.getUUID())), Component.empty(), List.of(), actions)), List.of());
        }
        return section(Page.CONTEXT, "Right-click a resident or eligible creature to inspect it.", List.of());
    }

    private Section residentContext(Villager villager) {
        Career career = session.actions.career(villager);
        if (view.choosingCareer) {
            var choices = Arrays.stream(Career.values()).map(choice -> translatedRow(choice.name(), careerName(choice),
                    Component.empty(), localizedAction("resident_profession", "profession.assign", "iron_hoe",
                            careerLock(villager, choice), Component.empty()))).toList();
            return translatedSection(Page.CONTEXT, text("profession.list"), choices,
                    localizedAction("cancel_resident_profession", "ui.back", "arrow", Component.empty(), Component.empty()));
        }

        var actions = new ArrayList<Action>();
        actions.add(localizedAction("choose_resident_profession", career == null ? "profession.choose" : "profession.change",
                "iron_hoe", careerLock(villager, null), Component.empty()));
        var details = new ArrayList<Component>();
        if (career != null && session.actions.military(villager)) {
            actions.addAll(unitOrders(villager.getUUID()));
            if (session.actions.needsArmory(villager)) actions.add(localizedAction("begin_armory",
                    "action.discharge_at_an_armory_barrel", "barrel", lockText(Permission.TRAIN), RISK));
        } else if (career != null && (career.work() != null || career.vanilla() != null)) {
            actions.add(localizedAction("begin_resident_workplace", "profession.assign_workplace", "smithing_table",
                    careerLock(villager, career), Component.empty()));
            if (Wanderers.profession(villager) == null
                    && !villager.getBrain().hasMemoryValue(MemoryModuleType.JOB_SITE)) details.add(text("profession.no_workplace"));
        } else if (career == Career.BUILDER) {
            actions.add(localizedAction("resident_construction", "page.buildings", "bricks",
                    careerLock(villager, career), Component.empty()));
        }
        var row = new Row(villager.getUUID().toString(), career == null ? Component.empty()
                : text("profession.current", careerName(career)), Component.empty(), Component.empty(), details, actions);
        return translatedSection(Page.CONTEXT, Component.empty(), List.of(row));
    }

    private Component careerLock(Villager villager, Career choice) {
        String reason = session.actions.careerLock(player, owner, villager, choice);
        return reason.isEmpty() ? Component.empty() : text(reason);
    }

    private static Component careerName(Career career) {
        if (career.vanilla() != null) {
            return Component.translatable("entity.minecraft.villager." + career.vanilla().identifier().getPath());
        }
        return text("role." + career.getSerializedName());
    }

    private Component lockText(Permission permission) {
        if (realm == null) return text("panel.need_realm");
        return session.territories.mayRealm(player.getUUID(), owner, permission)
                ? Component.empty() : text("panel.need_permission");
    }

    private Component ownerLockText(Permission permission) {
        var lock = lockText(permission);
        return lock.getString().isEmpty() && !player.getUUID().equals(owner) ? text("panel.need_ruler") : lock;
    }

    private static Field kinds(List<Kind> kinds) {
        return localizedChoices("recruitment.unit", kinds.getFirst().name(), kinds.stream()
                .map(kind -> new Choice(kind.name(), kindName(kind), kind.icon(), 0)).toList());
    }

    private static Component kindName(Kind kind) { return text("recruitment.kind." + kind.key()); }
    private static String key(Enum<?> value) { return value.name().toLowerCase(Locale.ROOT); }

    private static Field localizedChoices(String key, String initial, List<Choice> choices) {
        return new Field(text(key), Component.empty(), initial, 64, choices);
    }

    private static Action labelAction(String id, String key, String icon, Component lock, Component confirm, Field... fields) {
        return new Action(id, text(key), icon, lock, confirm, List.of(fields));
    }

    private static Component message(String value) {
        return value.startsWith("kingdomsofmc.") ? Component.translatable(value) : Component.literal(value);
    }

    private boolean owns(Villager npc) {
        return owner != null && session.kingdoms.citizenOwner(npc.getUUID()).filter(owner::equals).isPresent();
    }

    private String lock(Permission permission) {
        if (realm == null) return "Join or found a kingdom first.";
        return session.territories.mayRealm(player.getUUID(), owner, permission) ? "" : "Requires active badge and " + title(permission) + " permission.";
    }

    private Component armyLockText(UUID soldier) {
        return message(armyLock(soldier));
    }

    private String armyLock(UUID soldier) {
        if (owner != null && ArmyOrders.canCommand(session, player.getUUID(), owner, soldier)) return "";
        return soldier == null ? "kingdomsofmc.panel.need_commander" : "kingdomsofmc.panel.unassigned_soldier";
    }

    private Field choicesOfRealms() {
        var values = session.kingdoms.all().stream().filter(rival -> !rival.owner().equals(owner)).limit(24)
                .map(rival -> choice(rival.owner().toString(), rival.name())).toList();
        return values.isEmpty() ? null : options("field.destination_realm", values.getFirst().id(), values);
    }

    private Field bases() {
        var values = territories.stream().filter(area -> area.bounds().dimension().equals(view.dimension)).limit(24)
                .map(area -> choice(area.id().toString(), area.name())).toList();
        return values.isEmpty() ? null : options("field.base", values.getFirst().id(), values);
    }

    private static Row row(String id, String label, String text) { return withActions(id, label, text); }
    private static Row withActions(String id, String label, String text, Action... actions) {
        return new Row(id, label, text, "", List.of(), List.of(actions));
    }
    private static Section section(Page page, String hint, List<Row> rows, Action... actions) {
        return new Section(page, hint, rows, List.of(actions));
    }
    private static Action action(String id, String label, String icon, String lock, Component confirmation, Field... fields) {
        return new Action(id, text("action." + keyLabel(label)), "minecraft:" + icon, message(lock), confirmation, List.of(fields));
    }

    private static Action localizedAction(String id, String label, String icon, Component lock, Component confirmation, Field... fields) {
        return labelAction(id, label, "minecraft:" + icon, lock, confirmation, fields);
    }

    private static Section translatedSection(Page page, Component hint, List<Row> rows, Action... actions) {
        return new Section(page, hint, rows, List.of(actions));
    }

    private static Row translatedRow(String id, Component label, Component description, Action... actions) {
        return new Row(id, label, description, Component.empty(), List.of(), List.of(actions));
    }

    private static Choice choice(String id, String label) { return new Choice(id, label, "", 0); }
    private static Choice localizedChoice(String id, Component label) { return new Choice(id, label, "", 0); }
    private static Field options(String label, String initial, List<Choice> choices) { return localizedChoices(label, initial, choices); }
    private static <T extends Enum<T>> Field enums(String label, T initial, T... values) {
        return options(label, initial.name(), Arrays.stream(values).map(value -> localizedChoice(value.name(), enumText(value))).toList());
    }

    private static Component enumText(Enum<?> value) {
        String prefix = switch (value) {
            case Rank ignored -> "rank.";
            case Permission ignored -> "permission.";
            case Role ignored -> "role.";
            case Wanderers.PastJob ignored -> "role.";
            case ArmyOrders.Mode ignored -> "order.";
            default -> "status.";
        };
        return text(prefix + key(value));
    }

    private static String keyLabel(String value) { return value.toLowerCase(Locale.ROOT).replace(' ', '_'); }
    private static String shortId(UUID id) { return id.toString().substring(0, 8); }
    private static String title(Object value) {
        String text = value.toString().toLowerCase(Locale.ROOT).replace('_', ' ');
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
