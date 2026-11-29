package dev.kingdomsofmc.fabric.territory.gate;

/** Staffing and siege timings for the realm's physical gates. */
public record GateOptions(int guardsPerGate, int captureSeconds, int accessSeconds, int threatRadius,
                          boolean closeWhenThreatened) {
    public GateOptions {
        if (guardsPerGate < 2 || guardsPerGate > 8 || captureSeconds < 5 || captureSeconds > 300
                || accessSeconds < 10 || accessSeconds > 600 || threatRadius < 4 || threatRadius > 24) {
            throw new IllegalArgumentException("Gate staffing, siege timing or threat radius is out of range.");
        }
    }

    public static GateOptions defaults() {
        return new GateOptions(2, 25, 90, 12, true);
    }
}
