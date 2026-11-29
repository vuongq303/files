package dev.kingdomsofmc.fabric;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.castle.Castles;
import dev.kingdomsofmc.simulation.NpcRoster.Profile;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import dev.kingdomsofmc.simulation.NpcRoster.Sex;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.function.BiConsumer;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

final class KingdomCommands {
    private record Caller(Session session, ServerPlayer player, CommandSourceStack source) {
        UUID id() { return player.getUUID(); }

        Realm realm() {
            return session.kingdoms.realm(id())
                    .orElseThrow(() -> new IllegalStateException("Create a kingdom first."));
        }

        void reply(String english, String vietnamese) {
            source.sendSuccess(() -> session.text(player, english, vietnamese), false);
        }

        void workEnabled() {
            if (!Settings.current().work()) {
                throw new IllegalStateException("World tasks are disabled by the server configuration.");
            }
        }

        void armyEnabled() {
            if (!Settings.current().army()) {
                throw new IllegalStateException("Military activity is disabled by the server configuration.");
            }
        }
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher, Supplier<Session> current) {
        var commands = new KingdomCommands(current);
        dispatcher.register(literal("kingdom")
                .executes(ctx -> commands.call(ctx, (caller, unused) -> caller.reply(
                        "/kingdom create <name> · info · recruit · claim · resources · field · build · army · diplomacy",
                        "/kingdom create <tên> · info · recruit · claim · resources · field · build · army · diplomacy")))
                .then(literal("language")
                        .then(literal("vi").executes(ctx -> commands.language(ctx, true)))
                        .then(literal("en").executes(ctx -> commands.language(ctx, false))))
                .then(literal("create").then(argument("name", StringArgumentType.string())
                        .executes(ctx -> commands.call(ctx, (caller, args) -> {
                            Realm realm = caller.session.kingdoms.create(caller.id(), word(args, "name"));
                            caller.reply("Founded " + realm.name(), "Đã thành lập " + realm.name());
                        }))))
                .then(literal("info").executes(ctx -> commands.call(ctx, (caller, unused) -> commands.info(caller))))
                .then(literal("disband").then(literal("confirm")
                        .executes(ctx -> commands.call(ctx, (caller, unused) -> commands.disband(caller)))))
                .then(literal("recruit").executes(ctx -> commands.call(ctx, (caller, unused) -> commands.recruit(caller))))
                .then(literal("release").executes(ctx -> commands.call(ctx, (caller, unused) -> commands.release(caller))))
                .then(literal("citizen").executes(ctx -> commands.call(ctx, (caller, unused) -> commands.citizen(caller))))
                .then(literal("population").executes(ctx -> commands.call(ctx, (caller, unused) -> commands.population(caller))))
                .then(literal("claim").executes(ctx -> commands.call(ctx, (caller, unused) -> commands.claim(caller))))
                .then(literal("territory").executes(ctx -> commands.call(ctx, (caller, unused) -> commands.territory(caller))))
                .then(commands.resources())
                .then(commands.professions())
                .then(commands.field())
                .then(commands.build())
                .then(commands.army())
                .then(commands.castle())
                .then(literal("diplomacy").executes(ctx -> commands.call(ctx, (caller, unused) -> commands.diplomacy(caller))))
                .then(literal("war").then(literal("declare").then(argument("rival", StringArgumentType.string())
                        .executes(ctx -> commands.call(ctx, (caller, args) -> commands.war(caller, word(args, "rival")))))))
                .then(literal("peace").then(argument("rival", StringArgumentType.string())
                        .executes(ctx -> commands.call(ctx, (caller, args) -> commands.peace(caller, word(args, "rival"))))))
                .then(literal("debug").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(commands::debug)));
    }

    private final Supplier<Session> current;

    private KingdomCommands(Supplier<Session> current) {
        this.current = current;
    }

