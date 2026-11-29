package dev.kingdomsofmc.simulation;

import dev.kingdomsofmc.simulation.NpcRoster.Profile;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import dev.kingdomsofmc.simulation.NpcRoster.Sex;
import dev.kingdomsofmc.simulation.NpcRoster.Training;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.zip.CRC32;

final class NpcRosterFile {
    private static final int MAGIC = 0x4b4f4e50;
    private static final int VERSION = 1;
    // Preserve the version-one field and its nonempty value requirement for older readers.
    private static final String UNNAMED_LEGACY_FIELD = "Villager";
    private static final int MAX_BYTES = 512 * NpcRoster.MAX_PROFILES + 24;

    private NpcRosterFile() {}

    static NpcRoster load(Path path) throws IOException {
        try {
            return decode(read(path));
        } catch (NoSuchFileException exception) {
            if (Files.exists(backupPath(path))) {
                throw new IOException("Primary NPC roster is missing. Recover the previous save from "
                        + backupPath(path), exception);
            }
            return new NpcRoster();
        } catch (IOException exception) {
            throw new IOException("Could not read NPC roster " + path + ". A previous save may exist at "
                    + backupPath(path), exception);
        }
    }

    static NpcRoster loadBackup(Path path) throws IOException {
        return decode(read(backupPath(path)));
    }

    static void save(Path path, long lastTick, List<Profile> profiles) throws IOException {
        Path target = path.toAbsolutePath();
        byte[] encoded = encode(lastTick, profiles);
        Files.createDirectories(target.getParent());
        byte[] previous = null;
        try {
            previous = read(target);
            decode(previous);
        } catch (NoSuchFileException exception) {
            if (Files.exists(backupPath(target))) {
                throw new IOException("Primary NPC roster is missing. Recover the previous save from "
                        + backupPath(target), exception);
            }
        }
        if (previous != null) {
            replace(backupPath(target), previous);
        }
        replace(target, encoded);
    }

    private static byte[] encode(long lastTick, List<Profile> profiles) throws IOException {
        if (lastTick < -1 || profiles.size() > NpcRoster.MAX_PROFILES) {
            throw new IOException("Invalid NPC roster snapshot boundaries");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(MAGIC);
            output.writeInt(VERSION);
            output.writeLong(lastTick);
            output.writeInt(profiles.size());
            for (Profile profile : profiles) {
                writeUuid(output, profile.id());
                output.writeUTF(profile.name().isEmpty() ? UNNAMED_LEGACY_FIELD : profile.name());
                output.writeUTF(profile.sex().name());
                output.writeLong(profile.ageTicks());
                output.writeUTF(profile.role().name());
                output.writeBoolean(profile.training() != null);
                if (profile.training() != null) {
                    output.writeUTF(profile.training().role().name());
                    output.writeLong(profile.training().remainingTicks());
                }
                output.writeInt(profile.experience());
                output.writeByte(profile.morale());
                output.writeByte(profile.loyalty());
                writeOptionalUuid(output, profile.partner());
                writeOptionalUuid(output, profile.mother());
                writeOptionalUuid(output, profile.father());
                output.writeLong(profile.birthCooldownTicks());
            }
            byte[] payload = bytes.toByteArray();
            output.writeInt(checksum(payload, payload.length));
        }
        return bytes.toByteArray();
    }

    private static NpcRoster decode(byte[] bytes) throws IOException {
        int payloadLength = bytes.length - Integer.BYTES;
        int expected = ByteBuffer.wrap(bytes, payloadLength, Integer.BYTES).getInt();
        if (checksum(bytes, payloadLength) != expected) {
            throw new IOException("NPC roster checksum mismatch");
        }
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes, 0, payloadLength))) {
            if (input.readInt() != MAGIC) {
                throw new IOException("Invalid NPC roster header");
            }
            int version = input.readInt();
            if (version != VERSION) {
                throw new IOException("Unsupported NPC roster version " + version);
            }
            long lastTick = input.readLong();
            int count = input.readInt();
            if (count < 0 || count > NpcRoster.MAX_PROFILES) {
                throw new IOException("Invalid NPC roster count");
            }
            List<Profile> profiles = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                profiles.add(readProfile(input));
            }
            if (input.read() != -1) {
                throw new IOException("Unexpected data after NPC roster profiles");
            }
            return NpcRoster.restore(lastTick, profiles);
        } catch (IllegalArgumentException exception) {
            throw new IOException("Invalid saved NPC roster values", exception);
        }
    }

    private static Profile readProfile(DataInputStream input) throws IOException {
        UUID id = readUuid(input);
        String name = input.readUTF();
        if (name.equals(UNNAMED_LEGACY_FIELD) || name.equals(NpcRoster.legacyGeneratedName(id))) {
            name = "";
        }
        Sex sex = Sex.valueOf(input.readUTF());
        long age = input.readLong();
        Role role = Role.valueOf(input.readUTF());
        Training training = input.readBoolean() ? new Training(Role.valueOf(input.readUTF()), input.readLong()) : null;
        return new Profile(id, name, sex, age, role, training, input.readInt(), input.readUnsignedByte(),
                input.readUnsignedByte(), readOptionalUuid(input), readOptionalUuid(input),
                readOptionalUuid(input), input.readLong());
    }

    private static void replace(Path path, byte[] content) throws IOException {
        Path temporary = Files.createTempFile(path.getParent(), path.getFileName().toString(), ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                ByteBuffer buffer = ByteBuffer.wrap(content);
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                channel.force(true);
            }
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static byte[] read(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            byte[] bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length < 24 || bytes.length > MAX_BYTES) {
                throw new IOException("Invalid NPC roster file size");
            }
            return bytes;
        }
    }

    private static int checksum(byte[] bytes, int length) {
        CRC32 checksum = new CRC32();
        checksum.update(bytes, 0, length);
        return (int) checksum.getValue();
    }

    private static Path backupPath(Path path) {
        return path.resolveSibling(path.getFileName() + ".bak");
    }

    private static void writeUuid(DataOutputStream output, UUID id) throws IOException {
        output.writeLong(id.getMostSignificantBits());
        output.writeLong(id.getLeastSignificantBits());
    }

    private static void writeOptionalUuid(DataOutputStream output, UUID id) throws IOException {
        output.writeBoolean(id != null);
        if (id != null) {
            writeUuid(output, id);
        }
    }

    private static UUID readUuid(DataInputStream input) throws IOException {
        return new UUID(input.readLong(), input.readLong());
    }

    private static UUID readOptionalUuid(DataInputStream input) throws IOException {
        return input.readBoolean() ? readUuid(input) : null;
    }
}
