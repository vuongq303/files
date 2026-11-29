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
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.Territory;
import dev.kingdomsofmc.fabric.territory.TerritoryStatus;
import dev.kingdomsofmc.fabric.territory.gate.GateService;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Builds a bounded view and an explicit set of actions for the current server session. */
final class ManagementPages {
    private static final Field NAME = new Field("Kingdom name", "Name", "", 24);
    private static final Field SITE_NAME = new Field("Territory name", "Base or district", "", 48);
    private static final Field HEIGHT = options("Vertical protection", "full", List.of(
            choice("full", "Full build height"), choice("limited", "Between corner heights")));
    private static final Field COLORS = options("Kingdom color", "51a3f1", List.of(new Choice("51a3f1", "Azure", "", 0x51a3f1),
            new Choice("efac37", "Amber", "", 0xefac37), new Choice("4caf64", "Forest", "", 0x4caf64),
            new Choice("dc5d61", "Crimson", "", 0xdc5d61), new Choice("a885ea", "Violet", "", 0xa885ea),
            new Choice("e3e1d9", "Ivory", "", 0xe3e1d9)));
    private static final Field SYMBOL = options("Emblem", "shield", RealmStyle.ICONS.stream().sorted()
            .map(icon -> new Choice(icon, title(icon), "minecraft:" + switch (icon) {
                case "sword" -> "iron_sword"; case "tower" -> "stone_bricks"; case "tree" -> "oak_sapling";
                case "horse" -> "saddle"; case "crown" -> "golden_helmet"; case "star" -> "nether_star";
                case "sun" -> "sunflower"; case "moon" -> "clock"; default -> "shield";
            }, 0)).toList());
    private static final Field RANK = enums("Badge rank", Rank.COPPER, Rank.COPPER, Rank.SILVER, Rank.GOLD, Rank.EMERALD, Rank.DIAMOND);
    private static final Field AUTHORITY = enums("Permission", Permission.ENTER, Permission.values());
    private static final Field BOOLEAN = options("Enabled", "true", List.of(choice("true", "Enable"), choice("false", "Disable")));
    private static final Field ACCOUNT = new Field("Visitor UUID", "Player UUID", "", 36);
    private static final String RISK = "This action changes saved kingdom data. Confirm to proceed.";

    private final Session session;
    private final ServerPlayer player;
    private final View view;
    private final Realm realm;
    private final UUID owner;
    private final List<Territory> territories;
    private final Entity target;
    private final List<Villager> villagers;

    ManagementPages(Session session, ServerPlayer player, View view) {
        this.session = session;
        this.player = player;
        this.view = view;
        realm = session.territories.realmOf(player.getUUID()).flatMap(session.kingdoms::realm).orElse(null);
        owner = realm == null ? null : realm.owner();
        territories = owner == null ? List.of() : session.territories.list(owner).stream().limit(100).toList();
        target = view.target == null ? null : player.level().getEntity(view.target);
        villagers = player.level().getEntitiesOfClass(Villager.class, player.getBoundingBox().inflate(18), Villager::isAlive)
                .stream().sorted(Comparator.comparingDouble(player::distanceToSqr)).limit(48).toList();
    }

    Snapshot snapshot(long revision, Page initial) {
        List<Section> sections = List.of(overview(), founding(), territory(), map(), population(Page.POPULATION),
                population(Page.WANDERERS), population(Page.PROFESSIONS), military(), ranks(), gates(), buildings(),
                resources(), golems(), diplomacy(Page.DIPLOMACY), diplomacy(Page.WAR), journal(), settings(), context(), quick());
        var points = new ArrayList<MapPoint>();
        for (var area : territories) {
            var b = area.bounds();
            points.add(new MapPoint(area.id().toString(), area.name(), area.capital() ? "capital" : "territory",
                    b.dimension().toString(), b.minX(), b.minZ(), b.maxX(), b.maxZ(), session.territories.style(area.realmId()).color()));
        }
        for (var gate : session.gates.gates(player).stream().limit(60).toList()) {
            var point = gate.shape().center();
            points.add(new MapPoint(gate.id().toString(), gate.name(), "gate", gate.dimension().toString(),
                    point.getX(), point.getZ(), ManagementService.YELLOW));
        }
        if (view.first != null && view.second != null) {
            var b = view.bounds(false);
            points.add(new MapPoint("selection", "Selection", "selection", view.dimension.toString(), b.minX(), b.minZ(),
                    b.maxX(), b.maxZ(), view.selectionError.isEmpty() ? ManagementService.GREEN : ManagementService.RED));
        }
        var pos = player.blockPosition();
        points.add(new MapPoint("player", "You", "player", player.level().dimension().identifier().toString(),
                pos.getX(), pos.getZ(), 0xf6f3e8));
        return new Snapshot(view.token, revision, view.quick, initial, view.mode != Mode.NONE,
                realm == null ? "Independent" : realm.name(), session.territories.badge(player).map(b -> title(b.rank())).orElse("Visitor"),
                ManagementService.vietnamese(player) ? "vi_vn" : "en_us", sections, points);
    }

