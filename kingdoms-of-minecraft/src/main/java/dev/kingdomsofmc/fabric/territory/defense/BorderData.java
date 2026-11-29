package dev.kingdomsofmc.fabric.territory.defense;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class BorderData extends SavedData {
    static final int MAX_WALLS = 24_576;
    static final int MAX_RANGES = 512;
    static final int MIN_RANGE = 1;
    static final int MAX_RANGE = 32;

    static final SavedDataType<BorderData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "border_defense"), BorderData::new, codec(),
            DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    final Map<UUID, Wall> walls = new LinkedHashMap<>();
    final Map<UUID, Integer> ranges = new LinkedHashMap<>();
    final Set<UUID> retiredNatural = new HashSet<>();

    private BorderData() {}

    private BorderData(int version, List<Wall> walls, List<Range> ranges, List<UUID> retired) {
        for (var wall : walls) this.walls.put(wall.id(), wall);
        for (var range : ranges) this.ranges.put(range.realm(), range.blocks());
        this.retiredNatural.addAll(retired);
    }

    private static Codec<BorderData> codec() {
        return RecordCodecBuilder.create(instance -> instance.group(
                Codec.intRange(1, 1).fieldOf("schema").forGetter(data -> 1),
                Wall.CODEC.listOf(0, MAX_WALLS).fieldOf("walls").forGetter(data -> List.copyOf(data.walls.values())),
                Range.CODEC.listOf(0, MAX_RANGES).fieldOf("ranges").forGetter(data -> data.ranges.entrySet().stream()
                        .map(entry -> new Range(entry.getKey(), entry.getValue())).toList()),
                UUIDUtil.CODEC.listOf(0, MAX_WALLS).optionalFieldOf("retired", List.of())
                        .forGetter(data -> data.retiredNatural.stream().sorted().toList())
        ).apply(instance, BorderData::new));
    }

    record Wall(UUID id, String name, Identifier dimension, WallSpan span, boolean natural) {
        static final Codec<Wall> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("id").forGetter(Wall::id),
                Codec.STRING.fieldOf("name").forGetter(Wall::name),
                Identifier.CODEC.fieldOf("dimension").forGetter(Wall::dimension),
                WallSpan.CODEC.fieldOf("span").forGetter(Wall::span),
                Codec.BOOL.fieldOf("natural").forGetter(Wall::natural)
        ).apply(instance, Wall::new));
    }

    private record Range(UUID realm, int blocks) {
        static final Codec<Range> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("realm").forGetter(Range::realm),
                Codec.intRange(MIN_RANGE, MAX_RANGE).fieldOf("blocks").forGetter(Range::blocks)
        ).apply(instance, Range::new));
    }
}
