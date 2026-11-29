package dev.kingdomsofmc.fabric;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.kingdomsofmc.fabric.medieval.golem.GolemController;
import dev.kingdomsofmc.fabric.medieval.golem.GolemSupport;
import dev.kingdomsofmc.fabric.medieval.world.MedievalVillageWorld;
import dev.kingdomsofmc.fabric.medieval.world.MedievalVillageWorld.Site;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

final class MedievalCommands {
    private static final long CONFIRMATION_TICKS = 1_200;
    private static final double MAX_SITE_DISTANCE_SQUARED = 128.0 * 128.0;

    private record Upgrade(long startChunk, List<UUID> residents) { }

    private record Plan(ResourceKey<Level> dimension, Site site, long expiry, Upgrade upgrade) { }

    @FunctionalInterface
    private interface Action {
        void execute(Session session, CommandSourceStack source);
    }

    private final Supplier<Session> current;
    private final Map<UUID, Plan> plans = new HashMap<>();

    private MedievalCommands(Supplier<Session> current) {
        this.current = current;
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher, Supplier<Session> current) {
        var command = new MedievalCommands(current);
        var medieval = literal("medieval")
                .then(literal("inspect").executes(ctx -> command.run(ctx, MedievalCommands::inspect)))
                .then(literal("capture").executes(ctx -> command.run(ctx, MedievalCommands::capture)))
                .then(literal("link_golem")
                        .then(argument("smithing_block", BlockPosArgument.blockPos())
                                .executes(ctx -> command.run(ctx, (session, source) ->
                                        link(session, source, BlockPosArgument.getBlockPos(ctx, "smithing_block"))))));
        var admin = literal("admin").requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
                        .then(literal("inspect").executes(ctx -> command.run(ctx, MedievalCommands::inspect)))
                        .then(literal("spawn_castle")
                                .then(argument("site", BlockPosArgument.blockPos())
                                        .then(argument("province", StringArgumentType.word())
                                                .executes(ctx -> command.preview(ctx, false)))))
                        .then(literal("upgrade_village")
                                .then(argument("site", BlockPosArgument.blockPos())
                                        .then(argument("province", StringArgumentType.word())
                                                .executes(ctx -> command.preview(ctx, true)))))
                        .then(literal("confirm").executes(ctx -> command.run(ctx, command::confirm)))
                        .then(literal("spawn_guard").executes(ctx -> command.run(ctx, (session, source) -> {
                            session.settlements.spawnGuard(source.getLevel(), BlockPos.containing(source.getPosition()));
                            say(source, "Assigned a settlement guard.");
                        })))
                        .then(literal("spawn_king").executes(ctx -> command.run(ctx, (session, source) -> {
                            session.settlements.spawnKing(source.getLevel(), BlockPos.containing(source.getPosition()));
                            say(source, "Appointed the settlement's first ruler.");
                        })))
                        .then(literal("appoint_heir").executes(ctx -> command.run(ctx, MedievalCommands::appointHeir)))
                        .then(literal("spawn_golem").executes(ctx -> command.run(ctx, (session, source) -> {
                            session.settlements.spawnGolem(source.getLevel(), BlockPos.containing(source.getPosition()));
                            say(source, "Assigned an Iron Golem to the settlement.");
                        })))
                        .then(literal("repair_golem").executes(ctx -> command.run(ctx, MedievalCommands::repair)));
        dispatcher.register(literal("kingdom").then(medieval).then(admin));
    }

    private int preview(CommandContext<CommandSourceStack> context, boolean upgrade) {
        return run(context, (session, source) -> {
            var player = player(source);
            var level = source.getLevel();
            BlockPos point = BlockPosArgument.getBlockPos(context, "site");
            String province = StringArgumentType.getString(context, "province");
            if (!near(source, point)) {
                throw new IllegalStateException("Choose a castle site within 128 blocks.");
            }
            Site site = MedievalVillageWorld.preview(level, point, province, upgrade);
            requireFreeTerritory(session, level, site);
            Upgrade migration = null;
            if (upgrade) {
                var original = LegacyVillageUpgrade.inspect(level, player.blockPosition());
                session.settlements.validateAdoption(level, site.center(), site.province(), original.residents());
                migration = new Upgrade(original.startChunk(), ids(original.residents()));
            }
            plans.values().removeIf(prior -> prior.expiry() < session.time());
            plans.put(player.getUUID(), new Plan(level.dimension(), site, session.time() + CONFIRMATION_TICKS, migration));
            String footprint = site.min().toShortString() + " to " + site.max().toShortString();
            String description = migration == null ? "New " + site.province() + " settlement"
                    : "Keep and adoption of " + migration.residents().size() + " existing residents";
            say(source, description + " · " + footprint
                    + " · vacant site only. Run /kingdom admin confirm within 60 seconds.");
        });
    }

    private void confirm(Session session, CommandSourceStack source) {
        var player = player(source);
        var level = source.getLevel();
        Plan plan = plans.remove(player.getUUID());
        if (plan == null || session.time() > plan.expiry() || !level.dimension().equals(plan.dimension())
                || !near(source, plan.site().center())) {
            throw new IllegalStateException("No valid construction preview. Run the survey again.");
        }
        Site site = plan.site();
        requireFreeTerritory(session, level, site);
        if (plan.upgrade() == null) {
            BlockPos center = MedievalVillageWorld.place(level, site);
            say(source, "Placed " + site.province() + " settlement at " + center.toShortString());
            return;
        }
        var original = LegacyVillageUpgrade.inspect(level, player.blockPosition());
        if (plan.upgrade().startChunk() != original.startChunk() || !plan.upgrade().residents().equals(ids(original.residents()))) {
            throw new IllegalStateException("The surveyed residents changed. Preview the upgrade again.");
        }
        session.settlements.validateAdoption(level, site.center(), site.province(), original.residents());
        BlockPos center = MedievalVillageWorld.place(level, site);
        var summary = session.settlements.adopt(level, center, site.province(), original.residents());
        MedievalVillageWorld.activate(level, site);
        say(source, "Upgraded " + summary.realmName() + " with " + summary.population()
                + " original residents. Existing buildings and residents were retained.");
    }