    private Section overview() {
        List<Row> rows = realm == null ? List.of(row("realm", "Independent", "Found a kingdom or ask a ruler for a badge."))
                : List.of(row("realm", realm.name(), realm.citizens().size() + " NPCs · " + territories.size() + " areas"));
        return section(Page.OVERVIEW, "Use the navigation to manage your kingdom.", rows,
                action("begin_found", "Found a kingdom", "golden_helmet", realm == null ? "" : "You already belong to a kingdom.", ""),
                action("disband", "Dissolve kingdom", "barrier", ownerLock(Permission.MANAGE_TERRITORY),
                        "Dissolve the kingdom and release all its claims and members?"));
    }

    private Section founding() {
        var actions = new ArrayList<Action>();
        actions.add(action("begin_found", "Choose two corners", "wooden_axe", realm == null ? "" : "Already in a kingdom.", ""));
        if (view.mode == Mode.FOUND && view.first != null && view.second != null) {
            actions.add(action("found", "Confirm kingdom", "golden_helmet", realm != null ? "Already in a kingdom." : "", RISK,
                    NAME, COLORS, SYMBOL, HEIGHT));
        }
        return new Section(Page.FOUNDING, "Left-click corner one, then right-click the diagonally opposite corner with the stick.",
                selectionRows(), actions);
    }

    private Section territory() {
        var rows = new ArrayList<Row>(selectionRows());
        var actions = new ArrayList<Action>();
        actions.add(action("begin_claim", "Add a territory", "map", lock(Permission.MANAGE_TERRITORY), ""));
        if (view.second != null && view.mode == Mode.CLAIM) actions.add(action("claim", "Confirm land", "filled_map", lock(Permission.MANAGE_TERRITORY), RISK, SITE_NAME, HEIGHT));
        if (view.second != null && view.mode == Mode.RESIZE) actions.add(action("resize", "Confirm change", "filled_map", lock(Permission.MANAGE_TERRITORY), RISK, HEIGHT));
        Field others = choicesOfRealms();
        for (var area : territories) {
            String reason = area.legacy() ? "Original chunk claim. This area retains legacy capture rules." : lock(Permission.MANAGE_TERRITORY);
            var buttons = new ArrayList<>(List.of(action("begin_resize", "Expand or shrink", "wooden_axe", reason, ""),
                    action("capital", "Designate capital", "gold_block", lock(Permission.MANAGE_TERRITORY), RISK),
                    action("status", "Border status", "shield", reason, RISK,
                            enums("Status", TerritoryStatus.PEACE, TerritoryStatus.PEACE, TerritoryStatus.ALERT, TerritoryStatus.BLOCKADE)),
                    action("abandon", "Abandon territory", "barrier", reason, "Release this territory and visitor access?")));
            if (others != null) buttons.add(action("transfer", "Offer transfer", "paper", reason, RISK, others));
            var b = area.bounds();
            rows.add(new Row(area.id().toString(), area.name(), b.dimension().toString(),
                    (area.capital() ? "Capital · " : "") + title(area.status()),
                    List.of(b.minX() + ", " + b.minZ() + " to " + b.maxX() + ", " + b.maxZ(),
                            b.width() + " × " + b.depth() + " blocks", b.minY() == null ? "All heights" : "Y " + b.minY() + "–" + b.maxY()), buttons));
        }
        if (owner != null) session.territories.transfers(owner).stream().filter(offer -> offer.nextRealm().equals(owner))
                .limit(20).forEach(offer -> rows.add(withActions(offer.id().toString(), "Incoming transfer", "From " + offer.fromRealm(),
                        action("accept_transfer", "Accept land", "filled_map", lock(Permission.MANAGE_TERRITORY), RISK))));
        return new Section(Page.TERRITORY, "Original chunk claims remain valid. Rectangles can be expanded, narrowed or transferred.", rows, actions);
    }

