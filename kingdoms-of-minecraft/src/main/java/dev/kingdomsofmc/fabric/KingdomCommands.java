package dev.kingdomsofmc.fabric;

import com.mojang.brigadier.CommandDispatcher;
import dev.kingdomsofmc.fabric.castle.Castles;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.Supplier;

import static net.minecraft.commands.Commands.literal;

/** Operator-only diagnostics and controlled structure maintenance. Gameplay uses the management panel. */
final class KingdomCommands {
    private KingdomCommands() { }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher, Supplier<Session> current) {
        dispatcher.register(literal("kingdom")
                .then(literal("debug").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(ctx -> {
                    Session session = current.get();
                    if (session == null) {
                        ctx.getSource().sendFailure(Component.literal("Kingdom data is unavailable."));
                        return 0;
                    }
                    ctx.getSource().sendSuccess(() -> Component.literal("Realms " + session.kingdoms.all().size()
                            + " · NPC profiles " + session.roster.all().size() + " · territory revision "
                            + session.territories.revision()), false);
                    return 1;
                }))
                .then(literal("castle").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(literal("place").executes(ctx -> {
                            if (!(ctx.getSource().getEntity() instanceof ServerPlayer player) || !Settings.current().castles()) {
                                ctx.getSource().sendFailure(Component.literal("Castle placement requires an in-game operator and enabled castles."));
                                return 0;
                            }
                            try {
                                var pos = Castles.place(player.level(), player.blockPosition().offset(2, 0, 2));
                                ctx.getSource().sendSuccess(() -> Component.literal("Castle control point " + pos.toShortString()), false);
                                return 1;
                            } catch (IllegalArgumentException | IllegalStateException error) {
                                ctx.getSource().sendFailure(Component.literal(error.getMessage()));
                                return 0;
                            }
                        }))));
    }
}
