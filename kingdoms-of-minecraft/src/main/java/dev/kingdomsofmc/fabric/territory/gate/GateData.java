package dev.kingdomsofmc.fabric.territory.gate;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.util.StringRepresentable;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

final class GateData extends SavedData {
    private static final int SCHEMA = 2;
    static final int MAX_GATES = 512;
    static final int MAX_HEALTH = 500;
    private static final Codec<GateData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.intRange(1, SCHEMA).fieldOf("schema").forGetter(data -> SCHEMA),
            Entry.CODEC.listOf(0, MAX_GATES).fieldOf("gates").forGetter(data -> List.copyOf(data.gates.values()))
    ).apply(instance, GateData::new));

    static final SavedDataType<GateData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "realm_gates"),
            () -> new GateData(SCHEMA, List.of()), CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    final Map<UUID, Entry> gates = new LinkedHashMap<>();

    private GateData(int schema, List<Entry> gates) {
        for (Entry gate : gates) {
            // Old natural fence rows shared CLOSED with the default approach-only behavior.
            if (schema == 1 && gate.naturalSite.isPresent() && !gate.large && !gate.destroyed()
                    && gate.mode == GateService.Mode.CLOSED) gate.mode = GateService.Mode.AUTO;
            this.gates.put(gate.id, gate);
        }
        if (schema < SCHEMA) setDirty();
    }

    record Breach(UUID attacker, UUID defender, UUID territory, long expires) {
        private static final Codec<Breach> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("attacker").forGetter(Breach::attacker),
                UUIDUtil.CODEC.fieldOf("defender").forGetter(Breach::defender),
                UUIDUtil.CODEC.fieldOf("territory").forGetter(Breach::territory),
                Codec.LONG.fieldOf("expires").forGetter(Breach::expires)
        ).apply(instance, Breach::new));
    }

    record Staff(UUID id, BlockPos post, Optional<VillageDefense.Assignment> previous) {
        private static final Codec<Staff> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("id").forGetter(Staff::id),
                BlockPos.CODEC.fieldOf("post").forGetter(Staff::post),
                VillageDefense.Assignment.CODEC.optionalFieldOf("previous_duty").forGetter(Staff::previous)
        ).apply(instance, Staff::new));
    }

    static final class Entry {
        private static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("id").forGetter(gate -> gate.id),
                Codec.STRING.fieldOf("name").forGetter(gate -> gate.name),
                Identifier.CODEC.fieldOf("dimension").forGetter(gate -> gate.dimension),
                GateShape.CODEC.fieldOf("aperture").forGetter(gate -> gate.shape),
                UUIDUtil.CODEC.optionalFieldOf("native_site").forGetter(gate -> gate.naturalSite),
                StringRepresentable.fromEnum(GateService.Mode::values).fieldOf("mode").forGetter(gate -> gate.mode),
                Staff.CODEC.listOf(0, 8).fieldOf("staff").forGetter(gate -> List.copyOf(gate.staff)),
                Codec.intRange(0, 8).optionalFieldOf("initial_staff", 0).forGetter(gate -> gate.initialStaff),
                // Prior saves include approach coordinates, which are no longer needed once the row is open.
                Breach.CODEC.optionalFieldOf("siege_lane").forGetter(gate -> Optional.ofNullable(gate.breach)),
                Codec.intRange(0, MAX_HEALTH).optionalFieldOf("health", MAX_HEALTH).forGetter(gate -> gate.health),
                Codec.BOOL.optionalFieldOf("panel", false).forGetter(gate -> gate.panel),
                Codec.BOOL.optionalFieldOf("raised", false).forGetter(gate -> gate.raised),
                Codec.BOOL.optionalFieldOf("large", false).forGetter(gate -> gate.large),
                Codec.intRange(0, GatePanel.LIFT).optionalFieldOf("lift", 0).forGetter(gate -> gate.lift),
                Codec.BOOL.optionalFieldOf("target_raised", false).forGetter(gate -> gate.targetRaised),
                Codec.LONG.optionalFieldOf("large_alert_until", 0L).forGetter(gate -> gate.alertUntil)
        ).apply(instance, Entry::new));

        final UUID id;
        final String name;
        final Identifier dimension;
        final GateShape shape;
        final Optional<UUID> naturalSite;
        final List<Staff> staff;
        GateService.Mode mode;
        int initialStaff;
        Breach breach;
        int health;
        boolean panel;
        boolean raised;
        final boolean large;
        int lift;
        boolean targetRaised;
        long alertUntil;

        Entry(UUID id, String name, Identifier dimension, GateShape shape, Optional<UUID> naturalSite) {
            this(id, name, dimension, shape, naturalSite, false);
        }

        Entry(UUID id, String name, Identifier dimension, GateShape shape, Optional<UUID> naturalSite, boolean large) {
            this(id, name, dimension, shape, naturalSite, large || naturalSite.isPresent() ? GateService.Mode.AUTO : GateService.Mode.CLOSED,
                    List.of(), 0, Optional.empty(), MAX_HEALTH, large, false, large, 0, false, 0);
        }

        private Entry(UUID id, String name, Identifier dimension, GateShape shape, Optional<UUID> naturalSite,
                      GateService.Mode mode, List<Staff> staff, int initialStaff, Optional<Breach> breach,
                      int health, boolean panel, boolean raised, boolean large, int lift, boolean targetRaised,
                      long alertUntil) {
            this.id = id;
            this.name = name;
            this.dimension = dimension;
            this.shape = shape;
            this.naturalSite = naturalSite;
            this.mode = mode;
            this.staff = new ArrayList<>(staff);
            this.initialStaff = initialStaff;
            this.breach = breach.orElse(null);
            this.health = health;
            this.panel = panel || large;
            this.raised = large ? lift == GatePanel.LIFT : raised;
            this.large = large;
            this.lift = lift;
            this.targetRaised = targetRaised;
            this.alertUntil = alertUntil;
        }

        boolean destroyed() {
            return health == 0;
        }

        boolean scheduled() {
            return large || naturalSite.isPresent();
        }

        boolean moving() {
            return large && !destroyed() && lift != (targetRaised ? GatePanel.LIFT : 0);
        }
    }
}
