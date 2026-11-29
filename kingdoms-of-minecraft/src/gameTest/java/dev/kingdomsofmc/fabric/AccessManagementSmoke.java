package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Request;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.TerritoryService.AccessStatus;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

public final class AccessManagementSmoke {
    @GameTest
    public void contextGrantAndRevoke(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var player = test.makeMockServerPlayerInLevel();
        var midpoint = test.absolutePos(new BlockPos(3, 2, 3));
        player.snapTo(Vec3.atBottomCenterOf(midpoint));
        var visitor = test.spawn(EntityTypes.VILLAGER, new BlockPos(4, 2, 3));
        UUID actor = player.getUUID();
        var territory = session.territories.found(level, actor, "Access" + actor.toString().substring(0, 7), "Market",
                TerritoryBounds.between(level.dimension().identifier(), midpoint.offset(-2, 0, -2),
                        midpoint.offset(2, 0, 2), false), RealmStyle.DEFAULT);
        try {
            var temporary = AccessPages.targetActions(session, player, visitor).stream()
                    .filter(action -> action.id().equals("access_grant:temporary")).findFirst().orElseThrow();
            var grantRequest = new Request(UUID.randomUUID(), 1, 1, temporary.id(), visitor.getUUID().toString(),
                    List.of("300", "realm"), true);
            test.assertTrue(ManagementService.accepted(temporary, grantRequest), "Context offers a confirmed temporary access request");
            AccessPages.apply(session, player, grantRequest);
            test.assertTrue(session.territories.access(actor, visitor, territory.id()) == AccessStatus.TEMPORARY,
                    "The GUI mutation changes guard recognition immediately");
            var grant = session.territories.accessGrants(actor).getFirst();
            var page = AccessPages.section(session, player, 0);
            var revoke = page.rows().stream().filter(row -> row.id().equals(grant.id().toString())).findFirst()
                    .orElseThrow().actions().getFirst();
            var revokeRequest = new Request(UUID.randomUUID(), 2, 2, revoke.id(), grant.id().toString(), List.of(), true);
            AccessPages.apply(session, player, revokeRequest);
            test.assertTrue(session.territories.access(actor, visitor, territory.id()) == AccessStatus.UNAUTHORIZED
                    && visitor.blockPosition().equals(test.absolutePos(new BlockPos(4, 2, 3))),
                    "Revoking an access grant updates guards without moving the visitor");
        } finally {
            session.territories.removeRealm(actor);
            session.kingdoms.disband(actor);
            visitor.discard();
            level.getServer().getPlayerList().remove(player);
        }
        test.succeed();
    }
}
