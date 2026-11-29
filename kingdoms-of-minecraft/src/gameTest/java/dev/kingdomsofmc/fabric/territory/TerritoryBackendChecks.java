package dev.kingdomsofmc.fabric.territory;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

public final class TerritoryBackendChecks {
    private static final Identifier OVERWORLD = Identifier.parse("minecraft:overworld");
    private static final Identifier NETHER = Identifier.parse("minecraft:the_nether");

    private TerritoryBackendChecks() { }

    public static void main(String[] args) throws IOException {
        geometryAndConquest();
        accessAndRanks();
        persistenceAndMigration();
        System.out.println("Territory backend passed geometry, ranks/permits, transfer and migration checks.");
    }

    public static void geometryAndConquest() {
        var kingdoms = new Kingdoms();
        var service = new TerritoryService(kingdoms, new NpcRoster());
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        kingdoms.create(bob, "South");
        kingdoms.claim(bob, new Kingdoms.Land(OVERWORLD.toString(), 2, 2));
        var legacy = service.at(OVERWORLD, new BlockPos(32, -40, 47)).orElseThrow();
        check(legacy.legacy() && legacy.realmId().equals(bob), "Existing 2.1.0 claim uses the whole original chunk.");
        reject(() -> service.found(alice, "North", "Capital", bounds(28, 28, 32, 32), RealmStyle.DEFAULT));
        check(!kingdoms.hasRealm(alice), "Rejected founding cannot create an orphan realm.");
        var first = service.found(alice, "North", "Capital", bounds(0, 0, 15, 15), RealmStyle.DEFAULT);
        check(service.at(OVERWORLD, new BlockPos(15, 319, 15)).orElseThrow().id().equals(first.id()),
                "Full-height rectangle includes its last X/Z blocks and the top block.");
        check(service.at(OVERWORLD, new BlockPos(16, 79, 15)).isEmpty(), "One block outside the exact edge is wilderness.");
        check(service.at(NETHER, new BlockPos(15, 79, 15)).isEmpty(), "Coordinates in another dimension are independent.");

        var below = service.claim(bob, bob, "Lower", new TerritoryBounds(OVERWORLD, 16, 0, 23, 15, 40, 64));
        var above = service.claim(bob, bob, "Upper", new TerritoryBounds(OVERWORLD, 16, 0, 23, 15, 65, 85));
        check(service.at(OVERWORLD, new BlockPos(20, 64, 8)).orElseThrow().id().equals(below.id())
                && service.at(OVERWORLD, new BlockPos(20, 65, 8)).orElseThrow().id().equals(above.id()),
                "Closed optional-height bounds allow non-overlapping levels.");
        reject(() -> service.claim(alice, alice, "Overlap", bounds(16, 1, 19, 7)));
        reject(() -> kingdoms.claim(alice, new Kingdoms.Land(OVERWORLD.toString(), 1, 0)));
        reject(() -> service.resize(alice, first.id(), bounds(0, 0, 19, 15)));
        check(service.territory(first.id()).orElseThrow().bounds().maxX() == 15, "A failed expansion is atomic.");

        service.resize(alice, first.id(), bounds(4, 4, 14, 14));
        check(service.at(OVERWORLD, new BlockPos(2, 60, 7)).isEmpty(), "Shrinking removes protection from the old corner.");
        var remote = service.claim(alice, alice, "Remote", bounds(100, 100, 112, 112));
        service.setCapital(alice, remote.id());
        check(service.territory(remote.id()).orElseThrow().capital()
                && !service.territory(first.id()).orElseThrow().capital(), "The realm has one designated capital.");

        var offer = service.transfer(alice, first.id(), bob);
        reject(() -> service.acceptTransfer(alice, offer.id()));
        check(service.territory(first.id()).orElseThrow().realmId().equals(alice), "Transfer needs acceptance by its recipient.");
        service.acceptTransfer(bob, offer.id());
        check(!service.may(alice, first, Permission.ENTER), "An old territory reference does not keep prior owner access.");
        reject(() -> service.annexVerified(alice, first.id()));
        kingdoms.war(alice, "South");
        var occupied = service.annexVerified(alice, first.id());
        check(occupied.realmId().equals(alice) && occupied.status() == TerritoryStatus.OCCUPATION,
                "Verified wartime annexation changes the controller and enters occupation.");
        check(kingdoms.territoryOwner(new Kingdoms.Land(OVERWORLD.toString(), 2, 2)).orElseThrow().equals(bob),
                "Exact annexation leaves unrelated old chunks and realms intact.");

        service.configure(new TerritoryService.Limits(2, 40, 800));
        reject(() -> service.claim(alice, alice, "Over cap", bounds(300, 300, 304, 304)));
    }

