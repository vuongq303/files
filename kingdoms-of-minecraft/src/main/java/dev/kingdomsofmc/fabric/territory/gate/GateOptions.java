package dev.kingdomsofmc.fabric.territory.gate;

/** Staffing and alert settings for the realm's physical gates. */
public record GateOptions(int guardsPerGate, int threatRadius,
                          boolean closeWhenThreatened) {
    public GateOptions {
        if (guardsPerGate < 2 || guardsPerGate > 8 || threatRadius < 4 || threatRadius > 24) {
            throw new IllegalArgumentException("Gate staffing or threat radius is out of range.");
        }
    }

    public static GateOptions defaults() {
        return new GateOptions(2, 12, true);
    }
}
