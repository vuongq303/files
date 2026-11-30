package dev.kingdomsofmc.fabric.territory.protection.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.kingdomsofmc.fabric.territory.protection.FriendlyFire;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;

@Mixin({AbstractBedBlock.class, RespawnAnchorBlock.class})
abstract class RespawnBlastOwnerMixin {
    @WrapMethod(method = "useWithoutItem")
    private InteractionResult kingdoms$respawnBlastOwner(BlockState state, Level level, BlockPos pos, Player player,
                                                        BlockHitResult hit, Operation<InteractionResult> original) {
        if (player instanceof ServerPlayer serverPlayer) {
            return FriendlyFire.withRespawnBlastOwner(serverPlayer, () -> original.call(state, level, pos, player, hit));
        }
        return original.call(state, level, pos, player, hit);
    }
}