    private Section map() {
        return section(Page.MAP, "Pan and zoom. Rectangles show the exact X/Z extent and gates are marked separately.", List.of());
    }

    private List<Row> selectionRows() {
        if (view.first == null) return List.of();
        if (view.second == null) return List.of(row("selection", "Corner one", view.first.toShortString()));
        var b = view.bounds(false);
        return List.of(new Row("selection", "Selected area", view.dimension.toString(), view.selectionError.isEmpty() ? "Surveyed" : "Check selection",
                List.of("Corner 1: " + view.first.toShortString(), "Corner 2: " + view.second.toShortString(),
                        b.width() + " × " + b.depth() + " blocks · " + b.area() + " blocks²",
                        view.selectionError.isEmpty() ? "Ownership is validated again at confirmation." : view.selectionError), List.of()));
    }

    private Section population(Page page) {
        boolean wanderersOnly = page == Page.WANDERERS;
        boolean workOnly = page == Page.PROFESSIONS;
        var rows = new ArrayList<Row>();
        for (var villager : villagers) {
            boolean owns = owns(villager);
            boolean wanderer = Wanderers.isWanderer(villager);
            if (wanderersOnly && !wanderer || workOnly && !owns || page == Page.POPULATION && !owns) continue;
            rows.add(villagerRow(villager));
        }
        if (page == Page.POPULATION && realm != null) {
            realm.citizens().stream().filter(id -> villagers.stream().noneMatch(villager -> villager.getUUID().equals(id)))
                    .limit(76).forEach(id -> rows.add(row(id.toString(), "Citizen " + shortId(id), "Outside local management range")));
        }
        return section(page, switch (page) {
            case WANDERERS -> "Approach a free Wanderer with your stick. Pick one real payment method.";
            case PROFESSIONS -> "Assign existing jobs or select a physical workplace with the stick.";
            default -> "Residents, recruits and their current duties.";
        }, rows);
    }

