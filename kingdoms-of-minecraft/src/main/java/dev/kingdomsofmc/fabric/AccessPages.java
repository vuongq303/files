package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Action;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Choice;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Field;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Request;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Row;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Section;
import dev.kingdomsofmc.fabric.territory.AccessGrant;
import dev.kingdomsofmc.fabric.territory.AccessProposal;
import dev.kingdomsofmc.fabric.territory.TerritoryService.AuditEvent;
import dev.kingdomsofmc.fabric.territory.VisitorPermit;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.npc.villager.Villager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;

final class AccessPages {
    private static final int PAGE_ROWS = 36;
    private static final Component EMPTY = Component.empty();
    private static final String REALM_SCOPE = "realm";

    private AccessPages() {}

    static Section section(Session session, ServerPlayer player, int pageIndex) {
        var realm = session.territories.realmOf(player.getUUID()).orElse(null);
        if (realm == null) return new Section(Page.ACCESS, label("need_realm"), List.of(), List.of());
        UUID actor = player.getUUID();
        var rows = new ArrayList<Supplier<Row>>();
        for (var grant : session.territories.accessGrants(realm)) {
            rows.add(() -> grantRow(session, actor, grant));
        }
        for (var permit : session.territories.permits(realm)) {
            rows.add(() -> legacyRow(session, actor, permit));
        }
        for (var proposal : session.territories.accessProposals(realm)) {
            rows.add(() -> proposalRow(session, actor, proposal));
        }
        boolean mayPropose = session.territories.canProposeAccess(actor, realm);
        if (mayPropose) {
            for (var online : session.server.getPlayerList().getPlayers()) {
                if (available(session, player, realm, online)) rows.add(() -> targetRow(session, player, online));
            }
            var villagers = player.level().getEntitiesOfClass(Villager.class, player.getBoundingBox().inflate(24),
                    entity -> available(session, player, realm, entity));
            villagers.stream().sorted(Comparator.comparingDouble(player::distanceToSqr)).limit(48)
                    .forEach(entity -> rows.add(() -> targetRow(session, player, entity)));
            for (var nation : session.kingdoms.all()) {
                UUID foreign = nation.owner();
                if (realm.equals(foreign) || session.territories.atWar(realm, foreign)) continue;
                int size = session.territories.militaryAccessTargets(foreign).size();
                if (size > 0) rows.add(() -> row(foreign, label("army", nation.name(), size), EMPTY, EMPTY,
                        List.of(), issueActions(session, actor, realm, true)));
            }
        }
        for (var event : session.territories.accessHistory(realm)) rows.add(() -> historyRow(event));

        int index = Math.clamp(pageIndex, 0, Math.max(0, (rows.size() - 1) / PAGE_ROWS));
        int first = index * PAGE_ROWS;
        List<Row> visible = rows.subList(first, Math.min(first + PAGE_ROWS, rows.size())).stream().map(Supplier::get).toList();
        var actions = new ArrayList<Action>();
        if (index > 0) actions.add(pageAction("access_prev", "previous", index - 1));
        if (first + PAGE_ROWS < rows.size()) actions.add(pageAction("access_next", "next", index + 1));
        return new Section(Page.ACCESS, label("hint"), visible, actions);
    }

    static List<Action> targetActions(Session session, ServerPlayer player, Entity target) {
        var realm = session.territories.realmOf(player.getUUID()).orElse(null);
        return realm != null && available(session, player, realm, target) && session.territories.canProposeAccess(player.getUUID(), realm)
                ? issueActions(session, player.getUUID(), realm, false) : List.of();
    }

