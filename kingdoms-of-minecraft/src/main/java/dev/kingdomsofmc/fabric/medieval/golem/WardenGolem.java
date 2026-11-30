package dev.kingdomsofmc.fabric.medieval.golem;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.animal.golem.IronGolem;

/** The model and collision of an authorized kingdom guard derived from its existing ownership. */
public final class WardenGolem {
    public static final String NAME = "entity.kingdomsofmc.warden_golem";
    public static final float WIDTH = 1.9F;
    public static final float HEIGHT = 3.6744F;
    public static final float EYE_HEIGHT = 3.12F;
    public static final int DEATH_TICKS = 64;

    private static final AttachmentType<Boolean> WARDEN = AttachmentRegistry.create(id("warden_golem"), builder -> builder
            .syncWith(ByteBufCodecs.BOOL, AttachmentSyncPredicate.all()));
    private static final AttachmentType<AnimationCue> ANIMATION = AttachmentRegistry.create(id("warden_golem_animation"), builder -> builder
            .syncWith(StreamCodec.composite(ByteBufCodecs.VAR_INT.map(Animation::byId, Animation::ordinal), AnimationCue::animation,
                    ByteBufCodecs.VAR_LONG, AnimationCue::startedAt, AnimationCue::new), AttachmentSyncPredicate.all()));

    public enum Animation {
        ATTACK_1, ATTACK_2, SPECIAL;

        private static final Animation[] BY_ID = values();

        private static Animation byId(int id) {
            if (id < 0 || id >= BY_ID.length) throw new IllegalArgumentException("Unknown Warden Golem animation: " + id);
            return BY_ID[id];
        }
    }

    public record AnimationCue(Animation animation, long startedAt) {}

    private WardenGolem() {}

    static void initialize() {}

    public static boolean isWarden(IronGolem golem) {
        return ((AttachmentTarget) golem).getAttachedOrElse(WARDEN, false);
    }

    public static AnimationCue animation(IronGolem golem) {
        return ((AttachmentTarget) golem).getAttached(ANIMATION);
    }

    public static EntityDimensions dimensions(EntityDimensions original) {
        return new EntityDimensions(WIDTH, HEIGHT, EYE_HEIGHT, original.attachments(), false);
    }

    public static EntityDimensions shape() {
        return EntityDimensions.scalable(WIDTH, HEIGHT).withEyeHeight(EYE_HEIGHT);
    }

    static boolean update(IronGolem golem, boolean active) {
        if (active == isWarden(golem)) return false;
        var attachments = (AttachmentTarget) golem;
        if (active) attachments.setAttached(WARDEN, true);
        else {
            attachments.removeAttached(WARDEN);
            attachments.removeAttached(ANIMATION);
        }
        golem.refreshDimensions();
        return true;
    }

    public static void attack(IronGolem golem) {
        if (!isWarden(golem)) return;
        AnimationCue current = animation(golem);
        long now = golem.level().getGameTime();
        if (current != null && (now == current.startedAt()
                || current.animation() == Animation.SPECIAL && now >= current.startedAt() && now - current.startedAt() < 40)) return;
        Animation next = current != null && current.animation() == Animation.ATTACK_1 ? Animation.ATTACK_2 : Animation.ATTACK_1;
        ((AttachmentTarget) golem).setAttached(ANIMATION, new AnimationCue(next, now));
    }

    static void special(IronGolem golem) {
        if (isWarden(golem)) {
            ((AttachmentTarget) golem).setAttached(ANIMATION, new AnimationCue(Animation.SPECIAL, golem.level().getGameTime()));
        }
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("kingdomsofmc", path);
    }
}