    private Row villagerRow(Villager villager) {
        String id = villager.getUUID().toString();
        var profile = session.roster.find(villager.getUUID()).orElse(null);
        var wanderer = Wanderers.profile(villager);
        boolean own = owns(villager);
        boolean free = session.kingdoms.citizenOwner(villager.getUUID()).isEmpty();
        var details = new ArrayList<String>();
        details.add("Health " + Math.round(villager.getHealth()) + "/" + Math.round(villager.getMaxHealth()));
        if (profile != null) {
            details.add(title(profile.sex()) + " · " + title(profile.stage()) + " · XP " + profile.experience());
            if (profile.training() != null) details.add("Training: " + title(profile.training().role()) + " · " + profile.training().remainingTicks() + " ticks");
        }
        var personalBadge = session.territories.badge(villager);
        personalBadge.ifPresent(badge -> details.add(title(badge.rank()) + (badge.active() ? " badge" : " badge revoked")));
        if (wanderer != null) {
            details.add(title(Wanderers.sex(villager)) + " · Age " + wanderer.age() + " · Former job " + title(wanderer.pastJob()));
            details.add("Work " + wanderer.workSkill() + " · Combat " + wanderer.combatSkill());
        }
        var buttons = new ArrayList<Action>();
        boolean serving = profile != null && ArmyOrders.isSoldier(profile);
        if (own) {
            String civilianWork = serving ? "Return military equipment to an armory first." : lock(Permission.RECRUIT);
            buttons.add(action("profession", "Assign civilian job", "iron_hoe", civilianWork, "",
                    enums("Job", Role.CIVILIAN, Role.CIVILIAN, Role.FARMER, Role.BUILDER)));
            buttons.add(action("begin_workplace", "Designate workplace", "smithing_table", civilianWork, "",
                    enums("Job", Wanderers.PastJob.SMITH, Wanderers.PastJob.values())));
            buttons.add(action("train", "Train soldier", "iron_sword", villager.isBaby() ? "Only adults can train." : lock(Permission.TRAIN), RISK,
                    enums("Role", Role.GUARD, Role.GUARD, Role.INFANTRY, Role.ARCHER)));
            buttons.add(action("release", "Release citizen", "barrier", lock(Permission.MANAGE_MEMBERS), RISK));
            if (wanderer != null) {
                buttons.add(action("wanderer_follow", "Follow or stop", "lead", lock(Permission.RECRUIT), "", BOOLEAN));
                Field bases = bases();
                if (bases != null) buttons.add(action("wanderer_base", "Travel to a base", "map", lock(Permission.RECRUIT), "", bases));
            }
        } else if (free && wanderer != null) {
            for (var offer : Wanderers.Offer.values()) {
                String reason = session.wanderers.recruitmentIssue(player, villager, offer);
                var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(offer.payment()).getPath();
                buttons.add(action("wanderer_recruit:" + offer.name(), "Recruit for " + offer.amount() + " " + title(item), item,
                        reason == null || reason.isEmpty() ? lock(Permission.RECRUIT) : reason, RISK, enums("Payment", offer, offer)));
            }
        } else if (free || session.settlements.canRecruit(villager)) {
            buttons.add(action("recruit", "Recruit for one emerald", "emerald", lock(Permission.RECRUIT), RISK));
        }
        if (personalBadge.map(badge -> badge.rank() == Rank.RUBY).orElse(false)) {
            session.territories.realmOf(villager).flatMap(session.kingdoms::realm).filter(rival -> !rival.owner().equals(owner))
                    .ifPresent(rival -> details.add("Diplomacy: " + rival.name() + ". Open the diplomacy panel."));
        }
        if (own && profile != null && ArmyOrders.isSoldier(profile)) {
            buttons.add(action("select_soldier", "Select this soldier", "shield", armyLock(villager.getUUID()), ""));
            buttons.add(action("begin_armory", "Discharge at an armory barrel", "barrel", lock(Permission.TRAIN), RISK));
        }
        return new Row(id, (wanderer != null && free ? "Wanderer " : "Resident ") + shortId(villager.getUUID()),
                profile == null ? "Villager" : title(profile.role()), own ? "Citizen" : free ? "Independent" : "Foreign", details, buttons);
    }

    private Section military() {
        var rows = new ArrayList<Row>();
        if (realm != null) for (var villager : villagers) {
            if (owns(villager) && session.roster.find(villager.getUUID()).map(ArmyOrders::isSoldier).orElse(false)) rows.add(villagerRow(villager));
        }
        var orders = new ArrayList<Action>();
        orders.add(action("select_soldier", "Select entire company", "white_banner", armyLock(null), ""));
        orders.addAll(unitOrders());
        return new Section(Page.MILITARY, (view.selectedSoldier == null ? "Entire nearby company" : "Selected soldier " + shortId(view.selectedSoldier))
                + ". Attack a rival from the War panel. New soldiers train from a resident's card.", rows, orders);
    }

    private List<Action> unitOrders() {
        var list = new ArrayList<Action>();
        String reason = armyLock(view.selectedSoldier);
        for (var order : List.of(ArmyOrders.Mode.FOLLOW, ArmyOrders.Mode.HOLD, ArmyOrders.Mode.DEFEND, ArmyOrders.Mode.RETREAT, ArmyOrders.Mode.BARRACKS)) {
            list.add(order("army_order", order, reason));
        }
        for (var order : List.of(ArmyOrders.Mode.PATROL, ArmyOrders.Mode.GUARD_GATE, ArmyOrders.Mode.GUARD_KING, ArmyOrders.Mode.GUARD_GOLEM)) {
            list.add(order("begin_order", order, reason));
        }
        return list;
    }