    static Page apply(Session session, ServerPlayer player, Request request) {
        UUID actor = player.getUUID();
        UUID realm = session.territories.realmOf(actor).orElseThrow(() -> new IllegalStateException("Join or found a kingdom first."));
        UUID subject = UUID.fromString(request.subject());
        var access = session.territories;
        String action = request.action().split(":", 2)[0];
        switch (action) {
            case "access_approve" -> access.approveAccess(actor, subject);
            case "access_reject" -> access.rejectAccess(actor, subject);
            case "access_revoke" -> access.revokeAccess(actor, subject);
            case "access_revoke_legacy" -> access.revokePermit(actor, subject);
            case "access_grant", "access_propose", "access_army_grant", "access_army_propose" -> {
                int duration = Integer.parseInt(request.arguments().get(0));
                String selected = request.arguments().get(1);
                UUID scope = REALM_SCOPE.equals(selected) ? null : UUID.fromString(selected);
                List<UUID> targets;
                if (action.startsWith("access_army_")) {
                    if (subject.equals(realm) || access.atWar(realm, subject)) {
                        throw new IllegalStateException("kingdomsofmc.access.forbidden");
                    }
                    targets = access.militaryAccessTargets(subject);
                } else {
                    Entity target = session.server.getPlayerList().getPlayer(subject);
                    if (target == null) target = player.level().getEntity(subject);
                    if (!available(session, player, realm, target)) throw new IllegalStateException("The selected visitor is unavailable.");
                    targets = List.of(subject);
                }
                if (action.endsWith("_propose")) {
                    access.proposeAccess(actor, realm, scope, targets, duration);
                } else {
                    access.grantAccess(actor, realm, scope, targets, duration);
                }
            }
            default -> throw new IllegalArgumentException("Unknown access-management action.");
        }
        return Page.ACCESS;
    }

    private static Row grantRow(Session session, UUID actor, AccessGrant grant) {
        var permission = session.territories.canIssueAccess(actor, grant.realmId(), grant.territoryId(), grant.permanent());
        return row(grant.id(), visitor(session, grant.holder()), scope(session, grant.territoryId()),
                grant.permanent() ? label("permanent") : until(grant.expiresAtMillis()), List.of(label("issuer", visitor(session, grant.issuer()))),
                List.of(action("access_revoke", "revoke", "barrier", permission, true)));
    }

    private static Row legacyRow(Session session, UUID actor, VisitorPermit permit) {
        var permission = session.territories.canIssueAccess(actor, permit.realmId(), permit.territoryId(), false);
        return row(permit.id(), visitor(session, permit.holder()), scope(session, permit.territoryId()),
                until(permit.expiresAtMillis()), List.of(label("legacy"), label("issuer", visitor(session, permit.issuer()))),
                List.of(action("access_revoke_legacy", "revoke", "barrier", permission, true)));
    }

    private static Row proposalRow(Session session, UUID actor, AccessProposal proposal) {
        boolean manages = session.territories.canIssueAccess(actor, proposal.realmId(), proposal.territoryId(), proposal.permanent());
        Component visitor = proposal.holders().size() == 1 ? visitor(session, proposal.holders().getFirst())
                : label("army_count", proposal.holders().size());
        return row(proposal.id(), visitor, scope(session, proposal.territoryId()), label("pending"),
                List.of(label("issuer", visitor(session, proposal.proposer())), proposal.permanent()
                        ? label("permanent") : label("seconds", proposal.durationSeconds())),
                List.of(action("access_approve", "approve", "lime_dye", manages, true),
                        action("access_reject", "reject", "red_dye", manages || actor.equals(proposal.proposer()), true)));
    }

    private static Row historyRow(AuditEvent event) {
        String key = event.operation().replace(' ', '_');
        return new Row("history-" + event.time() + '-' + Integer.toUnsignedString(event.hashCode()),
                label("history." + key), literal(event.detail()), EMPTY, List.of(), List.of());
    }

    private static Row targetRow(Session session, ServerPlayer player, Entity actor) {
        Component name = actor instanceof ServerPlayer online ? literal(online.getGameProfile().name()) : visitor(session, actor.getUUID());
        return row(actor.getUUID(), name, EMPTY, label("candidate"), List.of(), targetActions(session, player, actor));
    }

