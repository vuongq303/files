package dev.kingdomsofmc.fabric.management.net;

import io.netty.handler.codec.DecoderException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Server-authored display geometry. A preview never places a block on either side. */
public record BlueprintVisuals(UUID session, Identifier design, Mode mode, BlockPos origin,
                               boolean valid, Map<BlockPos, BlockState> blocks) implements CustomPacketPayload {
    private static final int MAX_BLOCKS = 160_000;
    private static final Mode[] MODES = Mode.values();
    public static final Type<BlueprintVisuals> TYPE = new Type<>(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "blueprint_visual_v1"));
    private static final StreamCodec<RegistryFriendlyByteBuf, BlueprintVisuals> CODEC =
            StreamCodec.ofMember(BlueprintVisuals::write, BlueprintVisuals::read);

    public enum Mode { THUMBNAIL, PLACEMENT, CLEAR }

    public BlueprintVisuals {
        if (blocks.size() > MAX_BLOCKS) throw new IllegalArgumentException("Blueprint visual is too large");
        blocks = Map.copyOf(blocks);
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().registerLarge(TYPE, CODEC, 2_097_152);
    }

    @Override public Type<BlueprintVisuals> type() { return TYPE; }

    private static BlueprintVisuals read(RegistryFriendlyByteBuf buffer) {
        UUID session = buffer.readUUID();
        var id = buffer.readIdentifier();
        int mode = buffer.readUnsignedByte();
        if (mode >= MODES.length) throw new DecoderException("Invalid blueprint visual mode");
        var origin = buffer.readBlockPos();
        boolean valid = buffer.readBoolean();
        int length = buffer.readVarInt();
        if (length < 0 || length > MAX_BLOCKS) throw new DecoderException("Invalid blueprint visual length");
        var result = new HashMap<BlockPos, BlockState>();
        for (int index = 0; index < length; index++) {
            var pos = buffer.readBlockPos();
            if (Math.abs(pos.getX()) > 512 || Math.abs(pos.getY()) > 512 || Math.abs(pos.getZ()) > 512) {
                throw new DecoderException("Invalid blueprint visual coordinate");
            }
            result.put(pos, Block.stateById(buffer.readVarInt()));
        }
        return new BlueprintVisuals(session, id, MODES[mode], origin, valid, result);
    }

    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeUUID(session);
        buffer.writeIdentifier(design);
        buffer.writeByte(mode.ordinal());
        buffer.writeBlockPos(origin);
        buffer.writeBoolean(valid);
        buffer.writeVarInt(blocks.size());
        for (var entry : blocks.entrySet()) {
            buffer.writeBlockPos(entry.getKey());
            buffer.writeVarInt(Block.getId(entry.getValue()));
        }
    }
}
