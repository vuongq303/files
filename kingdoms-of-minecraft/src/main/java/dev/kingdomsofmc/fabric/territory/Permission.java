package dev.kingdomsofmc.fabric.territory;

/** A rank permits delegation up to a ceiling. It never grants management authority by itself. */
public enum Permission {
    ENTER(Rank.COPPER, true, false),
    PASS_GATE(Rank.COPPER, true, false),
    INTERACT(Rank.COPPER, true, false),
    TRADE(Rank.COPPER, true, false),
    CONTAINER(Rank.GOLD, false, false),
    BUILD(Rank.EMERALD, false, false),
    RECRUIT(Rank.SILVER, false, false),
    TRAIN(Rank.GOLD, false, false),
    COMMAND_ARMY(Rank.GOLD, false, true),
    MANAGE_ECONOMY(Rank.GOLD, false, false),
    MANAGE_GATES(Rank.EMERALD, false, false),
    ISSUE_PERMITS(Rank.EMERALD, false, false),
    PROPOSE_ACCESS(Rank.GOLD, true, false),
    MANAGE_ACCESS(Rank.DIAMOND, false, false),
    MANAGE_BADGES(Rank.DIAMOND, false, false),
    MANAGE_MEMBERS(Rank.DIAMOND, false, false),
    MANAGE_TERRITORY(Rank.DIAMOND, false, false),
    /** Reads retired grants from old territory files. The member record discards them during loading. */
    @Deprecated
    MANAGE_DIPLOMACY(Rank.DIAMOND, false, false),
    MANAGE_ANIMALS(Rank.EMERALD, false, false);

    private final Rank minimumRank;
    private final boolean ordinary;
    private final boolean military;

    Permission(Rank minimumRank, boolean ordinary, boolean military) {
        this.minimumRank = minimumRank;
        this.ordinary = ordinary;
        this.military = military;
    }

    public Rank minimumRank() { return minimumRank; }
    public boolean ordinary() { return ordinary; }
    public boolean requiresMilitary() { return military; }
}