    private static void requireFreeTerritory(Session session, ServerLevel level, Site site) {
        BlockPos min = site.min();
        BlockPos max = site.max();
        for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
            for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) {
                var land = Session.land(level, new BlockPos(x << 4, min.getY(), z << 4));
                if (session.kingdoms.territory(land).isPresent()) {
                    throw new IllegalStateException("The construction footprint crosses claimed territory.");
                }
            }
        }
    }

    private static boolean near(CommandSourceStack source, BlockPos site) {
        return source.getPosition().distanceToSqr(Vec3.atCenterOf(site)) <= MAX_SITE_DISTANCE_SQUARED;
    }

    private static List<UUID> ids(List<Villager> villagers) {
        return villagers.stream().map(Villager::getUUID).toList();
    }

    private static void appointHeir(Session session, CommandSourceStack source) {
        Villager heir = nearest(source, Villager.class, 8);
        var summary = session.settlements.appointSuccessor(source.getLevel(),
                BlockPos.containing(source.getPosition()), heir);
        say(source, "Selected a successor for " + summary.realmName() + ".");
    }

    private static void inspect(Session session, CommandSourceStack source) {
        var settlement = session.settlements.settlementAt(source.getLevel(), BlockPos.containing(source.getPosition()));
        settlement.ifPresentOrElse(summary -> say(source, summary.realmName() + " · " + summary.province()
                        + " · " + summary.population() + " citizens · " + summary.guards() + " guards · "
                        + summary.golems() + " golems · " + (summary.occupied() ? "occupied" :
                        summary.ruler() == null ? "vacant throne" : "sovereign")),
                () -> say(source, "No recorded settlement at your position."));
        var golem = nearby(source, IronGolem.class, 8);
        if (golem != null) {
            say(source, GolemController.inspect(golem));
        }
    }

    private static void capture(Session session, CommandSourceStack source) {
        if (!Settings.current().capture()) {
            throw new IllegalStateException("Territory capture is disabled.");
        }
        BlockPos point = session.settlements.startConquest(player(source), session.time());
        say(source, "Hold the throne at " + point.toShortString() + " to take the settlement.");
    }

    private static void repair(Session session, CommandSourceStack source) {
        var golem = nearest(source, IronGolem.class, 8);
        if (!GolemController.repair(golem)) {
            throw new IllegalStateException("Repair requires an assigned Iron Golem that is below full health.");
        }
        say(source, "Repair requested. " + GolemController.inspect(golem));
    }

    private static void link(Session session, CommandSourceStack source, BlockPos block) {
        var level = source.getLevel();
        if (source.getPosition().distanceToSqr(Vec3.atCenterOf(block)) > 8 * 8
                || level.getChunkSource().getChunkNow(block.getX() >> 4, block.getZ() >> 4) == null) {
            throw new IllegalStateException("Select a loaded smithing block within eight blocks.");
        }
        var owner = player(source);
        Vec3 station = Vec3.atCenterOf(block);
        Villager smith = level.getEntitiesOfClass(Villager.class, new AABB(block).inflate(8), villager ->
                        villager.isAlive() && !villager.isBaby() && GolemSupport.isRepairSmith(villager)
                                && villager.distanceToSqr(station) <= 8 * 8
                                && session.kingdoms.citizenOwner(villager.getUUID()).filter(owner.getUUID()::equals).isPresent())
                .stream().min(Comparator.comparingDouble(villager -> villager.distanceToSqr(station))).orElse(null);
        if (smith == null) {
            throw new IllegalStateException("Recruit an adult armorer, toolsmith or weaponsmith near the forge first.");
        }
        session.settlements.linkGolem(owner, nearest(source, IronGolem.class, 8), smith, block);
        say(source, "Linked the Iron Golem to the smith and repair station.");
    }

    private static <T extends LivingEntity> T nearest(CommandSourceStack source, Class<T> type, int range) {
        T found = nearby(source, type, range);
        if (found == null) {
            throw new IllegalStateException("No eligible entity of that type is nearby.");
        }
        return found;
    }

    private static <T extends LivingEntity> T nearby(CommandSourceStack source, Class<T> type, int range) {
        Vec3 position = source.getPosition();
        return source.getLevel().getEntitiesOfClass(type, new AABB(BlockPos.containing(position)).inflate(range),
                        entity -> entity.isAlive() && entity.distanceToSqr(position) <= range * range).stream()
                .min(Comparator.comparingDouble(entity -> entity.distanceToSqr(position))).orElse(null);
    }

    private static ServerPlayer player(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            throw new IllegalStateException("This command requires an in-game player.");
        }
        return player;
    }

    private int run(CommandContext<CommandSourceStack> context, Action action) {
        var source = context.getSource();
        var session = current.get();
        if (session == null || session.server != source.getServer()) {
            source.sendFailure(Component.literal("Kingdom data unavailable. See the server log."));
            return 0;
        }
        try {
            action.execute(session, source);
            return 1;
        } catch (IllegalArgumentException | IllegalStateException ex) {
            source.sendFailure(Component.literal(ex.getMessage()));
            return 0;
        }
    }

    private static void say(CommandSourceStack source, String message) {
        source.sendSuccess(() -> Component.literal(message), false);
    }
}