    private int call(CommandContext<CommandSourceStack> context,
                     BiConsumer<Caller, CommandContext<CommandSourceStack>> command) {
        CommandSourceStack source = context.getSource();
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("This command requires an in-game player."));
            return 0;
        }

        Session session = current.get();
        if (session == null) {
            source.sendFailure(Component.literal("Kingdom data unavailable. See the server log."));
            return 0;
        }

        try {
            command.accept(new Caller(session, player, source), context);
            return 1;
        } catch (Kingdoms.Failure ex) {
            source.sendFailure(session.text(player, ex.getMessage(), vietnamese(ex.reason())));
        } catch (IllegalArgumentException | IllegalStateException ex) {
            source.sendFailure(Component.literal(ex.getMessage()));
        }
        return 0;
    }

    private int language(CommandContext<CommandSourceStack> context, boolean vi) {
        return call(context, (caller, unused) -> {
            caller.session.setVietnamese(caller.id(), vi);
            caller.reply("Kingdom messages are now in English.", "Đã chọn tiếng Việt cho thông báo vương quốc.");
        });
    }

    private void info(Caller caller) {
        Realm realm = caller.realm();
        long troops = realm.citizens().stream().map(caller.session.roster::find).flatMap(java.util.Optional::stream)
                .filter(ArmyOrders::isSoldier).count();
        String counts = realm.citizens().size() + " / " + troops + " / " + realm.claims().size();
        caller.reply(realm.name() + " · citizens / soldiers / chunks: " + counts,
                realm.name() + " · dân / quân / chunk: " + counts);
    }

    private void disband(Caller caller) {
        Realm realm = caller.realm();
        caller.session.kingdoms.disband(caller.id());
        caller.session.army.remove(caller.id());
        caller.session.work.remove(caller.id());
        realm.citizens().forEach(caller.session.roster::remove);
        caller.reply("Kingdom dissolved.", "Đã giải thể vương quốc.");
    }

    private static Villager nearby(Caller caller, boolean own) {
        if (own) {
            caller.realm();
        }
        return caller.player.level().getEntitiesOfClass(Villager.class, caller.player.getBoundingBox().inflate(5),
                        npc -> npc.isAlive() && npc.distanceToSqr(caller.player) <= 25
                                && caller.player.hasLineOfSight(npc)
                                && caller.session.kingdoms.citizenRealm(npc.getUUID())
                                .map(realm -> own ? realm.owner().equals(caller.id())
                                        : caller.session.settlements.canRecruit(npc)).orElse(!own))
                .stream().min(Comparator.comparingDouble(caller.player::distanceToSqr))
                .orElseThrow(() -> new IllegalArgumentException(own
                        ? "No visible citizen within 5 blocks." : "No recruitable villager within 5 blocks."));
    }

    private void recruit(Caller caller) {
        if (!Settings.current().recruitment()) {
            throw new IllegalStateException("Recruitment is disabled.");
        }
        caller.realm();
        Villager npc = nearby(caller, false);
        var payment = caller.player.getMainHandItem();
        if (!payment.is(Items.EMERALD)) {
            throw new IllegalArgumentException("Hold one emerald in your main hand to recruit.");
        }
        UUID id = npc.getUUID();
        caller.session.roster.advance(caller.session.time());
        if (!caller.session.settlements.recruitCivilian(caller.player, npc)) {
            caller.session.kingdoms.recruit(caller.id(), id);
            try {
                caller.session.roster.register(id, null, !npc.isBaby());
            } catch (IllegalArgumentException | IllegalStateException ex) {
                caller.session.kingdoms.release(caller.id(), id);
                throw ex;
            }
        }
        payment.shrink(1);
        caller.reply("Villager recruited.", "Đã chiêu mộ dân làng.");
    }

    private void release(Caller caller) {
        Villager npc = nearby(caller, true);
        UUID id = npc.getUUID();
        caller.session.kingdoms.release(caller.id(), id);
        caller.session.settlements.onReleased(npc);
        caller.session.roster.remove(id);
        caller.reply("Citizen released.", "Đã cho người dân rời vương quốc.");
    }

    private void citizen(Caller caller) {
        Villager villager = nearby(caller, true);
        Profile profile = profile(caller, villager);
        String shared = label(profile.id()) + " · " + profile.role() + " · XP " + profile.experience();
        String health = Math.round(villager.getHealth()) + "/" + Math.round(villager.getMaxHealth());
        String en = shared + " · " + profile.sex() + " · " + profile.stage()
                + " · health " + health + " · morale " + profile.morale() + " · loyalty " + profile.loyalty();
        String sex = profile.sex() == Sex.MALE ? "Nam" : "Nữ";
        String stage = switch (profile.stage()) {
            case NEWBORN -> "Sơ sinh";
            case CHILD -> "Trẻ em";
            case ADOLESCENT -> "Thiếu niên";
            case ADULT -> "Trưởng thành";
            case ELDER -> "Cao tuổi";
        };
        String vi = shared + " · " + sex + " · " + stage + " · máu " + health
                + " · tinh thần " + profile.morale() + " · trung thành " + profile.loyalty();
        if (profile.training() != null) {
            en += " · training: " + profile.training().remainingTicks() + " ticks";
            vi += " · huấn luyện: " + profile.training().remainingTicks() + " tick";
        }
        caller.reply(en, vi);
        if (profile.partner() != null || profile.mother() != null || profile.father() != null) {
            String partner = relative(profile.partner());
            String mother = relative(profile.mother());
            String father = relative(profile.father());
            caller.reply("Partner " + partner + " · mother " + mother + " · father " + father,
                    "Bạn đời " + partner + " · mẹ " + mother + " · cha " + father);
        }
    }

    private static String relative(UUID id) {
        return id == null ? "—" : label(id);
    }

    private static String label(UUID id) {
        return "#" + id.toString().substring(0, 8);
    }

    private static Profile profile(Caller caller, Villager npc) {
        return caller.session.roster.find(npc.getUUID())
                .orElseThrow(() -> new IllegalStateException("Citizen profile is missing. Review your world data backup."));
    }

    private void population(Caller caller) {
        Realm realm = caller.realm();
        var citizens = realm.citizens().stream().sorted().limit(20).map(KingdomCommands::label).toList();
        String listed = String.join(", ", citizens);
        if (realm.citizens().size() > citizens.size()) {
            listed += " …";
        }
        caller.reply("Citizens (" + realm.citizens().size() + "): " + listed,
                "Dân cư (" + realm.citizens().size() + "): " + listed);
    }

    private void claim(Caller caller) {
        if (Castles.isFortChunk(caller.player.level(), caller.player.blockPosition())) {
            throw new IllegalStateException("A castle must be taken by siege. Use /kingdom castle capture.");
        }
        caller.session.kingdoms.claim(caller.id(), Session.land(caller.player.level(), caller.player.blockPosition()));
        caller.reply("This chunk is now yours.", "Đã xác lập chủ quyền ở chunk này.");
    }

    private void territory(Caller caller) {
        var land = Session.land(caller.player.level(), caller.player.blockPosition());
        var realm = caller.session.kingdoms.territory(land);
        String position = land.dimension() + " [" + land.x() + ", " + land.z() + "] ";
        caller.reply(position + realm.map(Realm::name).orElse("unclaimed"),
                position + realm.map(Realm::name).orElse("chưa có chủ"));
    }

    private LiteralArgumentBuilder<CommandSourceStack> resources() {
        var root = literal("resources").executes(ctx -> call(ctx, (caller, unused) -> {
            Realm realm = caller.realm();
            String en = "Food %d · Wood %d · Stone %d · Iron %d · Gold %d · Treasury %d";
            String vi = "Lương thực %d · Gỗ %d · Đá %d · Sắt %d · Vàng %d · Ngân khố %d";
            Object[] amounts = java.util.Arrays.stream(Resource.values()).map(realm::balance).toArray();
            caller.reply(en.formatted(amounts), vi.formatted(amounts));
        }));
        var deposit = literal("deposit");
        for (Resource resource : Resource.values()) {
            deposit.then(literal(resource.name().toLowerCase(Locale.ROOT))
                    .then(argument("amount", IntegerArgumentType.integer(1, 64))
                            .executes(ctx -> call(ctx, (caller, args) ->
                                    deposit(caller, resource, IntegerArgumentType.getInteger(args, "amount"))))));
        }
        return root.then(deposit);
    }

    private void deposit(Caller caller, Resource resource, int amount) {
        Item required = switch (resource) {
            case FOOD -> Items.WHEAT;
            case WOOD -> Items.OAK_LOG;
            case STONE -> Items.COBBLESTONE;
            case IRON -> Items.IRON_INGOT;
            case GOLD -> Items.GOLD_INGOT;
            case TREASURY -> Items.EMERALD;
        };
        var stack = caller.player.getMainHandItem();
        if (!stack.is(required) || stack.getCount() < amount) {
            throw new IllegalArgumentException("Hold at least " + amount + " of the required item in your main hand.");
        }
        caller.session.kingdoms.add(caller.id(), resource, amount);
        stack.shrink(amount);
        caller.reply("Deposit complete.", "Đã nộp tài nguyên vào kho.");
    }

    private LiteralArgumentBuilder<CommandSourceStack> professions() {
        var root = literal("profession");
        for (Role role : new Role[] {Role.CIVILIAN, Role.FARMER, Role.BUILDER}) {
            root.then(literal(role.name().toLowerCase(Locale.ROOT)).executes(ctx -> call(ctx, (caller, unused) -> {
                caller.workEnabled();
                Villager npc = nearby(caller, true);
                caller.session.roster.assign(npc.getUUID(), role);
                caller.reply("Job assigned: " + role, "Đã phân công: " + role);
            })));
        }
        return root;
    }

    private LiteralArgumentBuilder<CommandSourceStack> field() {
        return literal("field")
                .then(literal("mark").executes(ctx -> call(ctx, (caller, unused) -> {
                    caller.workEnabled();
                    String detail = caller.session.work.markField(caller.player, caller.session.kingdoms);
                    caller.reply("Field marked at " + detail, "Đã đánh dấu ruộng tại " + detail);
                })))
                .then(literal("clear").executes(ctx -> call(ctx, (caller, unused) -> {
                    boolean cleared = caller.session.work.clearField(caller.player);
                    caller.reply(cleared ? "Field removed." : "No field assigned.",
                            cleared ? "Đã bỏ ruộng." : "Chưa có ruộng được giao.");
                })));
    }

    private LiteralArgumentBuilder<CommandSourceStack> build() {
        var root = literal("build")
                .then(literal("status").executes(ctx -> call(ctx, (caller, unused) -> {
                    String status = caller.session.work.buildStatus(caller.player);
                    caller.reply(status.isEmpty() ? "No active project." : status,
                            status.isEmpty() ? "Chưa có công trình đang xây." : status);
                })))
                .then(literal("cancel").executes(ctx -> call(ctx, (caller, unused) -> {
                    boolean cancelled = caller.session.work.cancelBuild(caller.player);
                    caller.reply(cancelled ? "Project cancelled." : "No active project.",
                            cancelled ? "Đã hủy công trình." : "Chưa có công trình đang xây.");
                })));
        for (String blueprint : new String[] {"hut", "watchtower"}) {
            root.then(literal(blueprint).executes(ctx -> call(ctx, (caller, unused) -> {
                caller.workEnabled();
                String status = caller.session.work.startBuild(caller.player, caller.session.kingdoms, blueprint);
                caller.reply("Project queued: " + status, "Đã lên lịch xây: " + status);
            })));
        }
        return root;
    }

    private LiteralArgumentBuilder<CommandSourceStack> army() {
        var root = literal("army").then(literal("list").executes(ctx -> call(ctx, (caller, unused) -> {
            var soldiers = caller.realm().citizens().stream().map(caller.session.roster::find)
                    .flatMap(java.util.Optional::stream).filter(ArmyOrders::isSoldier).map(Profile::id).sorted().toList();
            String list = soldiers.size() + " · " + String.join(", ",
                    soldiers.stream().limit(20).map(KingdomCommands::label).toList());
            caller.reply("Company: " + list, "Quân đội: " + list);
        })));
        var train = literal("train");
        for (Role role : new Role[] {Role.GUARD, Role.INFANTRY}) {
            train.then(literal(role.name().toLowerCase(Locale.ROOT))
                    .executes(ctx -> call(ctx, (caller, unused) -> train(caller, role))));
        }
        root.then(train);
        for (ArmyOrders.Mode mode : ArmyOrders.Mode.values()) {
            var order = literal(mode.name().toLowerCase(Locale.ROOT));
            if (mode == ArmyOrders.Mode.ATTACK) {
                order.then(argument("rival", StringArgumentType.string())
                        .executes(ctx -> call(ctx, (caller, args) -> order(caller, mode, word(args, "rival")))));
            } else {
                order.executes(ctx -> call(ctx, (caller, unused) -> order(caller, mode, null)));
            }
            root.then(order);
        }
        return root;
    }

    private void train(Caller caller, Role role) {
        caller.armyEnabled();
        Villager npc = nearby(caller, true);
        if (npc.isBaby()) {
            throw new IllegalArgumentException("Only an adult citizen can train.");
        }
        Map<Resource, Integer> cost = Map.of(Resource.FOOD, 3, Resource.IRON, 1);
        caller.session.kingdoms.spend(caller.id(), cost);
        try {
            caller.session.roster.train(npc.getUUID(), role, caller.session.time(), Settings.current().trainingTicks());
        } catch (IllegalArgumentException | IllegalStateException ex) {
            cost.forEach((resource, amount) -> caller.session.kingdoms.add(caller.id(), resource, amount));
            throw ex;
        }
        caller.reply("Training started.", "Đã bắt đầu huấn luyện.");
    }

    private void order(Caller caller, ArmyOrders.Mode mode, String rival) {
        caller.armyEnabled();
        if ((mode == ArmyOrders.Mode.ATTACK || mode == ArmyOrders.Mode.CAPTURE) && !Settings.current().war()) {
            throw new IllegalStateException("War orders are disabled.");
        }
        if (mode == ArmyOrders.Mode.CAPTURE && !Settings.current().capture()) {
            throw new IllegalStateException("Territory capture is disabled.");
        }
        String id = rival == null ? null : caller.session.kingdoms.find(rival).map(Realm::id).orElse(rival);
        caller.session.army.issue(caller.session, caller.player, mode, id);
        caller.reply("Order issued: " + mode, "Đã ban lệnh: " + mode);
    }

    private void diplomacy(Caller caller) {
        Realm owner = caller.realm();
        var wars = caller.session.kingdoms.all().stream().filter(realm -> caller.session.kingdoms.atWar(owner.id(), realm.id()))
                .map(Realm::name).limit(20).toList();
        var text = String.join(", ", wars);
        caller.reply("War (" + wars.size() + " listed): " + text, "Chiến tranh (liệt kê " + wars.size() + "): " + text);
    }

    private void war(Caller caller, String rival) {
        if (!Settings.current().war()) {
            throw new IllegalStateException("Declarations of war are disabled.");
        }
        caller.session.kingdoms.war(caller.id(), rival);
        caller.reply("War declared on " + rival, "Đã tuyên chiến với " + rival);
    }

    private void peace(Caller caller, String rival) {
        if (!Settings.current().diplomacy()) {
            throw new IllegalStateException("Diplomacy is disabled.");
        }
        boolean accepted = caller.session.kingdoms.offerPeace(caller.id(), rival)
                || caller.session.settlements.respondToPeaceOffer(caller.id(), rival);
        caller.reply(accepted ? "Ceasefire agreed." : "Peace offer sent.",
                accepted ? "Hai bên đã đình chiến." : "Đã gửi đề nghị hòa bình.");
    }

    private LiteralArgumentBuilder<CommandSourceStack> castle() {
        return literal("castle")
                .then(literal("capture").executes(ctx -> call(ctx, (caller, unused) -> {
                    if (!Settings.current().castles() || !Settings.current().capture()) {
                        throw new IllegalStateException("Castle capture is disabled.");
                    }
                    caller.session.castles.startCapture(caller.player, caller.session.kingdoms, caller.session.time());
                    caller.reply("Hold the control point for 30 seconds.",
                            "Giữ điểm kiểm soát trong 30 giây.");
                })))
                .then(literal("place").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(ctx -> call(ctx, (caller, unused) -> {
                            if (!Settings.current().castles()) {
                                throw new IllegalStateException("Castles are disabled.");
                            }
                            var origin = caller.player.blockPosition().offset(2, 0, 2);
                            var center = Castles.place(caller.player.level(), origin);
                            caller.reply("Castle control point: " + center.toShortString(),
                                    "Điểm kiểm soát lâu đài: " + center.toShortString());
                        })));
    }

    private int debug(CommandContext<CommandSourceStack> context) {
        Session session = current.get();
        if (session == null) {
            context.getSource().sendFailure(Component.literal("Kingdom data unavailable."));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal(
                "Realms: " + session.kingdoms.all().size() + " · NPC profiles: " + session.roster.all().size()), false);
        return 1;
    }

    private static String word(CommandContext<CommandSourceStack> args, String name) {
        return StringArgumentType.getString(args, name);
    }

    private static String vietnamese(Kingdoms.Reason reason) {
        return switch (reason) {
            case INVALID_NAME -> "Tên không hợp lệ (2–24 ký tự).";
            case OWNER_ALREADY_HAS_REALM -> "Bạn đã sở hữu một vương quốc.";
            case NAME_TAKEN -> "Tên này đã được sử dụng.";
            case REALM_LIMIT -> "Thế giới đã đạt giới hạn số vương quốc.";
            case NO_REALM -> "Bạn cần thành lập vương quốc trước.";
            case UNKNOWN_RIVAL -> "Không tìm thấy vương quốc đối phương.";
            case SAME_REALM -> "Không thể thực hiện thao tác này với vương quốc của mình.";
            case NPC_ALREADY_RECRUITED -> "Dân làng đã thuộc một vương quốc.";
            case NPC_NOT_IN_REALM -> "Dân làng này không thuộc vương quốc của bạn.";
            case CITIZEN_LIMIT -> "Đã đạt giới hạn dân số.";
            case CLAIM_LIMIT -> "Đã đạt giới hạn lãnh thổ.";
            case LAND_ALREADY_CLAIMED -> "Khu vực đã có chủ.";
            case LAND_NOT_CLAIMED -> "Khu vực chưa có chủ.";
            case OWN_LAND -> "Khu vực đã thuộc vương quốc của bạn.";
            case RESOURCE_LIMIT -> "Kho đã đạt giới hạn tài nguyên.";
            case INSUFFICIENT_RESOURCES -> "Kho không đủ tài nguyên.";
            case NOT_AT_WAR -> "Hai vương quốc đang không giao chiến.";
        };
    }
}