    private Section quick() {
        return new Section(Page.QUICK, "Use a quick order for the current company or selected soldier.", List.of(), unitOrders());
    }

    private Action order(String key, ArmyOrders.Mode mode, String reason) {
        return action(key + ":" + mode.name(), title(mode), mode == ArmyOrders.Mode.FOLLOW ? "lead" : "shield", reason, "", enums("Order", mode, mode));
    }

    private Section ranks() {
        var rows = new ArrayList<Row>();
        if (owner == null) return section(Page.RANKS, "A ruler may issue or revoke membership badges.", rows);
        session.territories.badge(owner).ifPresent(badge -> rows.add(row(owner.toString(), "Ruler", "Ruby · Realm administration")));
        var unitChoices = villagers.stream().filter(this::owns)
                .filter(npc -> session.roster.find(npc.getUUID()).map(ArmyOrders::isSoldier).orElse(false))
                .limit(24).map(npc -> choice(npc.getUUID().toString(), "Soldier " + shortId(npc.getUUID()))).toList();
        Field unit = unitChoices.isEmpty() ? null : options("Soldier", unitChoices.getFirst().id(), unitChoices);
        for (var member : session.territories.members(owner).stream().limit(76).toList()) {
            String label = player.level().getEntity(member.holder()) instanceof ServerPlayer online
                    ? online.getGameProfile().name() : "Member " + shortId(member.holder());
            var actions = new ArrayList<>(List.of(
                            action("badge_rank", "Promote or demote", "gold_ingot", lock(Permission.MANAGE_BADGES), RISK, RANK),
                            action("badge_revoke", "Revoke badge", "barrier", lock(Permission.MANAGE_BADGES), RISK),
                            action("badge_reissue", "Reissue badge", "paper", lock(Permission.MANAGE_BADGES), RISK),
                            action("badge_grant", "Delegate permission", "writable_book", lock(Permission.MANAGE_MEMBERS), RISK, AUTHORITY),
                            action("badge_ungrant", "Remove permission", "book", lock(Permission.MANAGE_MEMBERS), RISK, AUTHORITY),
                            action("military_authority", "Military appointment", "iron_sword", lock(Permission.MANAGE_MEMBERS), RISK, BOOLEAN),
                            action("expel", "Expel member", "barrier", lock(Permission.MANAGE_MEMBERS), RISK)));
            if (unit != null) {
                String reason = !member.military() || !member.rank().isAtLeast(Rank.GOLD)
                        ? "Requires a military appointment at Gold or higher." : lock(Permission.MANAGE_BADGES);
                actions.add(action("badge_unit", "Assign a soldier", "shield", reason, RISK, unit));
                actions.add(action("badge_ununit", "Unassign soldier", "shears", reason, RISK, unit));
            }
            rows.add(new Row(member.holder().toString(), label, title(member.rank()), member.badge().active() ? "Active" : "Revoked",
                    List.of("Credential " + member.badge().id(), member.military() ? "Military appointment" : "Civilian appointment", trim(member.grants().toString())), actions));
        }
        for (var guest : session.server.getPlayerList().getPlayers().stream().limit(35).toList()) {
            if (!guest.getUUID().equals(player.getUUID()) && session.territories.realmOf(guest.getUUID()).isEmpty()) {
                rows.add(withActions(guest.getUUID().toString(), guest.getGameProfile().name(), "Independent player",
                        action("badge_appoint", "Issue badge", "paper", lock(Permission.MANAGE_MEMBERS), RISK, RANK)));
            }
        }
        for (var villager : villagers) {
            if (owns(villager) && session.territories.member(villager.getUUID()).isEmpty()) {
                rows.add(withActions(villager.getUUID().toString(), "Resident " + shortId(villager.getUUID()), "Automatic badge",
                        action("badge_appoint", "Set individual badge", "paper", lock(Permission.MANAGE_MEMBERS), RISK, RANK)));
            }
        }
        return section(Page.RANKS, "Badge rank and granted duties are separate. Manage only ranks below yours.", rows);
    }

