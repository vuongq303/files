package dev.kingdomsofmc.simulation;

import dev.kingdomsofmc.simulation.NpcRoster.Profile;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import dev.kingdomsofmc.simulation.NpcRoster.Stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;

public final class NpcRosterTest {
    private static final UUID FEMALE = new UUID(0, 2);
    private static final UUID MALE = new UUID(0, 3);
    private static final UUID CHILD = new UUID(0, 4);

    public static void main(String[] args) throws Exception {
        exerciseMaturation();
        exerciseTraining();
        exerciseFamily();
        exercisePersistence();
        exerciseLegacyNameMigration();
        exerciseLimits();
        System.out.println("NpcRosterTest passed: maturation, training, family, persistence, name migration, and capacity");
    }

    private static void exerciseMaturation() throws Exception {
        NpcRoster roster = new NpcRoster();
        roster.advance(1);
        require(roster.register(CHILD, null, false).stage() == Stage.NEWBORN, "A baby starts as a newborn");
        expect(IllegalStateException.class, () -> roster.assign(CHILD, Role.FARMER));
        roster.advance(2_401);
        require(profile(roster, CHILD).stage() == Stage.CHILD, "Newborn ages into childhood");
        roster.advance(14_401);
        require(profile(roster, CHILD).stage() == Stage.ADOLESCENT, "Child ages into adolescence");
        roster.advance(24_001);
        require(profile(roster, CHILD).stage() == Stage.ADULT, "Adolescent ages into adulthood");
        require(roster.assign(CHILD, Role.FARMER).role() == Role.FARMER, "Adults can hold professions");
        roster.advance(4_800_001);
        require(profile(roster, CHILD).stage() == Stage.ELDER, "Adults age into elders");
    }

    private static void exerciseTraining() throws Exception {
        NpcRoster roster = new NpcRoster();
        roster.register(MALE, "Arin Alder", true);
        expect(IllegalArgumentException.class, () -> roster.assign(MALE, Role.INFANTRY));
        expect(IllegalArgumentException.class, () -> roster.train(MALE, Role.BUILDER, 10, 100));
        Profile recruit = roster.train(MALE, Role.ARCHER, 10, 100);
        require(recruit.training().remainingTicks() == 100 && recruit.role() == Role.CIVILIAN,
                "Training leaves the current role active");
        expect(IllegalStateException.class, () -> roster.train(MALE, Role.GUARD, 10, 100));
        roster.advance(109);
        require(profile(roster, MALE).role() == Role.CIVILIAN, "Training has no early completion");
        roster.advance(110);
        Profile soldier = profile(roster, MALE);
        require(soldier.role() == Role.ARCHER && soldier.training() == null, "Training sets the chosen role");
        require(soldier.experience() == 25 && soldier.morale() == 73, "Training awards experience and morale");
        require(roster.addExperience(MALE, 75).level() == 2, "Accumulated experience increases the level");
    }

    private static void exerciseFamily() throws Exception {
        NpcRoster roster = new NpcRoster();
        roster.advance(1);
        roster.register(MALE, null, true);
        roster.register(FEMALE, "Mai Lê", true);
        expect(IllegalStateException.class, () -> roster.registerChild(CHILD, null, MALE, FEMALE));
        roster.linkPartners(MALE, FEMALE);
        require(profile(roster, MALE).partner().equals(FEMALE), "Family links are reciprocal");
        Profile child = roster.registerChild(CHILD, null, MALE, FEMALE);
        require(child.stage() == Stage.NEWBORN && child.mother().equals(FEMALE) && child.father().equals(MALE),
                "Child records both parents");
        expect(IllegalStateException.class, () -> roster.registerChild(new UUID(0, 5), null, MALE, FEMALE));
        roster.advance(72_001);
        roster.registerChild(new UUID(0, 5), null, MALE, FEMALE);
        require(roster.remove(FEMALE) && profile(roster, MALE).partner() == null, "Removal clears the partner link");
        require(profile(roster, CHILD).mother().equals(FEMALE), "Ancestry survives parent removal");
    }

