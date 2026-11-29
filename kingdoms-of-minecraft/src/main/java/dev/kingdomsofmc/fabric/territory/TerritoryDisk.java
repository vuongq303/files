package dev.kingdomsofmc.fabric.territory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.Strictness;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.CRC32;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.WRITE;

final class TerritoryDisk {
    private static final int MAGIC = 0x4B4F4D54;
    private static final int VERSION = 2;
    private static final int HEADER_SIZE = 3 * Integer.BYTES;
    private static final int FOOTER_SIZE = Long.BYTES;
    private static final int MAX_FILE_SIZE = 8 * 1024 * 1024;
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT)
            .registerTypeAdapter(Identifier.class, new TypeAdapter<Identifier>() {
                @Override
                public void write(JsonWriter output, Identifier dimension) throws IOException {
                    output.value(dimension.toString());
                }

                @Override
                public Identifier read(JsonReader input) throws IOException {
                    return Identifier.parse(input.nextString());
                }
            }.nullSafe()).create();

    private TerritoryDisk() { }

    private record LegacySnapshot(List<Territory> territories, List<TerritoryMember> members, List<VisitorPermit> permits,
                                  Map<UUID, RealmStyle> styles, Map<UUID, UUID> capitals, Map<UUID, UUID> animals,
                                  List<TerritoryService.AuditEvent> history) {
        TerritoryService.Snapshot upgrade() {
            return new TerritoryService.Snapshot(territories, members, permits, styles, capitals, animals, history,
                    List.of(), List.of());
        }
    }

    static TerritoryService.Snapshot load(Path file) throws IOException {
        try {
            byte[] bytes = read(file);
            TerritoryService.Snapshot snapshot = decode(bytes);
            Path original = file.toAbsolutePath().normalize();
            Path migrationBackup = original.resolveSibling(original.getFileName() + ".pre-access.bak");
            if (ByteBuffer.wrap(bytes).getInt(Integer.BYTES) == 1 && Files.notExists(migrationBackup)) {
                replace(migrationBackup, bytes);
            }
            return snapshot;
        } catch (NoSuchFileException missing) {
            if (!Files.notExists(backupOf(file))) {
                throw new IOException("Territorial data is missing. A previous generation exists at " + backupOf(file), missing);
            }
            return null;
        } catch (IOException failure) {
            throw new IOException("Cannot read territorial data at " + file + ". Restore a known-good backup.", failure);
        }
    }

    static TerritoryService.Snapshot loadBackup(Path file) throws IOException {
        return decode(read(backupOf(file)));
    }

    static void save(Path requested, TerritoryService.Snapshot snapshot) throws IOException {
        Path file = requested.toAbsolutePath().normalize();
        byte[] content = encode(snapshot);
        Files.createDirectories(file.getParent());

        byte[] previous = null;
        try {
            byte[] candidate = read(file);
            decode(candidate);
            previous = candidate;
        } catch (NoSuchFileException | InvalidFormatException ignored) {
            // Never replace a previous known-good backup with a corrupted generation.
        }

        if (previous != null) replace(backupOf(file), previous);
        replace(file, content);
    }

    /** Preserve the 2.1.0 originals once. Loading new protection does not rewrite them. */
    static void preserveLegacy(Path territoryFile) throws IOException {
        Path directory = territoryFile.toAbsolutePath().normalize().getParent();
        for (String name : new String[] {"realms.dat", "citizens.dat", "work.dat"}) {
            Path original = directory.resolve(name);
            Path preserved = directory.resolve(name + ".pre-territory.bak");
            if (Files.notExists(original) || Files.exists(preserved)) continue;

            Path temporary = Files.createTempFile(directory, ".kingdoms-legacy-", ".tmp");
            try {
                Files.copy(original, temporary, REPLACE_EXISTING);
                try (var channel = FileChannel.open(temporary, WRITE)) {
                    channel.force(true);
                }
                try {
                    Files.move(temporary, preserved, ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(temporary, preserved);
                }
            } catch (FileAlreadyExistsException alreadyBackedUp) {
                // Preserve existing backups even if a second initializer finishes first.
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
    }

    private static byte[] read(Path file) throws IOException {
        try (InputStream input = Files.newInputStream(file)) {
            byte[] bytes = input.readNBytes(MAX_FILE_SIZE + 1);
            if (bytes.length > MAX_FILE_SIZE) throw new InvalidFormatException("Saved territorial data is too large.");
            return bytes;
        }
    }

    private static byte[] encode(TerritoryService.Snapshot snapshot) throws IOException {
        byte[] payload = JSON.toJson(snapshot).getBytes(StandardCharsets.UTF_8);
        if (payload.length > MAX_FILE_SIZE - HEADER_SIZE - FOOTER_SIZE) {
            throw new IOException("Territorial data exceeds its maximum file size.");
        }
        return ByteBuffer.allocate(HEADER_SIZE + payload.length + FOOTER_SIZE)
                .putInt(MAGIC).putInt(VERSION).putInt(payload.length).put(payload).putLong(checksum(payload)).array();
    }

    private static TerritoryService.Snapshot decode(byte[] bytes) throws IOException {
        if (bytes.length < HEADER_SIZE + FOOTER_SIZE) throw new InvalidFormatException("Truncated territorial data.");
        ByteBuffer input = ByteBuffer.wrap(bytes);
        if (input.getInt() != MAGIC) throw new InvalidFormatException("Unrecognized territory file.");
        int version = input.getInt();
        if (version != 1 && version != VERSION) throw new IOException("Unsupported territory schema " + version + ".");
        int length = input.getInt();
        if (length < 1 || length != bytes.length - HEADER_SIZE - FOOTER_SIZE) {
            throw new InvalidFormatException("Bad territory payload length.");
        }
        byte[] payload = new byte[length];
        input.get(payload);
        if (checksum(payload) != input.getLong()) throw new InvalidFormatException("Territory checksum mismatch.");
        try {
            String document = new String(payload, StandardCharsets.UTF_8);
            var snapshot = version == 1 ? JSON.fromJson(document, LegacySnapshot.class).upgrade()
                    : JSON.fromJson(document, TerritoryService.Snapshot.class);
            if (snapshot == null) throw new IllegalArgumentException("Empty territorial snapshot.");
            return snapshot;
        } catch (RuntimeException malformed) {
            throw new InvalidFormatException("Invalid territory payload.", malformed);
        }
    }

    private static void replace(Path file, byte[] bytes) throws IOException {
        Path temporary = Files.createTempFile(file.getParent(), ".kingdoms-territory-", ".tmp");
        try {
            try (var channel = FileChannel.open(temporary, WRITE)) {
                ByteBuffer source = ByteBuffer.wrap(bytes);
                while (source.hasRemaining()) channel.write(source);
                channel.force(true);
            }
            try {
                Files.move(temporary, file, REPLACE_EXISTING, ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, file, REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static Path backupOf(Path file) {
        return file.resolveSibling(file.getFileName() + ".bak");
    }

    private static long checksum(byte[] bytes) {
        CRC32 crc = new CRC32();
        crc.update(bytes);
        return crc.getValue();
    }

    private static final class InvalidFormatException extends IOException {
        private static final long serialVersionUID = 1L;

        InvalidFormatException(String message) { super(message); }
        InvalidFormatException(String message, Throwable cause) { super(message, cause); }
    }
}
