package dev.kingdomsofmc.simulation;

import java.util.Arrays;
import java.util.UUID;

public final class RosterBenchmark {
    public static void main(String[] args) {
        NpcRoster roster = new NpcRoster();
        int population = 2048;
        for (int i = 0; i < population; i++) {
            UUID id = new UUID(123, i);
            roster.register(id, null, true);
            if (i % 4 == 0) {
                roster.train(id, NpcRoster.Role.GUARD, 0, 168000);
            }
        }
        int warmups = 1000;
        long[] times = new long[5000];
        for (int i = 1; i <= warmups + times.length; i++) {
            long start = System.nanoTime();
            roster.advance(i * 20L);
            long elapsed = System.nanoTime() - start;
            if (i > warmups) {
                times[i - warmups - 1] = elapsed;
            }
        }
        Arrays.sort(times);
        System.out.printf("profiles=%d active_training=%d iterations=%d median_ms=%.3f p95_ms=%.3f max_ms=%.3f age=%d%n",
                population, population / 4, times.length, times[times.length / 2] / 1e6,
                times[times.length * 95 / 100] / 1e6, times[times.length - 1] / 1e6,
                roster.find(new UUID(123, 0)).orElseThrow().ageTicks());
    }
}
