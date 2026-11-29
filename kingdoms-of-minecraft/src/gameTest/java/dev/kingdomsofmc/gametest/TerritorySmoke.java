package dev.kingdomsofmc.gametest;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBackendChecks;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityTypes;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class TerritorySmoke {
    @GameTest
    public void exactGeometryAndLegacyClaims(GameTestHelper test) {
        TerritoryBackendChecks.geometryAndConquest();
        var level = test.getLevel();
        var point = test.absolutePos(new BlockPos(1, 1, 1));
        TerritoryService.validateDimension(level, TerritoryBounds.between(level.dimension().identifier(), point,
                point.offset(3, 5, 3), true));
        try {
            TerritoryService.validateDimension(level, TerritoryBounds.between(
                    Identifier.parse("minecraft:the_nether"), point, point.offset(3, 5, 3), true));
            throw test.assertionException("A request from the wrong dimension was accepted.");
        } catch (IllegalArgumentException expected) {
            test.succeed();
        }
    }

    @GameTest
    public void ranksAndVisitorSecurity(GameTestHelper test) {
        TerritoryBackendChecks.accessAndRanks();
        test.succeed();
    }

    @GameTest
    public void nativeNpcVisitorSecurity(GameTestHelper test) {
        var level = test.getLevel();
        var kingdoms = new Kingdoms();
        var territories = new TerritoryService(kingdoms, new NpcRoster());
        UUID owner = UUID.randomUUID();
        UUID foreign = UUID.randomUUID();
        UUID gate = UUID.randomUUID();
        var atGate = test.absolutePos(new BlockPos(4, 2, 4));
        var territory = territories.found(level, owner, "Market", "Market", TerritoryBounds.between(
                level.dimension().identifier(), atGate, atGate.offset(7, 0, 7), false), RealmStyle.DEFAULT);
        var zone = TerritoryBounds.between(level.dimension().identifier(), atGate, atGate.offset(2, 0, 2), false);
        var villager = test.spawn(EntityTypes.VILLAGER, new BlockPos(3, 2, 4));
        var outsider = test.spawn(EntityTypes.VILLAGER, new BlockPos(3, 2, 5));
        var hostile = test.spawn(EntityTypes.ZOMBIE, new BlockPos(3, 2, 6));
        kingdoms.create(foreign, "Foreign");
        territories.setNpcIdentity(actor -> actor == villager
                ? Optional.of(new TerritoryService.NpcIdentity(foreign, Rank.COPPER)) : Optional.empty());

        territories.issuePermit(owner, villager.getUUID(), territory.id(), gate, zone, Set.of(Permission.ENTER), 60);
        territories.issuePermit(owner, hostile.getUUID(), territory.id(), gate, zone, Set.of(Permission.ENTER), 60);
        test.assertTrue(!territories.mayVisit(villager, territory, atGate), "An issued permit alone does not admit the villager");
        test.assertTrue(!territories.admitAtGate(outsider, territory, gate, atGate)
                && !territories.admitAtGate(hostile, territory, gate, atGate)
                && !territories.admitAtGate(villager, territory, UUID.randomUUID(), atGate), "Wrong UUID, hostile mob and wrong gate are denied");
        test.assertTrue(territories.admitAtGate(villager, territory, gate, atGate)
                && territories.mayVisit(villager, territory, atGate)
                && !territories.belongsTo(villager, territory)
                && !territories.mayVisit(villager, territory, atGate.offset(3, 0, 0)), "NPC admission is confined to the issued visitor zone");
        kingdoms.war(owner, "foreign");
        test.assertTrue(!territories.mayVisit(villager, territory, atGate)
                && !territories.admitAtGate(villager, territory, gate, atGate), "War cancels a native NPC visit immediately");
        test.succeed();
    }

    @GameTest
    public void legacyMigrationAndTerritoryRecovery(GameTestHelper test) throws IOException {
        TerritoryBackendChecks.persistenceAndMigration();
        test.succeed();
    }
}