    private Section gates() {
        var indexed = new LinkedHashMap<UUID, GateService.Gate>();
        session.gates.gates(player).stream().limit(70).forEach(gate -> indexed.put(gate.id(), gate));
        session.gates.nearby(player).ifPresent(gate -> indexed.putIfAbsent(gate.id(), gate));
        var rows = new ArrayList<Row>();
        for (var gate : indexed.values()) {
            boolean own = gate.realmId().equals(owner);
            String reason = own ? lock(Permission.MANAGE_GATES) : "This gate belongs to another kingdom.";
            var buttons = new ArrayList<Action>();
            var details = new ArrayList<>(List.of(gate.guards().size() + "/" + gate.requiredGuards() + " guards",
                    "Width " + gate.shape().width() + " · Height " + gate.shape().height()));
            if (own) {
                buttons.add(action("gate_open", "Open gate", "oak_fence_gate", reason, ""));
                buttons.add(action("gate_close", "Close gate", "oak_fence_gate", reason, ""));
                buttons.add(action("gate_lock", "Blockade", "iron_door", reason, RISK, BOOLEAN));
                buttons.add(action("gate_guard", "Assign selected soldier", "shield", view.selectedSoldier == null
                        ? "Select a soldier from the army panel first." : reason, ""));
                buttons.add(action("permit", "Issue visitor pass", "paper", lock(Permission.ISSUE_PERMITS), RISK, ACCOUNT,
                        new Field("Seconds", "1–604800", "300", 6), options("Access", "walk", List.of(choice("walk", "Entry only"),
                                choice("trade", "Trade"), choice("trade_stock", "Trade and containers"), choice("work", "Construction"))),
                        options("Zone", "gate_zone", List.of(choice("gate_zone", "Gate approach"), choice("territory", "Gate territory")))));
                if (!gate.natural()) buttons.add(action("gate_remove", "Unregister gate", "barrier", reason, RISK));
                if (!gate.guards().isEmpty()) buttons.add(action("gate_unassign", "Remove guard", "shears", reason, RISK,
                        options("Assigned guard", gate.guards().getFirst().toString(), gate.guards().stream().limit(16)
                                .map(guard -> choice(guard.toString(), "Guard " + shortId(guard))).toList())));
            } else {
                var rival = session.kingdoms.realm(gate.realmId()).orElse(null);
                String blocked = realm != null && rival != null && session.kingdoms.atWar(realm.id(), rival.id())
                        ? "" : "Declare war on the gate owner before laying siege.";
                buttons.add(action("gate_siege", "Capture gate", "iron_sword", blocked, RISK));
                var objective = session.gates.annexationObjective(player, gate.id());
                var progress = session.gates.annexationProgress(player, gate.id());
                objective.ifPresent(point -> details.add("Hold the inner gate at " + point.toShortString()));
                progress.ifPresent(hold -> details.add(hold.ready() ? "Ready to annex" : "Hold for " + hold.holdTicksRemaining() + " more ticks"));
                if (objective.isPresent()) {
                    buttons.add(action("gate_hold", "Hold inner gate", "shield", "", RISK));
                    buttons.add(action("gate_annex", "Annex territory", "golden_helmet",
                            progress.map(value -> value.ready() ? "" : "Hold the objective until the timer ends.")
                                    .orElse("Begin holding the objective first."), RISK));
                }
            }
            rows.add(new Row(gate.id().toString(), gate.name(), gate.shape().center().toShortString(), title(gate.state()), details, buttons));
        }
        if (owner != null) session.territories.permits(owner).stream().limit(50).forEach(permit -> {
            long seconds = Math.max(0, (permit.expiresAtMillis() - System.currentTimeMillis()) / 1_000);
            rows.add(withActions(permit.id().toString(), "Pass " + shortId(permit.holder()), seconds + "s · " + permit.permissions(),
                    action("revoke_permit", "Revoke visitor pass", "barrier", lock(Permission.ISSUE_PERMITS), RISK)));
        });
        var actions = new ArrayList<Action>();
        actions.add(action("begin_gate", "Select gate blocks", "oak_fence_gate", lock(Permission.MANAGE_GATES), ""));
        if (view.mode == Mode.GATE && view.second != null) actions.add(action("gate_register", "Register gate", "oak_fence_gate", lock(Permission.MANAGE_GATES), RISK, SITE_NAME));
        return new Section(Page.GATES, "Register a straight row of 3–11 aligned fence gates with clear headroom.", rows, actions);
    }