    private static boolean available(Session session, ServerPlayer player, UUID realm, Entity target) {
        if (target == null || target == player || !target.isAlive() || target.isSpectator()) return false;
        if (!(target instanceof ServerPlayer) && (!(target instanceof Villager || target instanceof IronGolem)
                || target.level() != player.level() || player.distanceToSqr(target) > 24 * 24)) return false;
        return switch (session.territories.access(realm, target, null)) {
            case MEMBER, ENEMY -> false;
            case APPROVED, TEMPORARY, UNAUTHORIZED -> true;
        };
    }

    private static List<Action> issueActions(Session session, UUID actor, UUID realm, boolean army) {
        var result = new ArrayList<Action>(3);
        String prefix = army ? "access_army_" : "access_";
        var tempScopes = scopes(session, realm, site -> session.territories.canIssueAccess(actor, realm, site, false));
        var permanentScopes = scopes(session, realm, site -> session.territories.canIssueAccess(actor, realm, site, true));
        if (!tempScopes.isEmpty()) result.add(action(prefix + "grant:temporary", "grant_temporary", "clock", true, true,
                duration(false), choices("scope", tempScopes)));
        if (!permanentScopes.isEmpty()) result.add(action(prefix + "grant:permanent", "grant_permanent", "emerald", true, true,
                new Field(label("duration"), EMPTY, "0", 1, List.of(choice("0", label("permanent")))),
                choices("scope", permanentScopes)));
        result.add(action(prefix + "propose", "propose", "paper", true, false,
                duration(true), choices("scope", scopes(session, realm, site -> true))));
        return result;
    }

    private static List<Choice> scopes(Session session, UUID realm, Predicate<UUID> allowed) {
        var choices = new ArrayList<Choice>();
        if (allowed.test(null)) choices.add(choice(REALM_SCOPE, label("realm")));
        session.territories.list(realm).stream().filter(site -> allowed.test(site.id())).limit(24 - choices.size())
                .map(site -> choice(site.id().toString(), literal(site.name()))).forEach(choices::add);
        return List.copyOf(choices);
    }

    private static Field duration(boolean withPermanent) {
        var choices = new ArrayList<Choice>();
        for (int seconds : new int[] {300, 900, 3600, 86400, AccessProposal.MAX_DURATION_SECONDS}) {
            choices.add(choice(Integer.toString(seconds), label("seconds", seconds)));
        }
        if (withPermanent) choices.add(choice("0", label("permanent")));
        return choices("duration", choices);
    }

    private static Field choices(String key, List<Choice> choices) {
        return new Field(label(key), EMPTY, choices.getFirst().id(), 64, choices);
    }

    private static Choice choice(String value, Component text) { return new Choice(value, text, "", 0); }

    private static Action pageAction(String id, String key, int index) {
        var selection = choice(Integer.toString(index), label(key));
        return action(id, key, "arrow", true, false, choices("page", List.of(selection)));
    }

    private static Action action(String id, String key, String item, boolean allowed, boolean confirm, Field... fields) {
        return new Action(id, label(key), "minecraft:" + item, allowed ? EMPTY : label("forbidden"),
                confirm ? label("confirm") : EMPTY, List.of(fields));
    }

    private static Row row(UUID id, Component title, Component scope, Component status, List<Component> details, List<Action> actions) {
        return new Row(id.toString(), title, scope, status, details, actions);
    }

    private static Component scope(Session session, UUID id) {
        return id == null ? label("realm") : session.territories.territory(id).map(site -> literal(site.name()))
                .orElseGet(() -> label("unknown_area"));
    }

    private static Component visitor(Session session, UUID id) {
        var online = session.server.getPlayerList().getPlayer(id);
        return online == null ? label("visitor", id.toString().substring(0, 8)) : literal(online.getGameProfile().name());
    }

    private static Component until(long time) { return label("seconds", Math.max(0, (time - System.currentTimeMillis() + 999) / 1_000)); }
    private static Component literal(String value) { return Component.literal(value); }
    private static Component label(String key, Object... args) { return Component.translatable("kingdomsofmc.access." + key, args); }
}
