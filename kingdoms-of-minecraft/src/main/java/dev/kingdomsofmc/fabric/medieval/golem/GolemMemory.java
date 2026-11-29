package dev.kingdomsofmc.fabric.medieval.golem;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/** Deadlines use the saved overworld game clock, which also follows dimension changes. */
record GolemMemory(long slamReady, long chargeReady, long guardianReady, long guardianUntil, boolean retreating) {
    static final GolemMemory INITIAL = new GolemMemory(0, 0, 0, 0, false);
    static final Codec<GolemMemory> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.LONG.optionalFieldOf("slam_ready", 0L).forGetter(GolemMemory::slamReady),
            Codec.LONG.optionalFieldOf("charge_ready", 0L).forGetter(GolemMemory::chargeReady),
            Codec.LONG.optionalFieldOf("guardian_ready", 0L).forGetter(GolemMemory::guardianReady),
            Codec.LONG.optionalFieldOf("guardian_until", 0L).forGetter(GolemMemory::guardianUntil),
            Codec.BOOL.optionalFieldOf("retreating", false).forGetter(GolemMemory::retreating)
    ).apply(instance, GolemMemory::new));

    GolemMemory slam(long ready) {
        return new GolemMemory(ready, chargeReady, guardianReady, guardianUntil, retreating);
    }

    GolemMemory charge(long ready) {
        return new GolemMemory(slamReady, ready, guardianReady, guardianUntil, retreating);
    }

    GolemMemory guardian(long ready, long durationEnd) {
        return new GolemMemory(slamReady, chargeReady, ready, durationEnd, retreating);
    }

    GolemMemory retreat(boolean value) {
        return new GolemMemory(slamReady, chargeReady, guardianReady, guardianUntil, value);
    }
}