    private Section buildings() {
        String reason = ownerLock(Permission.BUILD);
        if (!Settings.current().work()) reason = "Building and farm jobs are disabled.";
        String active = session.work.buildStatus(player);
        return section(Page.BUILDINGS, "Select a build site by standing on your land. Existing construction policies apply.",
                List.of(row("building", "Construction", active.isEmpty() ? "No active project." : active)),
                action("build", "Start a building", "bricks", reason, RISK, options("Blueprint", "hut", List.of(choice("hut", "Hut"), choice("watchtower", "Watchtower")))),
                action("build_cancel", "Cancel project", "barrier", active.isEmpty() ? "No active project." : reason, RISK),
                action("field_mark", "Mark farm here", "wheat", reason, ""), action("field_clear", "Clear farm", "shears", reason, RISK));
    }

    private Section resources() {
        var rows = new ArrayList<Row>();
        if (realm != null) for (Resource resource : Resource.values()) {
            String item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(GameplayActions.resourceItem(resource)).getPath();
            int count = GameplayActions.count(player, GameplayActions.resourceItem(resource));
            rows.add(withActions(resource.name(), title(resource), realm.balance(resource) + " in store · " + count + " in inventory",
                    action("deposit", "Deposit " + title(item), item, count == 0 ? "You do not have the required items." : lock(Permission.MANAGE_ECONOMY), "",
                            new Field("Quantity", "1–64", "1", 2))));
        }
        return section(Page.RESOURCES, "Deposits take actual items from the player's inventory.", rows);
    }

    private Section golems() {
        var rows = player.level().getEntitiesOfClass(IronGolem.class, player.getBoundingBox().inflate(14), IronGolem::isAlive)
                .stream().limit(20).map(golem -> withActions(golem.getUUID().toString(), "Iron Golem " + shortId(golem.getUUID()), GolemController.inspect(golem),
                        action("golem_repair", "Request repair", "iron_ingot", lock(Permission.MANAGE_ANIMALS), ""),
                        action("register_animal", "Register golem", "iron_block", lock(Permission.MANAGE_ANIMALS), RISK))).toList();
        return section(Page.GOLEMS, "The smith needs iron, a linked golem and an owned forge.", rows,
                action("begin_link_forge", "Select forge block", "smithing_table", ownerLock(Permission.MANAGE_ANIMALS), ""));
    }

    private Section diplomacy(Page page) {
        var rows = new ArrayList<Row>();
        if (realm != null) for (var rival : session.kingdoms.all()) {
            if (realm.id().equals(rival.id())) continue;
            boolean war = session.kingdoms.atWar(realm.id(), rival.id());
            rows.add(new Row(rival.id(), rival.name(), "Relationship", war ? "At war" : "Peace", List.of(), List.of(
                    war ? action("peace", "Offer or accept peace", "paper", lock(Permission.MANAGE_DIPLOMACY), RISK)
                            : action("war", "Declare war", "iron_sword", lock(Permission.MANAGE_DIPLOMACY), RISK),
                    order("army_order", ArmyOrders.Mode.ATTACK, war ? armyLock(view.selectedSoldier) : "You are not at war."))));
        }
        if (page == Page.DIPLOMACY) return section(page, "Select a kingdom and review its current relationship.", rows);
        return section(page, "Capture a gate to gain a limited passage. Take an NPC kingdom from its throne.", rows,
                action("siege_keep", "Claim contested throne", "golden_helmet", ownerLock(Permission.COMMAND_ARMY), RISK),
                action("siege_undead", "Capture undead castle", "skeleton_skull", ownerLock(Permission.COMMAND_ARMY), RISK),
                order("army_order", ArmyOrders.Mode.CAPTURE, view.selectedSoldier == null
                        ? armyLock(null) : "Select the whole company to occupy a legacy claim."));
    }

