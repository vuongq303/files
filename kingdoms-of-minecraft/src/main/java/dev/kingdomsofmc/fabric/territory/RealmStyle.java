package dev.kingdomsofmc.fabric.territory;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public record RealmStyle(int color, String icon) {
    public static final Set<String> ICONS = Set.of("shield", "crown", "sword", "tower", "star", "tree", "sun", "moon", "horse");
    public static final RealmStyle DEFAULT = new RealmStyle(0x38547a, "shield");

    public RealmStyle {
        icon = Objects.requireNonNull(icon, "icon").toLowerCase(Locale.ROOT);
        if (color < 0 || color > 0xffffff || !ICONS.contains(icon)) {
            throw new IllegalArgumentException("Invalid realm color or symbol.");
        }
    }
}
