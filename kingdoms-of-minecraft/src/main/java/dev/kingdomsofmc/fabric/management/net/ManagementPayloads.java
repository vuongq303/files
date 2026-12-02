package dev.kingdomsofmc.fabric.management.net;

import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.Identifier;

/** The play protocol shared by the management interface and the authoritative server. */
public final class ManagementPayloads {
    private static final int ID_LIMIT = 128;
    private static final int INPUT_LIMIT = 256;
    private static final int FIELD_LIMIT = 8;
    private static final int ACTION_LIMIT = 24;
    private static final int ROW_LIMIT = 160;
    private static final int MAP_LIMIT = 768;

    private ManagementPayloads() {}

    public static Component text(String keySuffix, Object... args) {
        return Component.translatable("kingdomsofmc." + keySuffix, args);
    }

    public static void registerTypes() {
        PayloadTypeRegistry.clientboundPlay().registerLarge(Snapshot.TYPE, Snapshot.CODEC, 1_048_576);
        PayloadTypeRegistry.clientboundPlay().register(Feedback.TYPE, Feedback.CODEC);
        PayloadTypeRegistry.clientboundPlay().registerLarge(BlueprintMaterials.TYPE, BlueprintMaterials.CODEC, 262_144);
        PayloadTypeRegistry.clientboundPlay().registerLarge(BlueprintProjects.TYPE, BlueprintProjects.CODEC, 262_144);
        BlueprintVisuals.register();
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE, Request.CODEC);
    }

    public record BlueprintMaterials(UUID session, long revision, List<Material> materials) implements CustomPacketPayload {
        public static final Type<BlueprintMaterials> TYPE = payloadType("blueprint_materials_v1");
        private static final StreamCodec<RegistryFriendlyByteBuf, BlueprintMaterials> CODEC =
                StreamCodec.ofMember(BlueprintMaterials::write, BlueprintMaterials::read);

        public BlueprintMaterials {
            materials = List.copyOf(materials);
        }

        @Override
        public Type<BlueprintMaterials> type() {
            return TYPE;
        }

        private static BlueprintMaterials read(RegistryFriendlyByteBuf buf) {
            return new BlueprintMaterials(buf.readUUID(), buf.readVarLong(), readList(buf,
                    BuiltInRegistries.ITEM.size(), Material::read));
        }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeUUID(session);
            buf.writeVarLong(revision);
            writeList(buf, materials, BuiltInRegistries.ITEM.size(), Material::write);
        }
    }

    public record Material(Identifier item, int have, int need) {
        private static Material read(RegistryFriendlyByteBuf buf) {
            return new Material(buf.readIdentifier(), buf.readVarInt(), buf.readVarInt());
        }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeIdentifier(item);
            buf.writeVarInt(have);
            buf.writeVarInt(need);
        }
    }

    public record BlueprintProjects(UUID session, long revision, Section section) implements CustomPacketPayload {
        public static final Type<BlueprintProjects> TYPE = payloadType("blueprint_projects_v1");
        private static final StreamCodec<RegistryFriendlyByteBuf, BlueprintProjects> CODEC =
                StreamCodec.ofMember(BlueprintProjects::write, BlueprintProjects::read);

        @Override
        public Type<BlueprintProjects> type() {
            return TYPE;
        }

        private static BlueprintProjects read(RegistryFriendlyByteBuf buf) {
            return new BlueprintProjects(buf.readUUID(), buf.readVarLong(), Section.read(buf));
        }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeUUID(session);
            buf.writeVarLong(revision);
            section.write(buf);
        }
    }

    public enum Page {
        OVERVIEW, FOUNDING, TERRITORY, MAP, POPULATION, WANDERERS, PROFESSIONS, MILITARY,
        GUARDS, RANKS, GATES, BUILDINGS, ECONOMY, RESOURCES, GOLEMS, JOURNAL,
        SETTINGS, CONTEXT, QUICK, ACCESS, DEFENSE, RECRUITMENT;

        private static final Page[] BY_ID = values();

        private static Page read(RegistryFriendlyByteBuf buf) {
            int id = buf.readVarInt();
            if (id < 0 || id >= BY_ID.length) {
                throw new DecoderException("Invalid management page ID: " + id);
            }
            return BY_ID[id];
        }
    }

    public record Snapshot(UUID session, long revision, boolean quick, Page initial,
                           boolean cancelOnEscape, Component realm, Component rank,
                           List<Section> sections, List<MapPoint> map) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = payloadType("management_snapshot_v2");
        public static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC =
                StreamCodec.ofMember(Snapshot::write, Snapshot::read);

        public Snapshot {
            sections = List.copyOf(sections);
            map = List.copyOf(map);
        }

        public Snapshot(UUID session, long revision, boolean quick, String realm, String rank, String locale,
                        List<Section> sections, List<MapPoint> map) {
            this(session, revision, quick, Page.OVERVIEW, false, realm, rank, locale, sections, map);
        }

        public Snapshot(UUID session, long revision, boolean quick, Page initial, boolean cancelOnEscape,
                        String realm, String rank, String unusedLocale, List<Section> sections, List<MapPoint> map) {
            this(session, revision, quick, initial, cancelOnEscape, Component.literal(realm), Component.literal(rank),
                    sections, map);
        }

        @Override
        public Type<Snapshot> type() {
            return TYPE;
        }

        private static Snapshot read(RegistryFriendlyByteBuf buf) {
            return new Snapshot(buf.readUUID(), buf.readVarLong(), buf.readBoolean(), Page.read(buf),
                    buf.readBoolean(), readText(buf), readText(buf),
                    readList(buf, Page.BY_ID.length, Section::read), readList(buf, MAP_LIMIT, MapPoint::read));
        }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeUUID(session);
            buf.writeVarLong(revision);
            buf.writeBoolean(quick);
            buf.writeVarInt(initial.ordinal());
            buf.writeBoolean(cancelOnEscape);
            writeText(realm, buf);
            writeText(rank, buf);
            writeList(buf, sections, Page.BY_ID.length, Section::write);
            writeList(buf, map, MAP_LIMIT, MapPoint::write);
        }
    }

    public record Request(UUID session, long revision, int sequence, String action, String subject,
                          List<String> arguments, boolean confirmed) implements CustomPacketPayload {
        public static final Type<Request> TYPE = payloadType("management_request_v2");
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC =
                StreamCodec.ofMember(Request::write, Request::read);

        public Request {
            arguments = List.copyOf(arguments);
        }

        @Override
        public Type<Request> type() {
            return TYPE;
        }

        private static Request read(RegistryFriendlyByteBuf buf) {
            return new Request(buf.readUUID(), buf.readVarLong(), buf.readVarInt(), buf.readUtf(ID_LIMIT),
                    buf.readUtf(ID_LIMIT), readList(buf, FIELD_LIMIT, value -> value.readUtf(INPUT_LIMIT)),
                    buf.readBoolean());
        }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeUUID(session);
            buf.writeVarLong(revision);
            buf.writeVarInt(sequence);
            buf.writeUtf(action, ID_LIMIT);
            buf.writeUtf(subject, ID_LIMIT);
            writeList(buf, arguments, FIELD_LIMIT, (value, stream) -> stream.writeUtf(value, INPUT_LIMIT));
            buf.writeBoolean(confirmed);
        }
    }

    public record Feedback(UUID session, int sequence, boolean success, Component message,
                           boolean close, boolean cancelOnEscape) implements CustomPacketPayload {
        public static final Type<Feedback> TYPE = payloadType("management_feedback_v2");
        public static final StreamCodec<RegistryFriendlyByteBuf, Feedback> CODEC =
                StreamCodec.ofMember(Feedback::write, Feedback::read);

        public Feedback(UUID session, int sequence, boolean success, String message) {
            this(session, sequence, success, message, false, false);
        }

        public Feedback(UUID session, int sequence, boolean success, Component message) {
            this(session, sequence, success, message, false, false);
        }

        public Feedback(UUID session, int sequence, boolean success, String message, boolean close,
                        boolean cancelOnEscape) {
            this(session, sequence, success, Component.literal(message), close, cancelOnEscape);
        }

        @Override
        public Type<Feedback> type() {
            return TYPE;
        }

        private static Feedback read(RegistryFriendlyByteBuf buf) {
            return new Feedback(buf.readUUID(), buf.readVarInt(), buf.readBoolean(), readText(buf),
                    buf.readBoolean(), buf.readBoolean());
        }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeUUID(session);
            buf.writeVarInt(sequence);
            buf.writeBoolean(success);
            writeText(message, buf);
            buf.writeBoolean(close);
            buf.writeBoolean(cancelOnEscape);
        }
    }

    public record Section(Page page, Component hint, List<Row> rows, List<Action> actions) {
        public Section {
            rows = List.copyOf(rows);
            actions = List.copyOf(actions);
        }

        public Section(Page page, String hint, List<Row> rows, List<Action> actions) {
            this(page, Component.literal(hint), rows, actions);
        }

        private static Section read(RegistryFriendlyByteBuf buf) {
            return new Section(Page.read(buf), readText(buf),
                    readList(buf, ROW_LIMIT, Row::read), readList(buf, ACTION_LIMIT, Action::read));
        }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeVarInt(page.ordinal());
            writeText(hint, buf);
            writeList(buf, rows, ROW_LIMIT, Row::write);
            writeList(buf, actions, ACTION_LIMIT, Action::write);
        }
    }

    public record Row(String id, Component title, Component subtitle, Component status,
                      List<Component> details, List<Action> actions) {
        public Row {
            details = List.copyOf(details);
            actions = List.copyOf(actions);
        }

        public Row(String id, String title, String subtitle, String status, List<String> details, List<Action> actions) {
            this(id, Component.literal(title), Component.literal(subtitle), Component.literal(status),
                    details.stream().map(value -> (Component) Component.literal(value)).toList(), actions);
        }

        private static Row read(RegistryFriendlyByteBuf buf) {
            return new Row(buf.readUtf(ID_LIMIT), readText(buf), readText(buf),
                    readText(buf), readList(buf, 20, ManagementPayloads::readText),
                    readList(buf, ACTION_LIMIT, Action::read));
        }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeUtf(id, ID_LIMIT);
            writeText(title, buf);
            writeText(subtitle, buf);
            writeText(status, buf);
            writeList(buf, details, 20, ManagementPayloads::writeText);
            writeList(buf, actions, ACTION_LIMIT, Action::write);
        }
    }

    public record Action(String id, Component label, String icon, Component lockReason, Component confirmation,
                         List<Field> fields) {
        public Action {
            fields = List.copyOf(fields);
        }

        public Action(String id, String label, String icon, String lockReason, String confirmation, List<Field> fields) {
            this(id, Component.literal(label), icon, Component.literal(lockReason), Component.literal(confirmation), fields);
        }

        private static Action read(RegistryFriendlyByteBuf buf) {
            return new Action(buf.readUtf(ID_LIMIT), readText(buf), buf.readUtf(ID_LIMIT),
                    readText(buf), readText(buf), readList(buf, FIELD_LIMIT, Field::read));
        }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeUtf(id, ID_LIMIT);
            writeText(label, buf);
            buf.writeUtf(icon, ID_LIMIT);
            writeText(lockReason, buf);
            writeText(confirmation, buf);
            writeList(buf, fields, FIELD_LIMIT, Field::write);
        }
    }

    public record Field(Component label, Component hint, String initial, int maxLength, List<Choice> choices) {
        public Field {
            if (maxLength < 1 || maxLength > INPUT_LIMIT || initial.length() > maxLength) {
                throw new IllegalArgumentException("Invalid management field length");
            }
            choices = List.copyOf(choices);
        }

        public Field(String label, String hint, String initial, int maxLength) {
            this(label, hint, initial, maxLength, List.of());
        }

        public Field(Component label, Component hint, String initial, int maxLength) {
            this(label, hint, initial, maxLength, List.of());
        }

        public Field(String label, String hint, String initial, int maxLength, List<Choice> choices) {
            this(Component.literal(label), Component.literal(hint), initial, maxLength, choices);
        }

        private static Field read(RegistryFriendlyByteBuf buf) {
            return new Field(readText(buf), readText(buf), buf.readUtf(INPUT_LIMIT),
                    buf.readVarInt(), readList(buf, 24, Choice::read));
        }

        private void write(RegistryFriendlyByteBuf buf) {
            writeText(label, buf);
            writeText(hint, buf);
            buf.writeUtf(initial, INPUT_LIMIT);
            buf.writeVarInt(maxLength);
            writeList(buf, choices, 24, Choice::write);
        }
    }

    public record Choice(String id, Component label, String icon, int color) {
        public Choice(String id, String label, String icon, int color) {
            this(id, Component.literal(label), icon, color);
        }

        private static Choice read(RegistryFriendlyByteBuf buf) {
            return new Choice(buf.readUtf(ID_LIMIT), readText(buf), buf.readUtf(ID_LIMIT), buf.readInt());
        }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeUtf(id, ID_LIMIT);
            writeText(label, buf);
            buf.writeUtf(icon, ID_LIMIT);
            buf.writeInt(color);
        }
    }

    /** Coordinates are inclusive world block coordinates. A point has equal minimum and maximum. */
    public record MapPoint(String id, Component label, String kind, String dimension, int x, int z,
                           int maxX, int maxZ, int color) {
        public MapPoint(String id, String label, String kind, String dimension, int x, int z, int color) {
            this(id, Component.literal(label), kind, dimension, x, z, x, z, color);
        }

        public MapPoint(String id, String label, String kind, String dimension, int x, int z, int maxX, int maxZ, int color) {
            this(id, Component.literal(label), kind, dimension, x, z, maxX, maxZ, color);
        }

        public MapPoint(String id, Component label, String kind, String dimension, int x, int z, int color) {
            this(id, label, kind, dimension, x, z, x, z, color);
        }

        private static MapPoint read(RegistryFriendlyByteBuf buf) {
            return new MapPoint(buf.readUtf(ID_LIMIT), readText(buf), buf.readUtf(ID_LIMIT),
                    buf.readUtf(ID_LIMIT), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt());
        }

        private void write(RegistryFriendlyByteBuf buf) {
            buf.writeUtf(id, ID_LIMIT);
            writeText(label, buf);
            buf.writeUtf(kind, ID_LIMIT);
            buf.writeUtf(dimension, ID_LIMIT);
            buf.writeInt(x);
            buf.writeInt(z);
            buf.writeInt(maxX);
            buf.writeInt(maxZ);
            buf.writeInt(color);
        }
    }

    private static Component readText(RegistryFriendlyByteBuf buf) {
        return ComponentSerialization.STREAM_CODEC.decode(buf);
    }

    private static void writeText(Component value, RegistryFriendlyByteBuf buf) {
        ComponentSerialization.STREAM_CODEC.encode(buf, value);
    }

    private static <T extends CustomPacketPayload> Type<T> payloadType(String path) {
        return new Type<>(Identifier.fromNamespaceAndPath("kingdomsofmc", path));
    }

    private static <T> List<T> readList(RegistryFriendlyByteBuf buf, int limit, StreamCodecDecoder<T> reader) {
        int size = buf.readVarInt();
        if (size < 0 || size > limit) {
            throw new DecoderException("Invalid management list length: " + size);
        }
        var entries = new ArrayList<T>(size);
        for (int i = 0; i < size; i++) {
            entries.add(reader.read(buf));
        }
        return entries;
    }

    private static <T> void writeList(RegistryFriendlyByteBuf buf, List<T> entries, int limit,
                                      StreamCodecEncoder<T> writer) {
        if (entries.size() > limit) {
            throw new EncoderException("Invalid management list length: " + entries.size());
        }
        buf.writeVarInt(entries.size());
        for (T entry : entries) {
            writer.write(entry, buf);
        }
    }

    @FunctionalInterface
    private interface StreamCodecDecoder<T> {
        T read(RegistryFriendlyByteBuf buf);
    }

    @FunctionalInterface
    private interface StreamCodecEncoder<T> {
        void write(T value, RegistryFriendlyByteBuf buf);
    }
}