    private Section journal() {
        var rows = new ArrayList<Row>();
        int index = 0;
        for (String event : ManagementService.journal(player)) rows.add(row("activity-" + index++, "Action", event));
        if (owner != null) for (var event : session.territories.history(owner).stream().limit(95).toList()) {
            rows.add(row("audit-" + index++, title(event.operation()), event.detail()));
        }
        return section(Page.JOURNAL, "Recent actions and kingdom permission changes.", rows);
    }

    private Section settings() {
        return section(Page.SETTINGS, "Display and language preferences for this player.", List.of(),
                action("view_border", ManagementService.viewBorder(player) ? "Hide persistent boundaries" : "Show persistent boundaries", "map", "", ""),
                action("language", "Choose language", "book", "", "", options("Language", ManagementService.vietnamese(player) ? "vi_vn" : "en_us",
                        List.of(choice("en_us", "English"), choice("vi_vn", "Tiếng Việt")))));
    }

    private Section context() {
        if (target instanceof Villager villager) return section(Page.CONTEXT, "Inspect this resident, recruit or manage their work.", List.of(villagerRow(villager)));
        if (target instanceof Mob mob && !(mob instanceof Enemy)) {
            return section(Page.CONTEXT, "Register an eligible non-hostile mob as a member's animal.",
                    List.of(withActions(mob.getUUID().toString(), mob.getType().getDescription().getString(), "Entity " + shortId(mob.getUUID()),
                            action("register_animal", "Register creature", "lead", lock(Permission.MANAGE_ANIMALS), RISK))));
        }
        return section(Page.CONTEXT, "Right-click a resident or eligible creature to inspect it.", List.of());
    }

    private boolean owns(Villager npc) {
        return owner != null && session.kingdoms.citizenOwner(npc.getUUID()).filter(owner::equals).isPresent();
    }

    private String lock(Permission permission) {
        if (realm == null) return "Join or found a kingdom first.";
        return session.territories.mayRealm(player.getUUID(), owner, permission) ? "" : "Requires active badge and " + title(permission) + " permission.";
    }

    private String armyLock(UUID soldier) {
        if (owner != null && ArmyOrders.canCommand(session, player.getUUID(), owner, soldier)) return "";
        return soldier == null ? "Company orders require delegated Diamond authority or Ruby." : "This soldier has not been assigned to you.";
    }

    private String ownerLock(Permission permission) {
        String basic = lock(permission);
        return basic.isEmpty() && !player.getUUID().equals(owner) ? "This action requires the ruler." : basic;
    }

    private Field choicesOfRealms() {
        var values = session.kingdoms.all().stream().filter(rival -> !rival.owner().equals(owner)).limit(24)
                .map(rival -> choice(rival.owner().toString(), rival.name())).toList();
        return values.isEmpty() ? null : options("Destination realm", values.getFirst().id(), values);
    }

    private Field bases() {
        var values = territories.stream().filter(area -> area.bounds().dimension().equals(view.dimension)).limit(24)
                .map(area -> choice(area.id().toString(), area.name())).toList();
        return values.isEmpty() ? null : options("Base", values.getFirst().id(), values);
    }

    private static Row row(String id, String label, String text) { return withActions(id, label, text); }
    private static Row withActions(String id, String label, String text, Action... actions) {
        return new Row(id, label, text, "", List.of(), List.of(actions));
    }
    private static Section section(Page page, String hint, List<Row> rows, Action... actions) {
        return new Section(page, hint, rows, List.of(actions));
    }
    private static Action action(String id, String label, String icon, String lock, String confirmation, Field... fields) {
        return new Action(id, label, "minecraft:" + icon, lock, confirmation, List.of(fields));
    }
    private static Choice choice(String id, String label) { return new Choice(id, label, "", 0); }
    private static Field options(String label, String initial, List<Choice> choices) { return new Field(label, "", initial, 64, choices); }
    private static <T extends Enum<T>> Field enums(String label, T initial, T... values) {
        return options(label, initial.name(), Arrays.stream(values).map(value -> choice(value.name(), title(value))).toList());
    }
    private static String trim(String text) { return text.substring(0, Math.min(360, text.length())); }
    private static String shortId(UUID id) { return id.toString().substring(0, 8); }
    private static String title(Object value) {
        String text = value.toString().toLowerCase(Locale.ROOT).replace('_', ' ');
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
