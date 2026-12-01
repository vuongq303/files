package dev.kingdomsofmc.fabric;

import com.mojang.serialization.JsonOps;
import dev.kingdomsofmc.fabric.RealmProgression.MineResource;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Request;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.UUID;

public final class RealmProgressionSmoke {
    @GameTest
    public void commandStickSpendsRawExperienceAndPersistsLevel(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var session = KingdomsMod.active(server);
        var player = test.makeMockServerPlayerInLevel();
        UUID owner = player.getUUID();
        session.kingdoms.create(owner, "Progress" + owner.toString().substring(0, 6));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(CommandStick.ITEM));
        test.runBeforeTestEnd(() -> {
            session.progression.remove(owner);
            session.kingdoms.disband(owner);
            server.getPlayerList().remove(player);
        });
        int cost = RealmProgression.upgradeCost(1);
        player.giveExperiencePoints(cost + 9);
        var view = session.management.openView(player, null, false);
        var screen = session.management.update(player, view, Page.OVERVIEW);
        test.assertTrue(screen.sections().stream().filter(section -> section.page() == Page.OVERVIEW)
                        .flatMap(section -> section.rows().stream()).filter(row -> row.id().equals("1"))
                        .flatMap(row -> row.actions().stream()).anyMatch(action -> action.id().equals("upgrade_realm")),
                "The Command Stick displays the level and upgrade action");

        var request = new Request(view.token, view.revision, 1, "upgrade_realm", "1", List.of(), false);
        session.management.request(player, request);
        test.assertTrue(session.progression.level(owner) == 2 && RealmProgression.experiencePoints(player) == 9,
                "The player spends experience points across level boundaries and the realm gains one level");
        session.management.request(player, request);
        test.assertTrue(session.progression.level(owner) == 2 && RealmProgression.experiencePoints(player) == 9,
                "Replaying the upgrade leaves the account and realm unchanged");
        test.assertTrue(RealmProgression.unlocked(2).contains(MineResource.COAL)
                        && !RealmProgression.unlocked(2).contains(MineResource.IRON),
                "Miner resources use kingdom level independently of personal XP");

        var codec = RealmProgression.TYPE.codec();
        var restored = codec.parse(JsonOps.INSTANCE, codec.encodeStart(JsonOps.INSTANCE, session.progression).getOrThrow()).getOrThrow();
        test.assertTrue(restored.level(owner) == 2 && restored.level(UUID.randomUUID()) == 1,
                "Saved progression reloads by realm UUID and new realms start at one");
        test.succeed();
    }

    @GameTest
    public void levelCapAndInsufficientExperienceDoNotSpend(GameTestHelper test) {
        var player = test.makeMockServerPlayerInLevel();
        test.runBeforeTestEnd(() -> test.getLevel().getServer().getPlayerList().remove(player));
        var progress = new RealmProgression();
        var realm = UUID.randomUUID();
        player.setExperienceLevels(0);
        player.setExperiencePoints(0);
        try {
            progress.upgrade(player, realm);
            throw test.assertionException("An empty experience bar must not upgrade a kingdom");
        } catch (IllegalStateException expected) {
            test.assertTrue(progress.level(realm) == 1 && RealmProgression.experiencePoints(player) == 0,
                    "Failed upgrades preserve both balances");
        }
        int cost = 0;
        for (int level = 1; level < RealmProgression.MAX_LEVEL; level++) cost += RealmProgression.upgradeCost(level);
        player.giveExperiencePoints(cost + 60);
        long before = RealmProgression.experiencePoints(player);
        for (int level = 1; level < RealmProgression.MAX_LEVEL; level++) progress.upgrade(player, realm);
        test.assertTrue(progress.level(realm) == 30 && RealmProgression.experiencePoints(player) == before - cost,
                "The increasing cost adds up to the exact experience spent to level 30");
        test.assertTrue(RealmProgression.unlocked(30).size() == MineResource.values().length
                        && RealmProgression.productionAmount(MineResource.STONE, 30)
                        > RealmProgression.productionAmount(MineResource.STONE, 29),
                "Level 30 unlocks the full list and provides bonus yield");
        try {
            progress.upgrade(player, realm);
            throw test.assertionException("The upgrade cannot exceed level 30");
        } catch (IllegalStateException expected) {
            test.assertTrue(progress.level(realm) == 30 && RealmProgression.experiencePoints(player) == before - cost,
                    "An attempt above the cap leaves experience untouched");
        }
        test.succeed();
    }
}
