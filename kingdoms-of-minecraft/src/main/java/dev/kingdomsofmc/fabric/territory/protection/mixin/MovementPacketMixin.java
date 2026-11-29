package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class MovementPacketMixin {
    @Inject(method = "handlePlayerPositionChange", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"), cancellable = true)
    private void kingdoms$walk(double x, double y, double z, float yaw, float pitch, boolean onGround,
                              boolean horizontalCollision, CallbackInfo callback) {
        ServerGamePacketListenerImpl connection = (ServerGamePacketListenerImpl) (Object) this;
        ServerPlayer player = connection.getPlayer();
        Vec3 to = new Vec3(x, y, z);
        if (!TerritoryProtection.allowsMovement(player.level(), player, to)) {
            TerritoryProtection.inform(player);
            connection.teleport(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
            callback.cancel();
        }
    }

    @Inject(method = "handleMoveVehicle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"), cancellable = true)
    private void kingdoms$drive(ServerboundMoveVehiclePacket packet, CallbackInfo callback) {
        ServerGamePacketListenerImpl connection = (ServerGamePacketListenerImpl) (Object) this;
        ServerPlayer player = connection.getPlayer();
        Entity vehicle = player.getRootVehicle();
        if (!TerritoryProtection.allowsMovement(player.level(), vehicle, packet.movingTo().position())) {
            TerritoryProtection.inform(player);
            connection.send(ClientboundMoveVehiclePacket.fromEntity(vehicle));
            callback.cancel();
        }
    }
}
