package dev.kingdomsofmc.fabric.territory;

public enum Rank {
    COPPER, SILVER, GOLD, EMERALD, DIAMOND, RUBY;

    public boolean isAtLeast(Rank required) { return ordinal() >= required.ordinal(); }
    public boolean outranks(Rank other) { return ordinal() > other.ordinal(); }
}