    private static void exercisePersistence() throws Exception {
        Path temp = Files.createTempDirectory("kingdoms-roster-test-");
        try {
            Path path = temp.resolve("roster.dat");
            NpcRoster roster = NpcRoster.load(path);
            require(roster.all().isEmpty(), "Missing file starts a new roster");
            roster.register(MALE, "Trần Minh", true);
            roster.register(FEMALE, "Mai Lê", true);
            roster.linkPartners(MALE, FEMALE);
            roster.assign(MALE, Role.BUILDER);
            roster.addExperience(MALE, 30);
            roster.assign(FEMALE, Role.FARMER);
            roster.train(MALE, Role.GUARD, 50, 40);
            NpcRoster.Snapshot snapshot = roster.takeSnapshot();
            require(!roster.dirty(), "Taking a snapshot clears the pending write");
            roster.advance(60);
            require(roster.dirty() && snapshot.profiles().getFirst().training().remainingTicks() == 40,
                    "Snapshots preserve the captured state as the roster advances");
            roster.releaseBuilder(MALE);
            roster.releaseBuilder(FEMALE);
            Profile formerBuilder = profile(roster, MALE);
            require(formerBuilder.role() == Role.CIVILIAN && formerBuilder.partner().equals(FEMALE)
                            && formerBuilder.experience() == 30 && formerBuilder.training().remainingTicks() == 30
                            && profile(roster, FEMALE).role() == Role.FARMER,
                    "An excess builder keeps training, experience and family while other occupations stay intact");
            snapshot.save(path);
            roster.save(path);
            NpcRoster reloaded = NpcRoster.load(path);
            require(!reloaded.dirty() && reloaded.all().equals(roster.all()), "Roster round trips exactly");
            reloaded.advance(80);
            require(profile(reloaded, MALE).training().remainingTicks() == 10, "Elapsed ticks resume on reload");
            reloaded.advance(10);
            require(profile(reloaded, MALE).training().remainingTicks() == 10, "Clock rollback does not award training");
            reloaded.advance(20);
            require(profile(reloaded, MALE).role() == Role.GUARD, "Training finishes after a clock rebase");

            Path backup = temp.resolve("roster.dat.bak");
            NpcRoster previous = NpcRoster.loadBackup(path);
            require(previous.all().equals(snapshot.profiles()), "Backup holds the prior generation");
            byte[] corrupt = Files.readAllBytes(path);
            corrupt[25] ^= (byte) 0x40;
            Files.write(path, corrupt);
            expect(IOException.class, () -> NpcRoster.load(path));
            expect(IOException.class, () -> reloaded.save(path));
            require(NpcRoster.load(backup).all().equals(snapshot.profiles()), "Invalid primary cannot replace backup");
            Files.delete(path);
            expect(IOException.class, () -> NpcRoster.load(path));
            expect(IOException.class, () -> reloaded.save(path));
        } finally {
            try (var files = Files.walk(temp)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(file);
                }
            }
        }
    }

    private static void exerciseLegacyNameMigration() throws Exception {
        Path folder = Files.createTempDirectory("kingdoms-unnamed-villagers-");
        try {
            Path path = folder.resolve("roster.dat");
            NpcRoster roster = new NpcRoster();
            roster.register(MALE, NpcRoster.legacyGeneratedName(MALE), true);
            roster.register(FEMALE, "Player-assigned", true);
            roster.linkPartners(MALE, FEMALE);
            require(roster.registerChild(CHILD, null, MALE, FEMALE).name().isEmpty(),
                    "New villagers are unnamed");
            roster.save(path);

            NpcRoster loaded = NpcRoster.load(path);
            require(profile(loaded, MALE).name().isEmpty(), "Legacy generated names are removed");
            require(profile(loaded, FEMALE).name().equals("Player-assigned"),
                    "Legacy custom data is preserved without generating a personal name");
            require(profile(loaded, MALE).partner().equals(FEMALE)
                            && profile(loaded, CHILD).mother().equals(FEMALE)
                            && profile(loaded, CHILD).father().equals(MALE),
                    "Migration preserves family identities");
        } finally {
            try (var files = Files.walk(folder)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(file);
                }
            }
        }
    }

    private static void exerciseLimits() throws Exception {
        NpcRoster roster = new NpcRoster();
        expect(IllegalArgumentException.class, () -> roster.register(MALE, "Invalid\nName", true));
        expect(IllegalArgumentException.class, () -> roster.advance(-1));
        for (int i = 0; i < NpcRoster.MAX_PROFILES; i++) {
            roster.register(new UUID(1, i), null, true);
        }
        expect(IllegalStateException.class, () -> roster.register(MALE, null, true));
        require(roster.remove(new UUID(1, 0)), "Removal frees capacity");
        require(roster.register(MALE, "Arin", true).name().equals("Arin"), "Vacant capacity can be reused");
        require(roster.register(MALE, "Other", false).name().equals("Arin"), "Repeated UUID preserves the profile");
    }

    private static Profile profile(NpcRoster roster, UUID id) {
        return roster.find(id).orElseThrow();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void expect(Class<? extends Exception> type, CheckedAction operation) throws Exception {
        try {
            operation.run();
        } catch (Exception exception) {
            if (type.isInstance(exception)) {
                return;
            }
            throw exception;
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }

    @FunctionalInterface
    private interface CheckedAction {
        void run() throws Exception;
    }
}