    public static void accessAndRanks() {
        var kingdoms = new Kingdoms();
        var now = new AtomicLong(1_000_000);
        var service = new TerritoryService(kingdoms, new NpcRoster(), now::get);
        UUID founder = UUID.randomUUID();
        UUID marshal = UUID.randomUUID();
        UUID helper = UUID.randomUUID();
        UUID visitor = UUID.randomUUID();
        UUID impostor = UUID.randomUUID();
        UUID gate = UUID.randomUUID();
        UUID otherGate = UUID.randomUUID();
        var territory = service.found(founder, "Home", "Market", bounds(0, 0, 31, 31), RealmStyle.DEFAULT);
        var inside = new BlockPos(4, 64, 4);
        var marshalBadge = service.appoint(founder, founder, marshal, Rank.DIAMOND).badge();
        service.appoint(founder, founder, helper, Rank.GOLD);
        reject(() -> service.appoint(founder, founder, visitor, Rank.RUBY));
        reject(() -> service.setRank(marshal, marshal, Rank.RUBY));
        check(!service.mayRealm(marshal, founder, Permission.MANAGE_BADGES), "Diamond rank does not auto-delegate promotion.");
        check(!service.authenticBadge(impostor, marshalBadge.id(), founder), "Copied badge IDs cannot identify another UUID.");
        check(service.authenticBadge(marshal, marshalBadge.id(), founder), "The original authenticated holder has a valid badge.");
        reject(() -> service.grant(founder, helper, Permission.COMMAND_ARMY, territory.id()));
        service.setMilitary(founder, helper, true);
        reject(() -> service.grant(founder, helper, Permission.COMMAND_ARMY, null));
        service.grant(founder, helper, Permission.COMMAND_ARMY, territory.id());
        check(service.mayRealm(helper, founder, Permission.COMMAND_ARMY, territory.id())
                && !service.mayRealm(helper, founder, Permission.COMMAND_ARMY, UUID.randomUUID())
                && !service.mayRealm(helper, founder, Permission.COMMAND_ARMY),
                "Military job and scoped troop delegation are both required.");
        service.setMilitary(founder, helper, false);
        check(!service.mayRealm(helper, founder, Permission.COMMAND_ARMY, territory.id()),
                "Ending the job removes military delegation.");

        service.revoke(founder, marshal);
        check(!service.may(marshal, territory, Permission.ENTER, inside)
                && !service.authenticBadge(marshal, marshalBadge.id(), founder), "Revocation removes actual member entry.");
        var newBadge = service.reissue(founder, marshal).badge();
        check(!newBadge.id().equals(marshalBadge.id()) && service.authenticBadge(marshal, newBadge.id(), founder),
                "Reissuing credentials invalidates the previous identifier.");

        var permit = service.issuePermit(founder, visitor, territory.id(), gate, bounds(0, 0, 7, 7),
                Set.of(Permission.TRADE), 90);
        reject(() -> service.issuePermit(founder, impostor, territory.id(), gate, bounds(0, 0, 7, 7),
                Set.of(Permission.COMMAND_ARMY), 90));
        check(!service.may(visitor, territory, Permission.ENTER, inside)
                && !service.admitAtGate(impostor, territory, gate, inside)
                && !service.admitAtGate(visitor, territory, otherGate, inside), "Permits require holder, gate and physical admission.");
        check(service.admitAtGate(visitor, territory, gate, inside) && service.may(visitor, territory, Permission.TRADE, inside),
                "Correct gate grants the scoped trading visit.");
        check(!service.may(visitor, territory, Permission.ENTER, new BlockPos(8, 64, 4))
                && !service.may(visitor, territory, Permission.BUILD, inside)
                && service.realmOf(visitor).isEmpty(), "The permit cannot exceed its zone or turn into membership.");
        service.endVisit(visitor, territory);
        check(!service.may(visitor, territory, Permission.ENTER, inside), "Leaving clears the session admission.");
        check(service.admitAtGate(visitor, territory, gate, inside), "Returning by the lawful gate works.");
        service.setStatus(founder, territory.id(), TerritoryStatus.BLOCKADE);
        check(!service.may(visitor, territory, Permission.ENTER, inside), "Blockade affects stale pending references as well.");
        service.setStatus(founder, territory.id(), TerritoryStatus.PEACE);
        now.addAndGet(90_000);
        check(!service.may(visitor, territory, Permission.ENTER, inside), "A permit expires even before cleanup.");
        service.tick();
        check(service.permits(founder).stream().noneMatch(entry -> entry.id().equals(permit.id())),
                "Expired credentials are pruned.");
        service.expel(founder, marshal);
        check(service.member(marshal).isEmpty() && !service.may(marshal, territory, Permission.ENTER, inside),
                "Expulsion clears member identity and access.");
    }

