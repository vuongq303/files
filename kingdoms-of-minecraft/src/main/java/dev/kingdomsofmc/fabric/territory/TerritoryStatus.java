package dev.kingdomsofmc.fabric.territory;

public enum TerritoryStatus {
    PEACE, ALERT, BLOCKADE, WAR, SIEGE, OCCUPATION;

    public boolean permitsVisitors() {
        return this == PEACE || this == ALERT;
    }
}
