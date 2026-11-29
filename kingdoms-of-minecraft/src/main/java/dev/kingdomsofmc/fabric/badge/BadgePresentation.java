package dev.kingdomsofmc.fabric.badge;

import dev.kingdomsofmc.fabric.territory.Badge;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.UUID;

/** Render data derived from the server's credential store on load and when authority changes. */
public final class BadgePresentation {
    public record Appearance(UUID badgeId, UUID realmId, Rank rank, int color, String icon) {}

    private static final StreamCodec<ByteBuf, Appearance> CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, Appearance::badgeId,
            UUIDUtil.STREAM_CODEC, Appearance::realmId,
            ByteBufCodecs.STRING_UTF8.map(Rank::valueOf, Rank::name), Appearance::rank,
            ByteBufCodecs.INT, Appearance::color,
            ByteBufCodecs.STRING_UTF8, Appearance::icon,
            Appearance::new);

    private static final AttachmentType<Appearance> DISPLAY = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "badge_display"),
            builder -> builder.syncWith(CODEC, AttachmentSyncPredicate.all()));

    private BadgePresentation() {}

    public static void initialize() {}

    public static boolean supports(LivingEntity entity) {
        return entity instanceof Player || entity instanceof Villager || entity instanceof IronGolem;
    }

    public static @Nullable Appearance display(LivingEntity entity) {
        return ((AttachmentTarget) entity).getAttached(DISPLAY);
    }

    public static void refresh(LivingEntity entity, TerritoryService territory) {
        if (!(entity.level() instanceof ServerLevel) || !supports(entity)) {
            return;
        }
        Badge badge = territory.badge(entity).orElse(null);
        Appearance next = null;
        if (badge != null && badge.active() && badge.holder().equals(entity.getUUID())) {
            RealmStyle style = territory.style(badge.realmId());
            next = new Appearance(badge.id(), badge.realmId(), badge.rank(), style.color(), style.icon());
        }
        if (Objects.equals(next, display(entity))) {
            return;
        }
        AttachmentTarget attachments = (AttachmentTarget) entity;
        if (next == null) {
            attachments.removeAttached(DISPLAY);
        } else {
            attachments.setAttached(DISPLAY, next);
        }
    }
}
