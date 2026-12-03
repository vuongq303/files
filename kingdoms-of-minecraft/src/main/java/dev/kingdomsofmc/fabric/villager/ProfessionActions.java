package dev.kingdomsofmc.fabric.villager;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Optional;

/** Transient visual cues published by the server work that actually performed an action. */
public final class ProfessionActions {
    public static final int BUILDER_RECOVERY_TICKS = 6;

    private static final StreamCodec<io.netty.buffer.ByteBuf, WorkCue> STREAM = StreamCodec.composite(
            ByteBufCodecs.VAR_INT.map(Action::byId, Action::ordinal), WorkCue::action,
            ByteBufCodecs.VAR_LONG, WorkCue::startedAt, ByteBufCodecs.VAR_LONG, WorkCue::expiresAt,
            ByteBufCodecs.idMapper(BuiltInRegistries.ITEM), WorkCue::prop,
            BlockPos.STREAM_CODEC.apply(ByteBufCodecs::optional), WorkCue::workSite, WorkCue::new);
    private static final AttachmentType<Sequence> CUE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "profession_action"), builder -> builder.syncWith(
                    StreamCodec.composite(STREAM, Sequence::first, STREAM.apply(ByteBufCodecs::optional), Sequence::second, Sequence::new),
                    AttachmentSyncPredicate.all()));

    public enum Action {
        BUILD, CHOP, PLANT_TREE, MINE, SOW, HARVEST, SMITH, CAST_ROD, REEL_ROD, AIM_BOW, FIRE_BOW, WORK,
        BUILD_CLEAR, BUILD_PLACE;

        private static final Action[] BY_ID = values();

        public boolean construction() {
            return this == BUILD || this == BUILD_CLEAR || this == BUILD_PLACE;
        }

        private static Action byId(int id) {
            if (id < 0 || id >= BY_ID.length) throw new IllegalArgumentException("Unknown profession action: " + id);
            return BY_ID[id];
        }
    }

    public record WorkCue(Action action, long startedAt, long expiresAt, Item prop, Optional<BlockPos> workSite) {
        private WorkCue(Action action, long startedAt, long expiresAt) {
            this(action, startedAt, expiresAt, Items.AIR, Optional.empty());
        }

        public BlockPos target() {
            return workSite.orElse(null);
        }
    }
    private record Sequence(WorkCue first, Optional<WorkCue> second) {}

    private ProfessionActions() {}

    public static void initialize() {}

    public static WorkCue cue(Villager villager) {
        var sequence = ((AttachmentTarget) villager).getAttached(CUE);
        if (sequence == null) return null;
        long now = villager.level().getGameTime();
        if (now < sequence.first().expiresAt()) return sequence.first();
        return sequence.second().filter(cue -> now < cue.expiresAt()).orElse(null);
    }

    public static void play(Villager worker, Action action, int ticks) {
        if (ticks <= 0 || !(worker.level() instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        var attachments = (AttachmentTarget) worker;
        var previous = cue(worker);
        if (previous != null && previous.action() == action && previous.expiresAt() - now >= 8) return;
        long start = previous != null && previous.action() == action && now < previous.expiresAt() ? previous.startedAt() : now;
        var next = new Sequence(new WorkCue(action, start, now + ticks), Optional.empty());
        if (!next.equals(attachments.getAttached(CUE))) attachments.setAttached(CUE, next);
    }

    public static Item builderBreakingItem(BlockState state) {
        if (state.is(BlockTags.LEAVES) || state.is(BlockTags.WOOL) || state.is(BlockTags.WOOL_CARPETS)
                || state.is(Blocks.VINE) || state.is(Blocks.GLOW_LICHEN) || state.is(Blocks.COBWEB)
                || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.TALL_GRASS) || state.is(Blocks.FERN)
                || state.is(Blocks.LARGE_FERN)) {
            return Items.SHEARS;
        }
        if (state.is(BlockTags.MINEABLE_WITH_SHOVEL)) return Items.IRON_SHOVEL;
        if (state.is(BlockTags.MINEABLE_WITH_AXE)) return Items.IRON_AXE;
        if (state.is(BlockTags.MINEABLE_WITH_PICKAXE)) return Items.IRON_PICKAXE;
        return Items.AIR;
    }

    public static void playBuildStroke(Villager worker, Action action, int impactTicks, BlockPos target, Item prop) {
        if (!(worker.level() instanceof ServerLevel level) || impactTicks <= 0) return;
        long now = level.getGameTime();
        publishBuildCue(worker, new WorkCue(action, now, now + impactTicks + BUILDER_RECOVERY_TICKS,
                prop, Optional.of(target.immutable())));
    }

    public static void playBuildImpact(Villager worker, Action action, BlockPos target, Item prop) {
        if (!(worker.level() instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        // The renderer always puts the visual prop in the right hand, including for left-handed villagers.
        var hand = worker.getMainArm() == HumanoidArm.RIGHT ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        worker.swing(hand, SwingAnimation.DEFAULT);
        var previous = cue(worker);
        if (previous != null && previous.action() == action && previous.prop() == prop && target.equals(previous.target())
                && previous.expiresAt() - BUILDER_RECOVERY_TICKS == now) return;
        publishBuildCue(worker, new WorkCue(action, now, now + BUILDER_RECOVERY_TICKS,
                prop, Optional.of(target.immutable())));
    }

    private static void publishBuildCue(Villager worker, WorkCue cue) {
        var next = new Sequence(cue, Optional.empty());
        var attachments = (AttachmentTarget) worker;
        if (!next.equals(attachments.getAttached(CUE))) attachments.setAttached(CUE, next);
    }

    public static void harvestAndSow(Villager worker) {
        playPair(worker, Action.HARVEST, 12, Action.SOW, 12);
    }

    public static void playPair(Villager worker, Action first, int firstTicks, Action second, int secondTicks) {
        if (!(worker.level() instanceof ServerLevel level)) return;
        long start = level.getGameTime();
        long transition = start + firstTicks;
        ((AttachmentTarget) worker).setAttached(CUE, new Sequence(new WorkCue(first, start, transition),
                Optional.of(new WorkCue(second, transition, transition + secondTicks))));
    }

    public static void stop(Villager worker) {
        if (worker.level() instanceof ServerLevel && ((AttachmentTarget) worker).hasAttached(CUE)) {
            ((AttachmentTarget) worker).removeAttached(CUE);
        }
    }
}
