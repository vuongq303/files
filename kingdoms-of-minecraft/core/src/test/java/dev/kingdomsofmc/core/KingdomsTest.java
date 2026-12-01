package dev.kingdomsofmc.core;

import dev.kingdomsofmc.core.Kingdoms.Failure;
import dev.kingdomsofmc.core.Kingdoms.Land;
import dev.kingdomsofmc.core.Kingdoms.Reason;
import dev.kingdomsofmc.core.Kingdoms.Resource;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.CRC32;

public final class KingdomsTest {
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final UUID NPC = new UUID(0, 3);
    private static final Land FIELD = new Land("minecraft:overworld", -5, 21);
    private static final Land NETHER_FIELD = new Land("minecraft:the_nether", -5, 21);

    public static void main(String[] args) throws IOException {
        membershipAndOwnership();
        resourceAccounting();
        warAndCapture();
        settlementAnnexation();
        monarchOccupation();
        snapshotsAndRecovery();
        System.out.println("Kingdoms tests passed (6 scenarios)");
    }

    private static void membershipAndOwnership() {
        Kingdoms kingdoms = new Kingdoms();
        kingdoms.create(FIRST, "Đa\u0323i-Việt");
        require(kingdoms.find("ĐẠI-VIỆT").orElseThrow().owner().equals(FIRST), "Unicode name lookup");
        rejects(Reason.NAME_TAKEN, () -> kingdoms.create(SECOND, "đại-việt"));
        rejects(Reason.INVALID_NAME, () -> kingdoms.create(SECOND, "Invalid name"));
        kingdoms.create(SECOND, "North");

        kingdoms.recruit(FIRST, NPC);
        rejects(Reason.NPC_ALREADY_RECRUITED, () -> kingdoms.recruit(SECOND, NPC));
        rejects(Reason.NPC_NOT_IN_REALM, () -> kingdoms.release(SECOND, NPC));
        require(kingdoms.citizenRealm(NPC).orElseThrow().owner().equals(FIRST), "Citizen owner");

        kingdoms.claim(FIRST, FIELD);
        kingdoms.claim(SECOND, NETHER_FIELD);
        rejects(Reason.LAND_ALREADY_CLAIMED, () -> kingdoms.claim(SECOND, FIELD));
        require(kingdoms.territory(NETHER_FIELD).orElseThrow().owner().equals(SECOND), "Independent dimensions");
        rejects(Reason.LAND_NOT_CLAIMED, () -> kingdoms.unclaim(SECOND, FIELD));

        kingdoms.war(SECOND, "đại-việt");
        kingdoms.disband(FIRST);
        require(kingdoms.citizenRealm(NPC).isEmpty(), "Disband removes membership");
        require(kingdoms.territory(FIELD).isEmpty(), "Disband releases land");
        require(!kingdoms.atWar("north", "đại-việt"), "Disband ends wars");
        kingdoms.recruit(SECOND, NPC);
        kingdoms.claim(SECOND, FIELD);
        require(kingdoms.realm(SECOND).orElseThrow().claims().size() == 2, "Released land can be reclaimed");
    }

    private static void resourceAccounting() {
        Kingdoms kingdoms = realms();
        kingdoms.add(FIRST, Resource.FOOD, 40);
        kingdoms.add(FIRST, Resource.WOOD, 24);
        rejects(Reason.INSUFFICIENT_RESOURCES,
                () -> kingdoms.spend(FIRST, Map.of(Resource.FOOD, 12, Resource.STONE, 6)));
        require(balance(kingdoms, Resource.FOOD) == 40, "Failed purchase leaves food unchanged");
        kingdoms.spend(FIRST, Map.of(Resource.FOOD, 12, Resource.WOOD, 24));
        require(balance(kingdoms, Resource.FOOD) == 28, "Successful debit");
        require(balance(kingdoms, Resource.WOOD) == 0, "Zero balance");
        kingdoms.add(FIRST, Resource.GOLD, Kingdoms.MAX_RESOURCE);
        rejects(Reason.RESOURCE_LIMIT, () -> kingdoms.add(FIRST, Resource.GOLD, Integer.MAX_VALUE));
        require(balance(kingdoms, Resource.GOLD) == Kingdoms.MAX_RESOURCE, "Overflow rejected");
    }

