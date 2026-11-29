package dev.kingdomsofmc.core;

import dev.kingdomsofmc.core.Kingdoms.Land;
import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.core.Kingdoms.Snapshot;
import dev.kingdomsofmc.core.Kingdoms.War;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.CRC32;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.WRITE;

final class RealmStore {
    private static final int MAGIC = 0x4B4F4D43;
    private static final int VERSION = 1;
    private static final int CHECKSUM_BYTES = Long.BYTES;
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final Comparator<Land> LAND_ORDER =
            Comparator.comparing(Land::dimension).thenComparingInt(Land::x).thenComparingInt(Land::z);

    private RealmStore() { }

    static Kingdoms load(Path file) throws IOException {
        try {
            return loadFile(file);
        } catch (NoSuchFileException missing) {
            if (!Files.notExists(backupPath(file))) {
                throw new IOException("Kingdom data is missing but a backup exists at " + backupPath(file), missing);
            }
            return new Kingdoms();
        }
    }

    static Kingdoms loadBackup(Path file) throws IOException {
        return loadFile(backupPath(file));
    }

    static void save(Path file, Snapshot snapshot) throws IOException {
        Path target = file.toAbsolutePath().normalize();
        Files.createDirectories(target.getParent());
        byte[] encoded = encode(snapshot);

        byte[] prior = null;
        try {
            byte[] previousFile = readBytes(target);
            decode(previousFile);
            prior = previousFile;
        } catch (NoSuchFileException | InvalidSnapshotException ignored) {
            // Preserve any existing valid backup when the primary is absent or corrupt.
        }

        if (prior != null) replace(backupPath(target), prior);
        replace(target, encoded);
    }

    private static Kingdoms loadFile(Path file) throws IOException {
        try {
            return decode(readBytes(file));
        } catch (InvalidSnapshotException corrupt) {
            throw new IOException("Invalid kingdom data at " + file + ": " + corrupt.getMessage(), corrupt);
        }
    }

    private static byte[] readBytes(Path file) throws IOException {
        try (InputStream input = Files.newInputStream(file)) {
            byte[] bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new InvalidSnapshotException("File exceeds maximum size");
            return bytes;
        }
    }

