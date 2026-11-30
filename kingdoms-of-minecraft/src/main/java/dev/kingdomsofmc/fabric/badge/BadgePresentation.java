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
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** Render data derived from the server's credential store on load and when authority changes. */
public final class BadgePresentation {
    public record Appearance(Rank rank, int tint, String icon) {}

    private static final Rank[] RANKS = Rank.values();
    private static final List<String> ICON_IDS = RealmStyle.ICONS.stream().sorted().toList();
    private static final StreamCodec<ByteBuf, Appearance> CODEC = StreamCodec.composite(
            ByteBufCodecs.idMapper((int id) -> RANKS[id], Rank::ordinal), Appearance::rank,
            ByteBufCodecs.RGB_COLOR, Appearance::tint,
            ByteBufCodecs.idMapper(ICON_IDS::get, ICON_IDS::indexOf), Appearance::icon,
            Appearance::new);

    private static final AttachmentType<Appearance> DISPLAY = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "badge_visual"),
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
        AttachmentTarget attachments = (AttachmentTarget) entity;
        Appearance shown = attachments.getAttached(DISPLAY);
        Badge badge = territory.badge(entity).orElse(null);
        if (badge != null && badge.active() && badge.holder().equals(entity.getUUID())) {
            RealmStyle style = territory.style(badge.realmId());
            int tint = 0xff000000 | style.color();
            if (shown == null || shown.rank() != badge.rank() || shown.tint() != tint || !shown.icon().equals(style.icon())) {
                attachments.setAttached(DISPLAY, new Appearance(badge.rank(), tint, style.icon()));
            }
        } else if (shown != null) {
            attachments.removeAttached(DISPLAY);
        }
    }
}