    private static void warAndCapture() {
        Kingdoms kingdoms = realms();
        kingdoms.claim(SECOND, FIELD);
        rejects(Reason.NOT_AT_WAR, () -> kingdoms.capture(FIRST, FIELD, 0, true));
        kingdoms.war(FIRST, "NORTH");
        require(kingdoms.atWar("north", "SOUTH"), "War is symmetric");
        require(!kingdoms.capture(FIRST, FIELD, 20, true), "Capture begins");
        require(!kingdoms.capture(FIRST, FIELD, 620, true), "Gapped capture restarts");
        require(!kingdoms.capture(FIRST, FIELD, 640, false), "Defenders interrupt capture");
        for (long tick = 700; tick < 1_300; tick += 20) {
            require(!kingdoms.capture(FIRST, FIELD, tick, true), "Hold time not reached at tick " + tick);
            require(kingdoms.territory(FIELD).orElseThrow().owner().equals(SECOND), "Defender retains land during capture");
        }
        require(kingdoms.capture(FIRST, FIELD, 1_300, true), "Capture completes after continuous hold");
        require(kingdoms.territory(FIELD).orElseThrow().owner().equals(FIRST), "Land transfers");
        require(kingdoms.realm(SECOND).orElseThrow().claims().isEmpty(), "Defender loses land");
    }