    private static Snapshot parse(final byte[] encoded) throws IOException {
        if (encoded.length < 4 * Integer.BYTES + CHECKSUM_BYTES) throw new IOException("Truncated data");
        int payloadLength = encoded.length - CHECKSUM_BYTES;
        long storedChecksum = ByteBuffer.wrap(encoded, payloadLength, CHECKSUM_BYTES).getLong();
        if (checksum(encoded, payloadLength) != storedChecksum) throw new IOException("Checksum mismatch");

        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(encoded, 0, payloadLength))) {
            if (input.readInt() != MAGIC) throw new IOException("Unrecognized file format");
            int version = input.readInt();
            if (version != VERSION) throw new UnsupportedVersionException(version);
            int realmCount = readCount(input, Kingdoms.MAX_REALMS);
            List<Realm> realms = new ArrayList<>(realmCount);
            for (int index = 0; index < realmCount; index++) realms.add(readRealm(input));

            int warCount = readCount(input, realmCount * (realmCount - 1) / 2);
            List<War> wars = new ArrayList<>(warCount);
            for (int index = 0; index < warCount; index++) {
                String first = input.readUTF();
                String second = input.readUTF();
                String offer = input.readBoolean() ? input.readUTF() : null;
                wars.add(new War(first, second, offer));
            }
            if (input.read() != -1) throw new IOException("Unexpected trailing data");
            return new Snapshot(realms, wars);
        }
    }

    private static Kingdoms decode(byte[] encoded) throws IOException {
        try {
            return Kingdoms.fromSnapshot(parse(encoded));
        } catch (UnsupportedVersionException unsupported) {
            throw unsupported;
        } catch (IOException | IllegalStateException | IllegalArgumentException malformed) {
            throw new InvalidSnapshotException(malformed);
        }
    }

    private static Realm readRealm(DataInputStream input) throws IOException {
        String id = input.readUTF();
        String name = input.readUTF();
        UUID owner = readUuid(input);
        int citizenCount = readCount(input, Kingdoms.MAX_CITIZENS);
        Set<UUID> citizens = new HashSet<>();
        for (int index = 0; index < citizenCount; index++) {
            if (!citizens.add(readUuid(input))) throw new IOException("Duplicate citizen");
        }

        Resource[] resourceTypes = Resource.values();
        int resourceCount = readCount(input, resourceTypes.length);
        Map<Resource, Integer> resources = new EnumMap<>(Resource.class);
        for (int index = 0; index < resourceCount; index++) {
            Resource type = Resource.valueOf(input.readUTF());
            if (resources.putIfAbsent(type, input.readInt()) != null) throw new IOException("Duplicate resource");
        }

        int landCount = readCount(input, Kingdoms.MAX_CLAIMS);
        Set<Land> lands = new HashSet<>();
        for (int index = 0; index < landCount; index++) {
            Land land = new Land(input.readUTF(), input.readInt(), input.readInt());
            if (!lands.add(land)) throw new IOException("Duplicate claim");
        }
        return new Realm(id, name, owner, citizens, resources, lands);
    }

    private static byte[] encode(Snapshot snapshot) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(buffer)) {
            output.writeInt(MAGIC);
            output.writeInt(VERSION);
            output.writeInt(snapshot.realms().size());
            for (Realm realm : snapshot.realms()) writeRealm(output, realm);
            output.writeInt(snapshot.wars().size());
            for (War war : snapshot.wars()) {
                output.writeUTF(war.first());
                output.writeUTF(war.second());
                output.writeBoolean(war.peaceOfferedBy() != null);
                if (war.peaceOfferedBy() != null) output.writeUTF(war.peaceOfferedBy());
            }
            byte[] payload = buffer.toByteArray();
            output.writeLong(checksum(payload, payload.length));
        }
        byte[] encoded = buffer.toByteArray();
        if (encoded.length > MAX_BYTES) throw new IOException("Kingdom snapshot exceeds maximum size");
        return encoded;
    }

    private static void writeRealm(DataOutputStream output, Realm realm) throws IOException {
        output.writeUTF(realm.id());
        output.writeUTF(realm.name());
        writeUuid(output, realm.owner());

        output.writeInt(realm.citizens().size());
        for (UUID citizen : realm.citizens().stream().sorted().toList()) writeUuid(output, citizen);

        output.writeInt(realm.resources().size());
        for (Resource resource : Resource.values()) {
            Integer amount = realm.resources().get(resource);
            if (amount == null) continue;
            output.writeUTF(resource.name());
            output.writeInt(amount);
        }

        output.writeInt(realm.claims().size());
        for (Land land : realm.claims().stream().sorted(LAND_ORDER).toList()) {
            output.writeUTF(land.dimension());
            output.writeInt(land.x());
            output.writeInt(land.z());
        }
    }

    private static void replace(Path destination, byte[] bytes) throws IOException {
        Path temporary = Files.createTempFile(destination.getParent(), ".kingdoms-", ".tmp");
        try {
            try (FileChannel output = FileChannel.open(temporary, WRITE)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) output.write(buffer);
                output.force(true);
            }
            try {
                Files.move(temporary, destination, REPLACE_EXISTING, ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, destination, REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static int readCount(DataInputStream input, int max) throws IOException {
        int count = input.readInt();
        if (count < 0 || count > max) throw new IOException("Invalid element count");
        return count;
    }

    private static UUID readUuid(DataInputStream input) throws IOException {
        return new UUID(input.readLong(), input.readLong());
    }

    private static void writeUuid(DataOutputStream output, UUID uuid) throws IOException {
        output.writeLong(uuid.getMostSignificantBits());
        output.writeLong(uuid.getLeastSignificantBits());
    }

    private static long checksum(byte[] bytes, int length) {
        CRC32 crc = new CRC32();
        crc.update(bytes, 0, length);
        return crc.getValue();
    }

    private static Path backupPath(Path file) {
        return file.resolveSibling(file.getFileName().toString() + ".bak");
    }

    private static final class InvalidSnapshotException extends IOException {
        private static final long serialVersionUID = 1L;

        private InvalidSnapshotException(String message) {
            super(message);
        }

        private InvalidSnapshotException(Throwable cause) {
            super(cause.getMessage(), cause);
        }
    }

    private static final class UnsupportedVersionException extends IOException {
        private static final long serialVersionUID = 1L;

        private UnsupportedVersionException(int version) {
            super("Unsupported kingdom data version " + version);
        }
    }
}