    public static void persistenceAndMigration() throws IOException {
        Path directory = Files.createTempDirectory("kingdoms-territory-test");
        Path old = directory.resolve("realms.dat");
        Path file = directory.resolve("territory.dat");
        try {
            UUID oldOwner = UUID.randomUUID();
            UUID member = UUID.randomUUID();
            var before = new Kingdoms();
            before.create(oldOwner, "Legacy");
            before.claim(oldOwner, new Kingdoms.Land(OVERWORLD.toString(), -2, -3));
            before.add(oldOwner, Kingdoms.Resource.IRON, 11);
            before.save(old);
            var kingdoms = Kingdoms.load(old);
            var service = TerritoryService.load(file, kingdoms, new NpcRoster());
            check(Files.mismatch(old, directory.resolve("realms.dat.pre-territory.bak")) == -1,
                    "First migration backs up the original realm file byte for byte.");
            check(service.at(OVERWORLD, new BlockPos(-31, 70, -47)).orElseThrow().legacy(),
                    "Legacy claim remains authoritative after loading without a sidecar.");
            var exact = service.claim(oldOwner, oldOwner, "Workshop", bounds(10, 10, 24, 25));
            var memberRecord = service.appoint(oldOwner, oldOwner, member, Rank.EMERALD);
            service.grant(oldOwner, member, Permission.BUILD, exact.id());
            service.snapshot().save(file);
            service.revoke(oldOwner, member);
            service.snapshot().save(file);

            var restartRealms = Kingdoms.load(old);
            var restarted = TerritoryService.load(file, restartRealms, new NpcRoster());
            check(restarted.territory(exact.id()).isPresent() && !restarted.may(member, exact, Permission.BUILD),
                    "Exact territory and revoked badge survive reload.");
            check(restartRealms.realm(oldOwner).orElseThrow().balance(Kingdoms.Resource.IRON) == 11,
                    "The migration did not modify existing stock.");
            Files.write(file, new byte[] {1, 7, 2});
            try {
                TerritoryService.load(file, Kingdoms.load(old), new NpcRoster());
                throw new AssertionError("Corrupt primary should never silently remove protection.");
            } catch (IOException expected) {
                check(expected.getMessage().contains("Cannot read territorial data"), "Corruption is reported.");
            }
            var restored = TerritoryService.loadBackup(file, Kingdoms.load(old), new NpcRoster());
            check(restored.authenticBadge(member, memberRecord.badge().id(), oldOwner)
                    && restored.may(member, exact, Permission.BUILD), "Known-good backup restores the previous active generation.");
        } finally {
            try (var files = Files.walk(directory)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static TerritoryBounds bounds(int minX, int minZ, int maxX, int maxZ) {
        return new TerritoryBounds(OVERWORLD, minX, minZ, maxX, maxZ, null, null);
    }

    private static void reject(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException | IllegalStateException expected) {
            return;
        }
        throw new AssertionError("Expected rejection.");
    }

    private static void check(boolean valid, String explanation) {
        if (!valid) throw new AssertionError(explanation);
    }
}
