package dev.kingdomsofmc.gametest;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.registries.RegisterEvent;

@Mod(KingdomSmoke.MOD_ID)
public final class KingdomSmoke {
    public static final String MOD_ID = "kingdoms_game_test";

    public KingdomSmoke(IEventBus bus) {
        bus.addListener(this::registerTests);
    }

    private void registerTests(RegisterEvent event) {
        event.register(Registries.TEST_FUNCTION, id("smoke_command"), () -> KingdomSmoke::testCommands);
        event.register(Registries.TEST_FUNCTION, id("smoke_zombie"), () -> KingdomSmoke::testZombie);
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    private static void testCommands(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var dispatcher = server.getCommands().getDispatcher();
        helper.assertTrue(dispatcher.getRoot().getChild("kingdom") != null, "Kingdom command is registered");
        var player = helper.makeMockServerPlayerInLevel();
        player.snapTo(at(helper, 1, 1));
        var source = player.createCommandSourceStack().withSuppressedOutput();
        String name = "Smoke" + player.getUUID().toString().substring(0, 8);

        try {
            helper.assertValueEqual(dispatcher.execute("kingdom info", source), 0, "A fresh player has no kingdom");
            helper.assertValueEqual(dispatcher.execute("kingdom create " + name, source), 1, "A player can create a kingdom");
            helper.assertValueEqual(dispatcher.execute("kingdom info", source), 1, "Kingdom info is available");
            helper.assertValueEqual(dispatcher.execute("kingdom claim", source), 1, "An owner can claim their current chunk");
            helper.assertValueEqual(dispatcher.execute("kingdom create Duplicate", source), 0, "An owner can only have one kingdom");
            helper.assertValueEqual(dispatcher.execute("kingdom disband confirm", source), 1, "An owner can disband their kingdom");
            helper.assertValueEqual(dispatcher.execute("kingdom info", source), 0, "The kingdom was removed");
        } catch (CommandSyntaxException failure) {
            throw helper.assertionException("Kingdom command syntax: %s", failure.toString());
        }
        helper.succeed();
    }

    private static void testZombie(GameTestHelper helper) {
        var level = helper.getLevel();
        var zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        var alreadyArmed = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        if (zombie == null || alreadyArmed == null) {
            throw helper.assertionException("Could not create vanilla zombies");
        }

        zombie.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        zombie.snapTo(at(helper, 0, 1));
        helper.assertTrue(level.addFreshEntity(zombie), "The unarmed zombie joined the level");
        ItemStack held = zombie.getMainHandItem();
        helper.assertTrue(held.is(ItemTags.SWORDS) || held.is(ItemTags.AXES), "An unarmed zombie receives a melee weapon");
        helper.assertTrue(zombie.getDropChances().byEquipment(EquipmentSlot.MAINHAND) == 0.0F,
                "A mod-issued weapon does not drop as loot");

        alreadyArmed.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.GOLDEN_SWORD));
        alreadyArmed.snapTo(at(helper, 2, 1));
        helper.assertTrue(level.addFreshEntity(alreadyArmed), "The armed zombie joined the level");
        helper.assertTrue(alreadyArmed.getMainHandItem().is(Items.GOLDEN_SWORD), "Existing valid weapons are preserved");
        helper.succeed();
    }

    private static Vec3 at(GameTestHelper helper, int x, int z) {
        return Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(x, 1, z)));
    }
}
