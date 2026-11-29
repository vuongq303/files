package dev.kingdomsofmc.fabric.territory.gate;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
    static final int MAX_GATES = 512;
    private static final Codec<GateData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.intRange(1, 1).fieldOf("schema").forGetter(data -> 1),
            Entry.CODEC.listOf(0, MAX_GATES).fieldOf("gates").forGetter(data -> List.copyOf(data.gates.values()))
    ).apply(instance, (version, entries) -> new GateData(entries)));

    static final SavedDataType<GateData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "realm_gates"),
            () -> new GateData(List.of()), CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    final Map<UUID, Entry> gates = new LinkedHashMap<>();

    private GateData(List<Entry> gates) {
        for (Entry gate : gates) this.gates.put(gate.id, gate);
    }

    record Lane(UUID attacker, UUID defender, UUID territory, Direction outward, int approach, long expires) {
        private static final Codec<Lane> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("attacker").forGetter(Lane::attacker),
                UUIDUtil.CODEC.fieldOf("defender").forGetter(Lane::defender),
                UUIDUtil.CODEC.fieldOf("territory").forGetter(Lane::territory),
                Direction.CODEC.fieldOf("outward").forGetter(Lane::outward),
                Codec.intRange(1, GateShape.MAX_APPROACH).fieldOf("approach").forGetter(Lane::approach),
                Codec.LONG.fieldOf("expires").forGetter(Lane::expires)
        ).apply(instance, Lane::new));
    }

    record Staff(UUID id, BlockPos post, Optional<VillageDefense.Assignment> previous) {
        private static final Codec<VillageDefense.Assignment> PRIOR_DUTY = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("settlement").forGetter(VillageDefense.Assignment::settlement),
                StringRepresentable.fromEnum(VillageDefense.Role::values).fieldOf("role")
                        .forGetter(VillageDefense.Assignment::role),
                BlockPos.CODEC.fieldOf("station").forGetter(VillageDefense.Assignment::station),
                BlockPos.CODEC.listOf(0, 12).fieldOf("patrol").forGetter(VillageDefense.Assignment::patrol)
        ).apply(instance, VillageDefense.Assignment::new));

        private static final Codec<Staff> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("id").forGetter(Staff::id),
                BlockPos.CODEC.fieldOf("post").forGetter(Staff::post),
                PRIOR_DUTY.optionalFieldOf("previous_duty").forGetter(Staff::previous)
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
                Lane.CODEC.optionalFieldOf("siege_lane").forGetter(gate -> Optional.ofNullable(gate.lane))
        ).apply(instance, Entry::new));

        final UUID id;
        final String name;
        final Identifier dimension;
        final GateShape shape;
        final Optional<UUID> naturalSite;
        final List<Staff> staff;
        GateService.Mode mode;
        int initialStaff;
        Lane lane;

        Entry(UUID id, String name, Identifier dimension, GateShape shape, Optional<UUID> naturalSite) {
            this(id, name, dimension, shape, naturalSite, GateService.Mode.CLOSED, List.of(), 0, Optional.empty());
        }

        private Entry(UUID id, String name, Identifier dimension, GateShape shape, Optional<UUID> naturalSite,
                      GateService.Mode mode, List<Staff> staff, int initialStaff, Optional<Lane> lane) {
            this.id = id;
            this.name = name;
            this.dimension = dimension;
            this.shape = shape;
            this.naturalSite = naturalSite;
            this.mode = mode;
            this.staff = new ArrayList<>(staff);
            this.initialStaff = initialStaff;
            this.lane = lane.orElse(null);
        }
    }
}