    private static void snapshotsAndRecovery() throws IOException {
        Path directory = Files.createTempDirectory("kingdom-store-test");
        Path file = directory.resolve("world").resolve("kingdoms.dat");
        try {
            require(Kingdoms.load(file).all().isEmpty(), "New world starts empty");
            Kingdoms kingdoms = realms();
            kingdoms.recruit(FIRST, NPC);
            kingdoms.claim(SECOND, FIELD);
            kingdoms.add(FIRST, Resource.FOOD, 15);
            kingdoms.war(FIRST, "north");
            kingdoms.capture(FIRST, FIELD, 100, true);
            Kingdoms.Snapshot snapshot = kingdoms.snapshot();
            snapshot.save(file);
            Files.write(file, legacyCeasefire(Files.readAllBytes(file)));
            require(Kingdoms.load(file).snapshot().equals(snapshot),
                    "Reading a retired ceasefire offer preserves the active conflict and all realm data");
            kingdoms.spend(FIRST, Resource.FOOD, 5);
            kingdoms.save(file);
            require(Kingdoms.load(file).snapshot().equals(kingdoms.snapshot()), "Primary snapshot round trips");
            require(Kingdoms.loadBackup(file).snapshot().equals(snapshot), "Backup retains prior checkpoint");

            Files.write(file, new byte[] {1, 2, 3});
            try {
                Kingdoms.load(file);
                throw new AssertionError("Corrupt primary accepted");
            } catch (IOException expected) {
                require(expected.getMessage().contains("Invalid kingdom data"), "Corruption reported");
            }
            Kingdoms recovered = Kingdoms.loadBackup(file);
            require(recovered.snapshot().equals(snapshot), "Backup recovers all durable state");
            require(!recovered.capture(FIRST, FIELD, 700, true), "Capture requires fresh presence after restart");
            require(recovered.atWar("south", "north"), "Active hostilities survive restart");
            recovered.save(file);
            require(Kingdoms.load(file).snapshot().equals(recovered.snapshot()), "Recovery restores primary");
            require(Kingdoms.loadBackup(file).snapshot().equals(snapshot), "Recovery preserves valid backup");
        } finally {
            try (var paths = Files.walk(directory)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static byte[] legacyCeasefire(byte[] singleConflictSave) throws IOException {
        var result = new ByteArrayOutputStream();
        int previousFlag = singleConflictSave.length - Long.BYTES - 1;
        try (var output = new DataOutputStream(result)) {
            output.write(singleConflictSave, 0, previousFlag);
            output.writeBoolean(true);
            output.writeUTF("north");
            var checksum = new CRC32();
            checksum.update(result.toByteArray());
            output.writeLong(checksum.getValue());
        }
        return result.toByteArray();
    }

    private static void settlementAnnexation() {
        Kingdoms kingdoms = realms();
        Land plaza = new Land("minecraft:overworld", 5, 0);
        Land farms = new Land("minecraft:overworld", 6, 0);
        kingdoms.claim(FIRST, plaza);
        rejects(Reason.LAND_ALREADY_CLAIMED, () -> kingdoms.claimAll(SECOND, Set.of(plaza, farms)));
        require(kingdoms.territory(farms).isEmpty(), "An overlapping footprint does not take any chunk");

        kingdoms.claimAll(SECOND, Set.of(farms, FIELD));
        kingdoms.recruit(SECOND, NPC);
        kingdoms.add(SECOND, Resource.IRON, 54);
        rejects(Reason.NOT_AT_WAR, () -> kingdoms.annex(FIRST, SECOND));
        kingdoms.war(FIRST, "north");
        kingdoms.add(FIRST, Resource.IRON, Kingdoms.MAX_RESOURCE);
        Kingdoms.Snapshot before = kingdoms.snapshot();
        rejects(Reason.RESOURCE_LIMIT, () -> kingdoms.annex(FIRST, SECOND));
        require(kingdoms.snapshot().equals(before), "A failed annexation preserves claims, residents and stock");
        kingdoms.spend(FIRST, Resource.IRON, Kingdoms.MAX_RESOURCE);

        var annexed = kingdoms.annex(FIRST, SECOND);
        require(annexed.claims().equals(Set.of(plaza, farms, FIELD)), "Annexation transfers the whole footprint");
        require(annexed.balance(Resource.IRON) == 54, "Annexation transfers the settlement stock");
        require(kingdoms.citizenOwner(NPC).orElseThrow().equals(FIRST), "Annexation transfers citizens");
        require(kingdoms.find("north").isEmpty() && !kingdoms.atWar("south", "north"), "The defeated realm is dissolved");
    }

    private static void monarchOccupation() {
        Kingdoms kingdoms = realms();
        UUID newcomer = new UUID(0, 4);
        kingdoms.recruit(SECOND, NPC);
        kingdoms.claim(SECOND, FIELD);
        kingdoms.claim(FIRST, NETHER_FIELD);
        kingdoms.add(SECOND, Resource.IRON, 29);
        kingdoms.add(FIRST, Resource.IRON, Kingdoms.MAX_RESOURCE);
        var before = kingdoms.snapshot();
        rejects(Reason.RESOURCE_LIMIT, () -> kingdoms.occupyAfterMonarchDeath(FIRST, SECOND, Set.of(NPC)));
        require(before.equals(kingdoms.snapshot()), "Preflight leaves all property intact when it cannot be inherited");
        var crown = kingdoms.occupyAfterMonarchDeath(newcomer, SECOND, Set.of(NPC));
        require(crown.id().equals("north") && crown.owner().equals(newcomer), "An unaffiliated killer assumes the original title");
        require(crown.balance(Resource.IRON) == 29 && crown.claims().equals(Set.of(FIELD)),
                "New ownership preserves exact stock and land");
        require(kingdoms.citizenOwner(NPC).orElseThrow().equals(newcomer)
                        && kingdoms.territory(NETHER_FIELD).orElseThrow().owner().equals(FIRST),
                "Civilians follow the inherited title without affecting another realm");
        rejects(Reason.NO_REALM, () -> kingdoms.occupyAfterMonarchDeath(newcomer, SECOND, Set.of(NPC)));
        require(Kingdoms.fromSnapshot(kingdoms.snapshot()).snapshot().equals(kingdoms.snapshot()), "The inherited title survives reload");
    }

    private static Kingdoms realms() {
        Kingdoms kingdoms = new Kingdoms();
        kingdoms.create(FIRST, "South");
        kingdoms.create(SECOND, "North");
        return kingdoms;
    }

    private static int balance(Kingdoms kingdoms, Resource resource) {
        return kingdoms.realm(FIRST).orElseThrow().balance(resource);
    }

    private static void rejects(Reason expected, Runnable operation) {
        try {
            operation.run();
            throw new AssertionError("Expected " + expected);
        } catch (Failure failure) {
            require(failure.reason() == expected, "Expected " + expected + ", got " + failure.reason());
        }
    }

    private static void require(boolean passed, String description) {
        if (!passed) throw new AssertionError(description);
    }
}
