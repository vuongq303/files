package dev.kingdomsofmc.fabric;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.castle.Castles;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Action;
import dev.kingdomsofmc.fabric.recruitment.RecruitmentService.Kind;
import dev.kingdomsofmc.fabric.territory.defense.BorderDefense.PostKind;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Feedback;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Request;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Section;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Snapshot;
import dev.kingdomsofmc.fabric.medieval.golem.GolemController;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.TerritoryStatus;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Management and selection state is bound to one authenticated player and one dimension. */
final class ManagementService {
    static final int VIEW_TICKS = 6_000;
    static final int MAX_PARTICLES = 48;
    static final int YELLOW = 0xfac643;
    static final int GREEN = 0x52df70;
    static final int RED = 0xf15656;
    static final int BLUE = 0x51a3f1;

    enum Mode { NONE, FOUND, CLAIM, RESIZE, GATE, ORDER, LINK_FORGE, WORKPLACE, HOME, ARMORY,
        DEFENSE_WALL, DEFENSE_POST, DEFENSE_PATROL, CAPITAL_SEAT, BLUEPRINT_SITE }

    record ActionKey(String action, String subject) { }

    private record FoundingSurvey(Identifier dimension, BlockPos first, BlockPos second) {
        private static final Codec<FoundingSurvey> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Identifier.CODEC.fieldOf("dimension").forGetter(FoundingSurvey::dimension),
                BlockPos.CODEC.fieldOf("first").forGetter(FoundingSurvey::first),
                BlockPos.CODEC.fieldOf("second").forGetter(FoundingSurvey::second)
        ).apply(instance, FoundingSurvey::new));
    }

    static final class View {
        final UUID token = UUID.randomUUID();
        final Identifier dimension;
        long revision;
        long expiry;
        long lastAttempt = Long.MIN_VALUE;
        int sequence;
        UUID target;
        UUID selectedSoldier;
        UUID selectedTerritory;
        Mode mode = Mode.NONE;
        ArmyOrders.Mode order;
        Wanderers.PastJob job;
        Wanderers.Career careerWorkplace;
        boolean choosingCareer;
        UUID worker;
        Kind recruitKind;
        UUID recruitCandidate;
        int recruitQuantity = 1;
        boolean trainCitizen;
        PostKind post;
        int accessPage;
        final BlueprintMenu.Selection building = new BlueprintMenu.Selection();
        BlockPos first;
        BlockPos second;
        String selectionError = "";
        String terrainStatus;
        int terrainPercentage = -1;
        boolean foundingOpen;
        boolean quick;
        boolean closedForWorld;
        Map<ActionKey, Action> offered = Map.of();

        View(ServerPlayer player, long expiry) {
            dimension = player.level().dimension().identifier();
            this.expiry = expiry;
        }

        TerritoryBounds bounds(boolean height) {
            if (first == null || second == null) throw new IllegalStateException("Select both corner blocks first.");
            return TerritoryBounds.between(dimension, first, second, height);
        }

        boolean surveyedFounding() {
            return mode == Mode.FOUND && first != null && second != null;
        }
    }

    private static final net.fabricmc.fabric.api.attachment.v1.AttachmentType<Boolean> VIEW_BORDER =
            AttachmentRegistry.create(id("view_territory"), builder -> builder.persistent(Codec.BOOL).copyOnDeath());
    private static final net.fabricmc.fabric.api.attachment.v1.AttachmentType<List<Component>> JOURNAL =
            AttachmentRegistry.create(id("management_journal"), builder -> builder.persistent(ComponentSerialization.CODEC.listOf(0, 32)).copyOnDeath());
    private static final net.fabricmc.fabric.api.attachment.v1.AttachmentType<FoundingSurvey> FOUNDING_SURVEY =
            AttachmentRegistry.create(id("founding_survey"), builder -> builder.persistent(FoundingSurvey.CODEC).copyOnDeath());

    private final Session session;
    private final Map<UUID, View> views = new HashMap<>();

    ManagementService(Session session) {
        this.session = session;
    }

    static void initialize() {
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE, (request, context) -> {
            var session = KingdomsMod.active(context.server());
            if (session != null) session.management.request(context.player(), request);
        });
    }

    void disconnect(UUID player) { views.remove(player); }

    void open(ServerPlayer player, Entity target, boolean quick) {
        if (!CommandStick.held(player) || !player.isAlive() || player.isSpectator()) return;
        if (!ServerPlayNetworking.canSend(player, Snapshot.TYPE)) {
            player.sendSystemMessage(ManagementPayloads.text("panel.client_required"), true);
            return;
        }
        var view = openView(player, target, quick);
        update(player, view, view.mode == Mode.BLUEPRINT_SITE ? Page.BUILDINGS
                : quick ? Page.QUICK : target == null ? overviewPage(player, view) : contextual(player, target));
    }

    View openView(ServerPlayer player, Entity target, boolean quick) {
        var view = current(player);
        if (view == null || view.mode == Mode.NONE || view.mode == Mode.FOUND) {
            UUID selected = view == null ? null : view.selectedSoldier;
            view = new View(player, session.time() + VIEW_TICKS);
            view.selectedSoldier = selected;
            views.put(player.getUUID(), view);
            FoundingSurvey survey = player.getAttached(FOUNDING_SURVEY);
            if (survey != null && view.dimension.equals(survey.dimension())
                    && session.territories.realmOf(player.getUUID()).isEmpty()) {
                view.mode = Mode.FOUND;
                view.first = survey.first();
                view.second = survey.second();
                view.selectionError = validate(player, view);
            }
        }
        view.quick = quick;
        view.target = target == null ? null : target.getUUID();
        view.closedForWorld = false;
        view.foundingOpen = !quick && target == null && view.surveyedFounding();
        return view;
    }

    Page overviewPage(ServerPlayer player, View view) {
        return !view.quick && view.target == null && (view.mode == Mode.FOUND || view.mode == Mode.NONE)
                && session.territories.realmOf(player.getUUID()).isEmpty()
                ? Page.FOUNDING : Page.OVERVIEW;
    }

    void interact(ServerPlayer player, Entity target, boolean quick) {
        var view = current(player);
        if (view != null && view.mode == Mode.ORDER && view.closedForWorld && !quick) {
            if (!target.isAlive() || player.distanceToSqr(target) > 64 || !player.hasLineOfSight(target)) return;
            try {
                issue(player, view, view.order, target.blockPosition(), target, null);
                note(player, "kingdomsofmc.panel.order_issued");
                reset(view);
                update(player, view, Page.MILITARY);
            } catch (IllegalArgumentException | IllegalStateException failure) {
                player.sendSystemMessage(displayMessage(safe(failure.getMessage())), true);
            }
            return;
        }
        open(player, target, quick);
    }

    boolean block(ServerPlayer player, BlockPos pos, boolean first) {
        var view = current(player);
        if (view == null || view.mode == Mode.NONE) return false;
        if (view.mode == Mode.FOUND && !view.closedForWorld) return false;
        if (!validClick(player, pos)) return true;
        if (view.mode == Mode.BLUEPRINT_SITE) {
            if (!first && BlueprintMenu.pick(session, player, view, pos.above())) {
                view.closedForWorld = false;
                update(player, view, Page.BUILDINGS);
            }
            return true;
        }
        if (view.mode == Mode.HOME || view.mode == Mode.DEFENSE_POST || view.mode == Mode.CAPITAL_SEAT) {
            if (!first) {
                try {
                    var page = finishPointSelection(player, view, pos);
                    update(player, view, page);
                } catch (IllegalArgumentException | IllegalStateException failure) {
                    player.sendSystemMessage(displayMessage(safe(failure.getMessage())), true);
                }
            }
            return true;
        }
        if (view.mode == Mode.ORDER || view.mode == Mode.LINK_FORGE || view.mode == Mode.WORKPLACE || view.mode == Mode.ARMORY) {
            if (first) return true;
            try {
                if (view.mode == Mode.ARMORY) {
                    session.actions.demobilize(player, villager(player, view.worker.toString(), false), pos);
                    note(player, "kingdomsofmc.panel.returned_kit");
                    reset(view);
                    update(player, view, Page.MILITARY);
                    return true;
                }
                if (view.mode == Mode.WORKPLACE) {
                    if ((view.job == Wanderers.PastJob.PORTER || view.careerWorkplace == Wanderers.Career.PORTER) && view.first == null) {
                        view.first = pos.immutable();
                        player.sendSystemMessage(ManagementPayloads.text("panel.select_receiving_barrel"), true);
                        return true;
                    }
                    session.actions.require(player, Permission.RECRUIT);
                    var worker = villager(player, view.worker.toString(), false);
                    session.actions.requireCivilianWork(worker);
                    var station = GlobalPos.of(player.level().dimension(), view.first == null ? pos : view.first);
                    var destination = view.first == null ? null : GlobalPos.of(player.level().dimension(), pos);
                    boolean residentContext = view.careerWorkplace != null;
                    if (residentContext) {
                        session.wanderers.chooseCareerSite(player, worker, view.careerWorkplace, station, destination);
                        note(player, ManagementPayloads.text("profession.assign_workplace"));
                    } else {
                        session.wanderers.assignProfession(player, worker, view.job, station, destination);
                        note(player, ManagementPayloads.text("panel.assigned_work",
                                ManagementPayloads.text("recruitment.kind." + view.job.getSerializedName()), station.pos().toShortString()));
                    }
                    reset(view);
                    update(player, view, residentContext ? Page.CONTEXT : Page.PROFESSIONS);
                    return true;
                } else if (view.mode == Mode.LINK_FORGE) {
                    session.actions.requireOwner(player, Permission.MANAGE_ANIMALS);
                    MedievalCommands.link(session, player.createCommandSourceStack().withSuppressedOutput(), pos);
                    note(player, "kingdomsofmc.panel.linked_forge");
                } else {
                    issue(player, view, view.order, pos, null, null);
                    note(player, "kingdomsofmc.panel.order_issued");
                }
                Page page = view.mode == Mode.LINK_FORGE ? Page.GOLEMS : Page.MILITARY;
                reset(view);
                update(player, view, page);
            } catch (IllegalArgumentException | IllegalStateException failure) {
                player.sendSystemMessage(displayMessage(safe(failure.getMessage())), true);
            }
            return true;
        }
        if (first) {
            view.first = pos.immutable();
            view.second = null;
            view.selectionError = "";
            view.expiry = session.time() + VIEW_TICKS;
            player.sendSystemMessage(ManagementPayloads.text("panel.first_corner", pos.toShortString()), true);
        } else if (view.first != null) {
            view.second = pos.immutable();
            view.selectionError = validate(player, view);
            if (view.surveyedFounding()) {
                player.setAttached(FOUNDING_SURVEY, new FoundingSurvey(view.dimension, view.first, view.second));
                if (view.selectionError.isEmpty()) {
                    try {
                        session.foundingTerrain.start(session, player, view.first, view.second);
                    } catch (IllegalArgumentException | IllegalStateException error) {
                        view.selectionError = safe(error.getMessage());
                    }
                }
                view.closedForWorld = false;
                view.foundingOpen = false;
                boolean accepted = view.selectionError.isEmpty();
                Component message = accepted ? terrainProgressText(0) : displayMessage(view.selectionError);
                send(player, new Feedback(view.token, 0, accepted, message, false, false));
                return true;
            }
            view.closedForWorld = false;
            update(player, view, switch (view.mode) {
                case FOUND -> Page.FOUNDING;
                case GATE -> Page.GATES;
                case DEFENSE_WALL, DEFENSE_PATROL -> Page.DEFENSE;
                default -> Page.TERRITORY;
            });
        } else {
            player.sendSystemMessage(ManagementPayloads.text("panel.need_first_corner"), true);
        }
        return true;
    }

    private Page finishPointSelection(ServerPlayer player, View view, BlockPos point) {
        if (view.mode == Mode.HOME) {
            var resident = villager(player, view.worker.toString(), false);
            session.settlements.designateHome(player, resident, point);
            note(player, ManagementPayloads.text("panel.assigned_home", point.toShortString()));
            var page = resident.getUUID().equals(view.target) ? Page.CONTEXT : Page.POPULATION;
            reset(view);
            return page;
        }
        if (view.mode == Mode.CAPITAL_SEAT) {
            session.campaigns.registerSeat(player, point);
            reset(view);
            return Page.WAR;
        }
        session.defense.assignPost(player, selectedGuard(player, view), view.post, standPoint(player, point), List.of());
        reset(view);
        return Page.DEFENSE;
    }

    private static BlockPos standPoint(ServerPlayer player, BlockPos clicked) {
        var level = player.level();
        return level.getBlockState(clicked).getCollisionShape(level, clicked).isEmpty() ? clicked : clicked.above();
    }

    private Villager selectedGuard(ServerPlayer player, View view) {
        if (view.selectedSoldier == null) throw new IllegalStateException("Select an assigned soldier in the Army panel.");
        return villager(player, view.selectedSoldier.toString(), false);
    }

    private String validate(ServerPlayer player, View view) {
        if (view.mode == Mode.GATE || view.mode == Mode.DEFENSE_WALL || view.mode == Mode.DEFENSE_PATROL) return "";
        UUID realm = session.territories.realmOf(player.getUUID()).orElse(null);
        try {
            if (view.mode == Mode.RESIZE) {
                var bounds = view.bounds(false);
                defendCastleClaims(player, bounds);
                session.territories.validateResize(player.level(), player.getUUID(), view.selectedTerritory, bounds);
            } else {
                var bounds = view.mode == Mode.FOUND ? checkedBounds(player, view, "full") : view.bounds(false);
                if (view.mode == Mode.FOUND && (realm != null || session.territories.member(player.getUUID()).isPresent())) {
                    return "kingdomsofmc.panel.existing_realm";
                }
                defendCastleClaims(player, bounds);
                session.territories.validate(player.level(), realm, bounds);
            }
            return "";
        } catch (IllegalArgumentException | IllegalStateException failure) {
            return safe(failure.getMessage());
        }
    }

    private boolean validClick(ServerPlayer player, BlockPos pos) {
        return CommandStick.held(player) && player.isAlive() && !player.isSpectator()
                && player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) <= 81
                && player.level().isInsideBuildHeight(pos) && player.level().getWorldBorder().isWithinBounds(pos);
    }

    void request(ServerPlayer player, Request request) {
        View view = current(player);
        if (!matchesSession(view, request)) return;
        view.sequence = request.sequence();
        if (request.action().equals("cancel") && request.subject().isEmpty() && request.arguments().isEmpty()) {
            BlueprintMenu.clear(player, view);
            reset(view);
            send(player, new Feedback(view.token, request.sequence(), true, ManagementPayloads.text("panel.selection_cancelled"), false, false));
            return;
        }
        if (!CommandStick.held(player) || !player.isAlive() || player.isSpectator()) {
            fail(player, view, request, "kingdomsofmc.panel.hold_stick");
            return;
        }
        if (request.revision() != view.revision) {
            fail(player, view, request, "kingdomsofmc.panel.stale_page");
            update(player, view, overviewPage(player, view));
            return;
        }
        long now = session.time();
        if (view.lastAttempt == now) {
            fail(player, view, request, "kingdomsofmc.panel.wait_action");
            return;
        }
        view.lastAttempt = now;
        if (request.action().equals("refresh") && request.subject().isEmpty() && request.arguments().isEmpty()) {
            send(player, new Feedback(view.token, request.sequence(), true, ManagementPayloads.text("panel.updated")));
            update(player, view, overviewPage(player, view));
            return;
        }
        Action action = view.offered.get(new ActionKey(request.action(), request.subject()));
        if (!accepted(action, request)) {
            fail(player, view, request, "kingdomsofmc.panel.invalid_action");
            return;
        }
        try {
            view.closedForWorld = false;
            Page next = apply(player, view, request);
            if (view.closedForWorld) {
                var prompt = switch (view.mode) {
                    case DEFENSE_WALL, DEFENSE_PATROL -> ManagementPayloads.text("defense.select_ends");
                    case DEFENSE_POST -> ManagementPayloads.text("defense.select_post");
                    case CAPITAL_SEAT -> ManagementPayloads.text("conquest.select_seat");
                    case BLUEPRINT_SITE -> ManagementPayloads.text(view.building.origin == null
                            ? "blueprint.site_prompt" : "blueprint.site_review");
                    case HOME -> ManagementPayloads.text("panel.select_home_bed");
                    case NONE -> ManagementPayloads.text("recruitment.payment_open");
                    default -> ManagementPayloads.text("panel.select_target");
                };
                send(player, new Feedback(view.token, request.sequence(), true, prompt, true, view.mode != Mode.NONE));
            } else {
                if (!request.action().equals("select_soldier") && !BlueprintMenu.transientAction(request.action())) note(player, action.label());
                send(player, new Feedback(view.token, request.sequence(), true, action.label()));
                update(player, view, next);
            }
        } catch (IllegalArgumentException | IllegalStateException failure) {
            fail(player, view, request, safe(failure.getMessage()));
            if (request.action().equals("found") && view.surveyedFounding()) {
                view.selectionError = validate(player, view);
                update(player, view, overviewPage(player, view));
            }
        }
    }

    static boolean matchesSession(View view, Request request) {
        return view != null && view.token.equals(request.session())
                && request.sequence() > 0 && request.sequence() == view.sequence + 1;
    }

    static boolean accepted(Action action, Request request) {
        if (action == null || !action.lockReason().getString().isEmpty() || !action.confirmation().getString().isEmpty() && !request.confirmed()
                || action.fields().size() != request.arguments().size()) return false;
        for (int index = 0; index < action.fields().size(); index++) {
            var field = action.fields().get(index);
            String value = request.arguments().get(index);
            if (value.length() > field.maxLength() || value.codePoints().anyMatch(Character::isISOControl)
                    || !field.choices().isEmpty() && field.choices().stream().noneMatch(choice -> choice.id().equals(value))) {
                return false;
            }
        }
        return true;
    }

    private Page apply(ServerPlayer player, View view, Request request) {
        if (request.action().startsWith("blueprint_")) return BlueprintMenu.apply(session, player, view, request);
        String key = request.action().split(":", 2)[0];
        var args = request.arguments();
        return switch (key) {
            case "begin_found" -> beginFounding(player, view);
            case "begin_claim" -> begin(player, view, Mode.CLAIM, Permission.MANAGE_TERRITORY, null);
            case "begin_resize" -> begin(player, view, Mode.RESIZE, Permission.MANAGE_TERRITORY, uuid(request.subject()));
            case "begin_gate" -> begin(player, view, Mode.GATE, Permission.MANAGE_GATES, null);
            case "begin_link_forge" -> begin(player, view, Mode.LINK_FORGE, Permission.MANAGE_ANIMALS, null);
            case "found" -> confirmFounding(player, view);
            case "claim" -> {
                requireMode(view, Mode.CLAIM);
                var realm = session.actions.require(player, Permission.MANAGE_TERRITORY);
                var bounds = checkedBounds(player, view, args.get(1));
                defendCastleClaims(player, bounds);
                session.territories.claim(player.level(), player.getUUID(), realm.owner(), args.get(0), bounds);
                reset(view);
                yield Page.TERRITORY;
            }
            case "resize" -> {
                requireMode(view, Mode.RESIZE);
                var bounds = checkedBounds(player, view, args.get(0));
                defendCastleClaims(player, bounds);
                session.territories.resize(player.level(), player.getUUID(), view.selectedTerritory, bounds);
                reset(view);
                yield Page.TERRITORY;
            }
            case "abandon" -> {
                session.territories.abandon(player.getUUID(), uuid(request.subject()));
                yield Page.TERRITORY;
            }
            case "capital" -> {
                session.territories.setCapital(player.getUUID(), uuid(request.subject()));
                yield Page.TERRITORY;
            }
            case "status" -> {
                session.territories.setStatus(player.getUUID(), uuid(request.subject()), TerritoryStatus.valueOf(args.getFirst()));
                yield Page.TERRITORY;
            }
            case "transfer" -> transfer(player, request);
            case "accept_transfer" -> acceptTransfer(player, request);
            case "recruit_select" -> selectRecruitment(player, view, Kind.valueOf(request.subject()), null, false);
            case "recruit_existing" -> {
                UUID resident = uuid(request.subject());
                Entity target = resident.equals(view.target) ? player.level().getEntity(resident) : null;
                session.recruitment.recruitExistingCivilian(player, target instanceof Villager villager ? villager : null);
                yield Page.CONTEXT;
            }
            case "recruit_target", "train_target" -> selectRecruitment(player, view, Kind.valueOf(args.getFirst()),
                    uuid(request.subject()), key.equals("train_target"));
            case "recruit_quantity" -> {
                requireRecruitmentQuote(view);
                int quantity = Integer.parseInt(args.getFirst());
                if (view.trainCitizen || quantity < 1 || quantity > Settings.current().recruiting().batchLimit()
                        || view.recruitCandidate != null && quantity != 1) {
                    throw new IllegalArgumentException("Select a valid recruitment quantity.");
                }
                view.recruitQuantity = quantity;
                yield Page.RECRUITMENT;
            }
            case "recruit_escrow", "recruit_inventory" -> finishRecruitment(player, view, key.equals("recruit_escrow"));
            case "wanderer_follow" -> {
                session.wanderers.setFollowing(player, villager(player, request.subject(), true), Boolean.parseBoolean(args.getFirst()));
                yield Page.WANDERERS;
            }
            case "wanderer_base" -> sendWandererToBase(player, request);
            case "begin_home" -> {
                var realm = session.actions.require(player, Permission.RECRUIT);
                var resident = villager(player, request.subject(), false);
                session.actions.requireCitizen(realm, resident);
                var page = begin(player, view, Mode.HOME, Permission.RECRUIT, null);
                view.worker = resident.getUUID();
                yield page;
            }
            case "begin_workplace" -> {
                var realm = session.actions.require(player, Permission.RECRUIT);
                var worker = villager(player, request.subject(), false);
                session.actions.requireCitizen(realm, worker);
                session.actions.requireCivilianWork(worker);
                var page = begin(player, view, Mode.WORKPLACE, Permission.RECRUIT, null);
                view.worker = worker.getUUID();
                view.job = Wanderers.PastJob.valueOf(args.getFirst());
                yield page;
            }
            case "profession" -> {
                session.actions.profession(player, villager(player, request.subject(), false), Role.valueOf(args.getFirst()));
                yield Page.PROFESSIONS;
            }
            case "choose_resident_profession" -> {
                var realm = session.actions.require(player, Permission.RECRUIT);
                var resident = villager(player, request.subject(), true);
                session.actions.requireCitizen(realm, resident);
                if (!resident.getUUID().equals(view.target)) throw new IllegalStateException("kingdomsofmc.panel.invalid_action");
                view.choosingCareer = true;
                yield Page.CONTEXT;
            }
            case "cancel_resident_profession" -> {
                view.choosingCareer = false;
                yield Page.CONTEXT;
            }
            case "resident_profession" -> {
                if (view.target == null || !view.choosingCareer) throw new IllegalStateException("kingdomsofmc.panel.invalid_action");
                session.actions.changeCareer(player, villager(player, view.target.toString(), true), Wanderers.Career.valueOf(request.subject()));
                view.choosingCareer = false;
                yield Page.CONTEXT;
            }
            case "begin_resident_workplace" -> {
                var realm = session.actions.require(player, Permission.RECRUIT);
                var resident = villager(player, request.subject(), true);
                session.actions.requireCitizen(realm, resident);
                session.actions.requireCivilianWork(resident);
                var career = session.actions.career(resident);
                if (career == null || career.vanilla() == null && career.work() == null || !Settings.current().work()) {
                    throw new IllegalStateException("kingdomsofmc.panel.invalid_action");
                }
                begin(player, view, Mode.WORKPLACE, Permission.RECRUIT, null);
                view.worker = resident.getUUID();
                view.careerWorkplace = career;
                yield Page.CONTEXT;
            }
            case "resident_construction" -> Page.BUILDINGS;
            case "begin_armory" -> {
                var realm = session.actions.require(player, Permission.TRAIN);
                var soldier = villager(player, request.subject(), false);
                session.actions.requireCitizen(realm, soldier);
                var page = begin(player, view, Mode.ARMORY, Permission.TRAIN, null);
                view.worker = soldier.getUUID();
                yield page;
            }
            case "release" -> {
                session.actions.release(player, villager(player, request.subject(), false));
                yield Page.POPULATION;
            }
            case "badge_appoint", "badge_rank", "badge_revoke", "badge_reissue", "badge_grant", "badge_ungrant", "badge_unit", "badge_ununit", "military_authority", "expel" -> badge(player, request);
            case "access_prev", "access_next" -> {
                view.accessPage = Integer.parseInt(args.getFirst());
                yield Page.ACCESS;
            }
            case "access_grant", "access_propose", "access_army_grant", "access_army_propose",
                    "access_approve", "access_reject", "access_revoke", "access_revoke_legacy" ->
                    AccessPages.apply(session, player, request);
            case "deposit" -> {
                session.actions.deposit(player, Resource.valueOf(request.subject()), Integer.parseInt(args.getFirst()));
                yield Page.RESOURCES;
            }
            case "war" -> {
                session.actions.war(player, request.subject());
                yield Page.WAR;
            }
            case "peace" -> {
                session.actions.peace(player, request.subject());
                yield Page.DIPLOMACY;
            }
            case "alliance_offer" -> {
                session.campaigns.offerAlliance(player, request.subject());
                yield Page.DIPLOMACY;
            }
            case "alliance_end" -> {
                session.campaigns.endAlliance(player, request.subject());
                yield Page.DIPLOMACY;
            }
            case "capital_seat" -> begin(player, view, Mode.CAPITAL_SEAT, Permission.MANAGE_TERRITORY, null);
            case "siege_capital" -> {
                session.campaigns.start(player, request.subject(), Campaigns.Disposition.valueOf(args.getFirst()));
                yield Page.WAR;
            }
            case "defense_new" -> begin(player, view, Mode.DEFENSE_WALL, Permission.MANAGE_GATES, null);
            case "defense_edit" -> begin(player, view, Mode.DEFENSE_WALL, Permission.MANAGE_GATES, uuid(request.subject()));
            case "defense_save" -> {
                requireMode(view, Mode.DEFENSE_WALL);
                checkedBounds(player, view, "limited");
                if (view.selectedTerritory == null) session.defense.register(player, args.getFirst(), view.first, view.second);
                else session.defense.edit(player, view.selectedTerritory, args.getFirst(), view.first, view.second);
                reset(view);
                yield Page.DEFENSE;
            }
            case "defense_remove" -> {
                session.defense.remove(player, uuid(request.subject()));
                yield Page.DEFENSE;
            }
            case "defense_range" -> {
                session.defense.setDetectionRange(player, Integer.parseInt(args.getFirst()));
                yield Page.DEFENSE;
            }
            case "defense_post" -> {
                selectedGuard(player, view);
                begin(player, view, Mode.DEFENSE_POST, Permission.MANAGE_GATES, null);
                view.post = PostKind.valueOf(args.getFirst());
                yield Page.DEFENSE;
            }
            case "defense_patrol" -> {
                selectedGuard(player, view);
                yield begin(player, view, Mode.DEFENSE_PATROL, Permission.MANAGE_GATES, null);
            }
            case "defense_save_patrol" -> {
                requireMode(view, Mode.DEFENSE_PATROL);
                checkedBounds(player, view, "limited");
                BlockPos start = standPoint(player, view.first);
                BlockPos end = standPoint(player, view.second);
                session.defense.assignPost(player, selectedGuard(player, view), PostKind.OUTER_PATROL, start, List.of(start, end));
                reset(view);
                yield Page.DEFENSE;
            }
            case "defense_clear_post" -> {
                session.defense.clearPost(player, selectedGuard(player, view));
                yield Page.DEFENSE;
            }
            case "army_order" -> {
                ArmyOrders.Mode mode = ArmyOrders.Mode.valueOf(args.getFirst());
                issue(player, view, mode, player.blockPosition(), null, request.subject().isEmpty() ? null : request.subject());
                yield view.target != null && request.subject().equals(view.target.toString()) ? Page.CONTEXT : Page.MILITARY;
            }
            case "escort_start", "escort_stop" -> {
                UUID soldier = request.subject().isEmpty() ? view.selectedSoldier : uuid(request.subject());
                var realm = requireArmy(player, soldier);
                if (key.equals("escort_stop")) {
                    session.army.cancelEscort(session, player, realm.owner(), soldier);
                } else {
                    if (!Settings.current().army()) throw new IllegalStateException("This military order is disabled on this server.");
                    session.army.issue(session, player, realm.owner(), ArmyOrders.Mode.ESCORT, null, player.blockPosition(), soldier, null);
                }
                if (view.quick) yield Page.QUICK;
                yield view.target != null && request.subject().equals(view.target.toString()) ? Page.CONTEXT : Page.MILITARY;
            }
            case "begin_order" -> {
                UUID soldier = request.subject().isEmpty() ? view.selectedSoldier : uuid(request.subject());
                requireArmy(player, soldier);
                reset(view);
                view.selectedSoldier = soldier;
                view.mode = Mode.ORDER;
                view.closedForWorld = true;
                view.quick = false;
                view.order = ArmyOrders.Mode.valueOf(args.getFirst());
                yield Page.MILITARY;
            }
            case "select_soldier" -> {
                UUID selected = request.subject().isEmpty() ? null : uuid(request.subject());
                requireArmy(player, selected);
                view.selectedSoldier = selected;
                yield Page.MILITARY;
            }
            case "siege_undead" -> {
                session.actions.requireOwner(player, Permission.COMMAND_ARMY);
                if (!Settings.current().castles() || !Settings.current().capture()) throw new IllegalStateException("Castle capture is disabled.");
                session.castles.startCapture(player, session.kingdoms, session.time());
                yield Page.WAR;
            }
            case "build", "build_cancel", "field_mark", "field_clear" -> build(player, request);
            case "gate_register", "gate_open", "gate_close", "gate_auto", "gate_lock", "gate_guard", "gate_unassign",
                 "gate_remove" -> gate(player, view, request);
            case "golem_repair", "register_animal" -> entityAction(player, request);
            case "view_border" -> {
                player.setAttached(VIEW_BORDER, !viewBorder(player));
                yield Page.SETTINGS;
            }
            case "disband" -> {
                session.actions.disband(player);
                reset(view);
                yield Page.OVERVIEW;
            }
            default -> throw new IllegalStateException("Unsupported management action.");
        };
    }

    private Page selectRecruitment(ServerPlayer player, View view, Kind kind, UUID candidate, boolean training) {
        var required = training ? Permission.TRAIN : Permission.RECRUIT;
        if (candidate != null) villager(player, candidate.toString(), false);
        if (training && (candidate == null || !kind.military())) {
            throw new IllegalArgumentException("kingdomsofmc.panel.invalid_action");
        }
        session.actions.require(player, required);
        reset(view);
        view.quick = false;
        view.recruitKind = kind;
        view.recruitCandidate = candidate;
        view.trainCitizen = training;
        return Page.RECRUITMENT;
    }

    private static void requireRecruitmentQuote(View view) {
        if (view.recruitKind == null) {
            throw new IllegalStateException("kingdomsofmc.panel.invalid_action");
        }
    }

    private Page finishRecruitment(ServerPlayer player, View view, boolean escrow) {
        requireRecruitmentQuote(view);
        if (view.trainCitizen) {
            if (escrow) throw new IllegalArgumentException("Use the explicit inventory payment for a current citizen.");
            session.recruitment.trainExisting(player, villager(player, view.recruitCandidate.toString(), false),
                    view.recruitKind);
        } else if (escrow) {
            session.recruitment.openPayment(player, view.recruitKind, view.recruitQuantity, view.recruitCandidate);
        } else {
            session.recruitment.recruitFromInventory(player, view.recruitKind, view.recruitQuantity, view.recruitCandidate);
        }
        reset(view);
        if (escrow) view.closedForWorld = true;
        return Page.RECRUITMENT;
    }

    private Page beginFounding(ServerPlayer player, View view) {
        if (session.territories.realmOf(player.getUUID()).isPresent()) {
            throw new IllegalStateException("kingdomsofmc.panel.existing_realm");
        }
        player.removeAttached(FOUNDING_SURVEY);
        session.foundingTerrain.remove(player.getUUID());
        beginSelection(view, Mode.FOUND, null);
        view.target = null;
        return Page.FOUNDING;
    }

    private Page confirmFounding(ServerPlayer player, View view) {
        requireMode(view, Mode.FOUND);
        var bounds = checkedBounds(player, view, "full");
        defendCastleClaims(player, bounds);
        session.territories.validate(player.level(), null, bounds);
        var terrain = session.foundingTerrain.status(player, view.first, view.second);
        if (terrain == null) {
            // Surveys saved before automatic preparation need explicit interaction before editing an old world.
            session.foundingTerrain.start(session, player, view.first, view.second);
            throw new IllegalStateException(FoundingTerrain.WORKING);
        }
        if (!terrain.isEmpty()) throw new IllegalStateException(terrain);
        String name = foundingName(player);
        session.territories.found(player.level(), player.getUUID(), name, name, bounds, new RealmStyle(BLUE, "shield"));
        player.removeAttached(FOUNDING_SURVEY);
        session.foundingTerrain.remove(player.getUUID());
        reset(view);
        view.target = null;
        view.quick = false;
        return Page.OVERVIEW;
    }

    private String foundingName(ServerPlayer player) {
        String base = player.getGameProfile().name().replaceAll("[^A-Za-z0-9_-]", "_");
        base = base.substring(0, Math.min(base.length(), 16));
        if (base.length() < 2 || !Character.isLetterOrDigit(base.charAt(0))) base = "K-" + base;
        String name = base;
        for (int suffix = 2; session.kingdoms.find(name).isPresent(); suffix++) name = base + '-' + suffix;
        return name;
    }

    private Page begin(ServerPlayer player, View view, Mode mode, Permission required, UUID selection) {
        session.actions.require(player, required);
        beginSelection(view, mode, selection);
        return Page.OVERVIEW;
    }

    private static void beginSelection(View view, Mode mode, UUID selection) {
        reset(view);
        view.mode = mode;
        view.selectedTerritory = selection;
        view.closedForWorld = true;
        view.quick = false;
    }

    private TerritoryBounds checkedBounds(ServerPlayer player, View view, String vertical) {
        var bounds = view.bounds(vertical.equals("limited"));
        if (!player.level().getWorldBorder().isWithinBounds(view.first) || !player.level().getWorldBorder().isWithinBounds(view.second)
                || !player.level().isInsideBuildHeight(view.first) || !player.level().isInsideBuildHeight(view.second)
                || !bounds.dimension().equals(player.level().dimension().identifier())) {
            throw new IllegalStateException("Selected corners are outside the current world's legal bounds.");
        }
        return bounds;
    }

    private void defendCastleClaims(ServerPlayer player, TerritoryBounds bounds) {
        // Check the selection limits before searching the bounded set of already loaded entities.
        if (bounds.width() > Settings.current().territoryLimits().sideLength()
                || bounds.depth() > Settings.current().territoryLimits().sideLength()) return;
        var level = player.level();
        int minX = (bounds.minX() >> 4) << 4;
        int minZ = (bounds.minZ() >> 4) << 4;
        int maxX = ((bounds.maxX() >> 4) + 1) << 4;
        int maxZ = ((bounds.maxZ() >> 4) + 1) << 4;
        var footprint = new AABB(minX, level.getMinY(), minZ, maxX, level.getMaxY() + 1, maxZ);
        if (!level.getEntitiesOfClass(Marker.class, footprint, marker ->
                marker.entityTags().contains(Castles.CONTROL_TAG)).isEmpty()) {
            throw new IllegalStateException("Use the castle capture objective to take an undead stronghold.");
        }
    }

    private static void requireMode(View view, Mode mode) {
        if (view.mode != mode) throw new IllegalStateException("Start a new selection before confirming.");
    }

    private dev.kingdomsofmc.core.Kingdoms.Realm requireArmy(ServerPlayer player, UUID soldier) {
        var realm = session.actions.realm(player);
        if (!ArmyOrders.canCommand(session, player.getUUID(), realm.owner(), soldier)) {
            throw new IllegalStateException("Select a soldier assigned to you. Company orders require delegated Diamond authority or Ruby.");
        }
        return realm;
    }

    private void issue(ServerPlayer player, View view, ArmyOrders.Mode mode, BlockPos point, Entity target, String rival) {
        var realm = requireArmy(player, view.selectedSoldier);
        boolean monarchAttack = mode == ArmyOrders.Mode.ATTACK && ArmyOrders.isMonarchTarget(session, realm.owner(), rival);
        if (!Settings.current().army()
                || (mode == ArmyOrders.Mode.ATTACK || mode == ArmyOrders.Mode.CAPTURE) && !Settings.current().war() && !monarchAttack
                || mode == ArmyOrders.Mode.CAPTURE && !Settings.current().capture()) {
            throw new IllegalStateException("This military order is disabled on this server.");
        }
        UUID tracked = null;
        if (mode == ArmyOrders.Mode.GUARD_GOLEM || mode == ArmyOrders.Mode.GUARD_KING) {
            if (!(target instanceof IronGolem && mode == ArmyOrders.Mode.GUARD_GOLEM
                    || target instanceof Villager && mode == ArmyOrders.Mode.GUARD_KING
                    && session.territories.badge(target).map(badge -> badge.rank() == Rank.RUBY).orElse(false))
                    || !session.territories.realmOf(target).filter(realm.owner()::equals).isPresent()) {
                throw new IllegalStateException("Select the king or an Iron Golem belonging to your kingdom.");
            }
            tracked = target.getUUID();
        }
        if (mode == ArmyOrders.Mode.BARRACKS) {
            point = session.blueprints.rallyBarracks(session, player, realm.owner());
            if (point == null) {
                var base = session.territories.list(realm.owner()).stream().filter(t -> t.capital()
                        && t.bounds().dimension().equals(player.level().dimension().identifier())).findFirst().orElseThrow(
                                () -> new IllegalStateException("Designate a capital in this dimension first."));
                int x = (base.bounds().minX() + base.bounds().maxX()) / 2;
                int z = (base.bounds().minZ() + base.bounds().maxZ()) / 2;
                if (player.level().getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
                    throw new IllegalStateException("The capital must be loaded to rally there.");
                }
                point = new BlockPos(x, player.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
            }
        }
        session.army.issue(session, player, realm.owner(), mode, rival, point, view.selectedSoldier, tracked);
    }

    private Page transfer(ServerPlayer player, Request request) {
        session.territories.transfer(player.getUUID(), uuid(request.subject()), uuid(request.arguments().getFirst()));
        return Page.TERRITORY;
    }

    private Page acceptTransfer(ServerPlayer player, Request request) {
        session.territories.acceptTransfer(player.getUUID(), uuid(request.subject()));
        return Page.TERRITORY;
    }

    private Page sendWandererToBase(ServerPlayer player, Request request) {
        var realm = session.actions.require(player, Permission.RECRUIT);
        var site = session.territories.territory(uuid(request.arguments().getFirst()))
                .filter(territory -> territory.realmId().equals(realm.owner())
                        && territory.bounds().dimension().equals(player.level().dimension().identifier()))
                .orElseThrow(() -> new IllegalStateException("Choose a base in your kingdom and current dimension."));
        int x = (site.bounds().minX() + site.bounds().maxX()) / 2;
        int z = (site.bounds().minZ() + site.bounds().maxZ()) / 2;
        if (player.level().getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
            throw new IllegalStateException("Load the base before assigning movement.");
        }
        int y = player.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        session.wanderers.sendToBase(player, villager(player, request.subject(), true),
                GlobalPos.of(player.level().dimension(), new BlockPos(x, y, z)));
        return Page.WANDERERS;
    }

    private Page badge(ServerPlayer player, Request request) {
        UUID holder = uuid(request.subject());
        UUID actor = player.getUUID();
        var args = request.arguments();
        switch (request.action()) {
            case "badge_appoint" -> session.territories.appoint(actor, session.actions.realm(player).owner(), holder, Rank.valueOf(args.getFirst()));
            case "badge_rank" -> session.territories.setRank(actor, holder, Rank.valueOf(args.getFirst()));
            case "badge_revoke" -> session.territories.revoke(actor, holder);
            case "badge_reissue" -> session.territories.reissue(actor, holder);
            case "badge_grant" -> session.territories.grant(actor, holder, Permission.valueOf(args.getFirst()), null);
            case "badge_ungrant" -> session.territories.removeGrant(actor, holder, Permission.valueOf(args.getFirst()), null);
            case "badge_unit", "badge_ununit" -> {
                UUID soldier = uuid(args.getFirst());
                UUID realm = session.actions.realm(player).owner();
                if (!session.kingdoms.citizenOwner(soldier).filter(realm::equals).isPresent()
                        || !session.roster.find(soldier).map(ArmyOrders::isSoldier).orElse(false)) {
                    throw new IllegalStateException("Choose a trained soldier from your kingdom.");
                }
                if (request.action().equals("badge_unit")) {
                    session.territories.grant(actor, holder, Permission.COMMAND_ARMY, soldier);
                } else {
                    session.territories.removeGrant(actor, holder, Permission.COMMAND_ARMY, soldier);
                }
            }
            case "military_authority" -> session.territories.setMilitary(actor, holder, Boolean.parseBoolean(args.getFirst()));
            case "expel" -> {
                session.territories.expel(actor, holder);
                if (player.level().getEntity(holder) instanceof Villager villager) {
                    session.settlements.onReleased(villager);
                    session.wanderers.onRelease(villager);
                }
            }
            default -> throw new IllegalArgumentException("Unknown badge action.");
        }
        return Page.RANKS;
    }

    private Page gate(ServerPlayer player, View view, Request request) {
        if (request.action().equals("gate_register")) {
            requireMode(view, Mode.GATE);
            checkedBounds(player, view, "limited");
            session.gates.register(player, request.arguments().getFirst(), view.first, view.second);
            reset(view);
            return Page.GATES;
        }
        UUID id = uuid(request.subject());
        switch (request.action()) {
            case "gate_open" -> session.gates.open(player, id);
            case "gate_close" -> session.gates.close(player, id);
            case "gate_auto" -> session.gates.automatic(player, id);
            case "gate_lock" -> session.gates.setLockdown(player, id, Boolean.parseBoolean(request.arguments().getFirst()));
            case "gate_remove" -> session.gates.remove(player, id);
            case "gate_guard" -> {
                if (view.selectedSoldier == null) throw new IllegalStateException("Select a soldier in the army panel first.");
                session.gates.assignGuard(player, id, villager(player, view.selectedSoldier.toString(), false));
            }
            case "gate_unassign" -> session.gates.removeGuard(player, id, uuid(request.arguments().getFirst()));
            default -> throw new IllegalArgumentException("Unknown gate action.");
        }
        return Page.GATES;
    }

    private Page entityAction(ServerPlayer player, Request request) {
        var realm = session.actions.require(player, Permission.MANAGE_ANIMALS);
        var entity = player.level().getEntity(uuid(request.subject()));
        if (entity == null || !entity.isAlive() || player.distanceToSqr(entity) > 64 || !player.hasLineOfSight(entity)) {
            throw new IllegalStateException("Approach the selected entity.");
        }
        if (request.action().equals("register_animal")) {
            session.territories.registerAnimal(player.getUUID(), realm.owner(), entity);
        } else if (!(entity instanceof IronGolem golem)
                || !session.territories.realmOf(entity).filter(realm.owner()::equals).isPresent()
                || !GolemController.repair(golem)) {
            throw new IllegalStateException("Select a damaged Iron Golem registered to your kingdom with a repair station.");
        }
        return Page.GOLEMS;
    }

    private Page build(ServerPlayer player, Request request) {
        session.actions.requireOwner(player, Permission.BUILD);
        if (!Settings.current().work()) throw new IllegalStateException("Building and farm work are disabled.");
        switch (request.action()) {
            case "build" -> session.work.startBuild(player, session.kingdoms, request.arguments().getFirst());
            case "build_cancel" -> session.work.cancelBuild(player);
            case "field_mark" -> session.work.markField(player, session.kingdoms);
            case "field_clear" -> session.work.clearField(player);
            default -> throw new IllegalArgumentException("Unknown work action.");
        }
        return Page.BUILDINGS;
    }

    private Villager villager(ServerPlayer player, String subject, boolean nearby) {
        if (!(player.level().getEntity(uuid(subject)) instanceof Villager villager) || !villager.isAlive()) {
            throw new IllegalStateException("That villager is no longer loaded.");
        }
        if (nearby) GameplayActions.requireNearby(player, villager);
        return villager;
    }

    private View current(ServerPlayer player) {
        var view = views.get(player.getUUID());
        if (view != null && (!player.level().dimension().identifier().equals(view.dimension) || session.time() > view.expiry)) {
            views.remove(player.getUUID());
            return null;
        }
        return view;
    }

    Snapshot update(ServerPlayer player, View view, Page initial) {
        view.expiry = session.time() + VIEW_TICKS;
        if (view.surveyedFounding()) {
            view.terrainStatus = session.foundingTerrain.status(player, view.first, view.second);
            view.terrainPercentage = terrainPercentage(session.foundingTerrain.progress(player, view.first, view.second));
        }
        Snapshot snapshot = new ManagementPages(session, player, view).snapshot(++view.revision, initial);
        var actions = new HashMap<ActionKey, Action>();
        for (Section section : snapshot.sections()) {
            section.actions().forEach(action -> actions.put(new ActionKey(action.id(), ""), action));
            section.rows().forEach(row -> row.actions().forEach(action -> actions.put(new ActionKey(action.id(), row.id()), action)));
        }
        view.offered = Map.copyOf(actions);
        if (ServerPlayNetworking.canSend(player, Snapshot.TYPE)) ServerPlayNetworking.send(player, snapshot);
        return snapshot;
    }

    private Page contextual(ServerPlayer player, Entity actor) {
        if (actor instanceof IronGolem) return Page.GOLEMS;
        var badge = session.territories.badge(actor);
        if (badge.filter(value -> value.rank() == Rank.RUBY && value.active()).isPresent()
                && !session.territories.realmOf(actor).equals(session.territories.realmOf(player))) {
            return Page.DIPLOMACY;
        }
        return Page.CONTEXT;
    }

    private static void reset(View view) {
        view.building.reset();
        view.first = null;
        view.second = null;
        view.selectionError = "";
        view.terrainStatus = null;
        view.terrainPercentage = -1;
        view.foundingOpen = false;
        view.mode = Mode.NONE;
        view.closedForWorld = false;
        view.selectedTerritory = null;
        view.order = null;
        view.job = null;
        view.careerWorkplace = null;
        view.choosingCareer = false;
        view.worker = null;
        view.recruitKind = null;
        view.recruitCandidate = null;
        view.recruitQuantity = 1;
        view.trainCitizen = false;
        view.post = null;
    }

    void tick(long time) {
        if (time % 10 != 0) return;
        views.entrySet().removeIf(entry -> entry.getValue().expiry < time || session.server.getPlayerList().getPlayer(entry.getKey()) == null);
        for (ServerPlayer player : session.server.getPlayerList().getPlayers()) {
            var view = current(player);
            updateFoundingProgress(player, view, time);
            if (!CommandStick.held(player) && !viewBorder(player)) continue;
            if (view != null && view.first != null) {
                particle(player, view.first.getX() + .5, view.first.getY() + 1.2, view.first.getZ() + .5, YELLOW);
                if (view.second != null) {
                    int color = view.selectionError.isEmpty() ? GREEN : RED;
                    particle(player, view.second.getX() + .5, view.second.getY() + 1.2, view.second.getZ() + .5, color);
                    double ground = view.mode == Mode.FOUND ? view.first.getY() : Math.max(view.first.getY(), view.second.getY());
                    outline(player, view.bounds(false), ground + 1.1, color);
                }
            } else {
                session.territories.at(player.level(), player.blockPosition()).filter(territory ->
                        session.territories.realmOf(player.getUUID()).filter(territory.realmId()::equals).isPresent())
                        .ifPresent(territory -> outline(player, territory.bounds(), player.getY() + .25, BLUE));
            }
        }
    }

    private void updateFoundingProgress(ServerPlayer player, View view, long time) {
        var survey = player.getAttached(FOUNDING_SURVEY);
        if (survey == null || !survey.dimension().equals(player.level().dimension().identifier())) return;
        boolean refreshHud = time % 20 == 0;
        boolean viewing = view != null && view.foundingOpen && view.surveyedFounding();
        if (!viewing && !refreshHud) return;
        String status = session.foundingTerrain.status(player, survey.first(), survey.second());
        int percentage = terrainPercentage(session.foundingTerrain.progress(player, survey.first(), survey.second()));
        if (refreshHud && percentage >= 0 && (FoundingTerrain.WORKING.equals(status) || FoundingTerrain.PAUSED.equals(status))) {
            var message = terrainProgressText(percentage);
            if (FoundingTerrain.PAUSED.equals(status)) message.append(" ").append(displayMessage(status));
            player.sendSystemMessage(message, true);
        }
        if (viewing) {
            boolean statusChanged = !Objects.equals(status, view.terrainStatus);
            if (statusChanged) view.selectionError = validate(player, view);
            if (statusChanged || refreshHud && percentage != view.terrainPercentage) update(player, view, Page.FOUNDING);
        }
    }

    private static int terrainPercentage(FoundingTerrain.ViewProgress progress) {
        return progress == null ? -1 : (int) (100L * progress.processedColumns() / progress.totalColumns());
    }

    static MutableComponent terrainProgressText(int percentage) {
        return Component.translatable("kingdomsofmc.founding_terrain.progress", percentage + "%");
    }

    private static void outline(ServerPlayer player, TerritoryBounds bounds, double y, int color) {
        double a = bounds.minX(), b = (double) bounds.maxX() + 1, c = bounds.minZ(), d = (double) bounds.maxZ() + 1;
        int steps = MAX_PARTICLES / 4;
        for (int n = 0; n < steps; n++) {
            double x = a + (b - a) * n / (steps - 1);
            double z = c + (d - c) * n / (steps - 1);
            particle(player, x, y, c, color);
            particle(player, x, y, d, color);
            particle(player, a, y, z, color);
            particle(player, b, y, z, color);
        }
    }

    private static void particle(ServerPlayer player, double x, double y, double z, int color) {
        if (player.distanceToSqr(x, y, z) <= 128 * 128) {
            player.level().sendParticles(player, new DustParticleOptions(color, .9f), true, false, x, y, z, 1, 0, 0, 0, 0);
        }
    }

    static boolean viewBorder(ServerPlayer player) { return player.getAttachedOrElse(VIEW_BORDER, false); }
    static List<Component> journal(ServerPlayer player) { return player.getAttachedOrElse(JOURNAL, List.of()); }

    private void note(ServerPlayer player, String translationKey) {
        note(player, displayMessage(translationKey));
    }

    private void note(ServerPlayer player, Component event) {
        var log = new ArrayList<>(journal(player));
        log.addFirst(ManagementPayloads.text("panel.journal_event", session.time(), event));
        player.setAttached(JOURNAL, List.copyOf(log.subList(0, Math.min(32, log.size()))));
    }

    private static void fail(ServerPlayer player, View view, Request request, String message) {
        send(player, new Feedback(view.token, request.sequence(), false, displayMessage(message)));
    }

    private static void send(ServerPlayer player, Feedback feedback) {
        if (ServerPlayNetworking.canSend(player, Feedback.TYPE)) ServerPlayNetworking.send(player, feedback);
    }

    static UUID uuid(String text) { return UUID.fromString(text); }
    private static Identifier id(String name) { return Identifier.fromNamespaceAndPath("kingdomsofmc", name); }

    private static Component displayMessage(String value) {
        return value.startsWith("kingdomsofmc.") ? Component.translatable(value) : Component.literal(value);
    }

    private static String safe(String text) {
        String result = Objects.requireNonNullElse(text, "The action could not be completed.");
        return result.substring(0, Math.min(380, result.length()));
    }
}
