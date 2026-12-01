package dev.kingdomsofmc.fabric.medieval.settlement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

final class SettlementData extends SavedData {
    static final int MAX_SETTLEMENTS = 128;
    static final int MAX_LINKS = 512;
    static final int MAX_UNITS = 512;

    private static final Codec<SettlementData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.intRange(1, 1).fieldOf("schema").forGetter(data -> 1),
            Site.CODEC.listOf(0, MAX_SETTLEMENTS).fieldOf("settlements")
                    .forGetter(data -> List.copyOf(data.sites.values())),
            Link.CODEC.listOf(0, MAX_LINKS).fieldOf("linked_golems")
                    .forGetter(data -> List.copyOf(data.links.values())),
            Home.CODEC.listOf(0, MAX_SETTLEMENTS * MAX_UNITS).optionalFieldOf("civilian_homes", List.of())
                    .forGetter(data -> List.copyOf(data.homes.values())),
            PendingOccupation.CODEC.listOf(0, MAX_SETTLEMENTS).optionalFieldOf("pending_occupations", List.of())
                    .forGetter(data -> data.pendingOccupations.entrySet().stream()
                            .map(entry -> new PendingOccupation(entry.getKey(), entry.getValue())).toList())
    ).apply(instance, (version, sites, links, homes, occupations) -> new SettlementData(sites, links, homes, occupations)));

    static final SavedDataType<SettlementData> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "medieval_settlements"),
            () -> new SettlementData(List.of(), List.of(), List.of(), List.of()), CODEC,
            DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    final Map<UUID, Site> sites = new LinkedHashMap<>();
    final Map<UUID, Link> links = new LinkedHashMap<>();
    final Map<UUID, Home> homes = new LinkedHashMap<>();
    final Map<UUID, UUID> pendingOccupations = new LinkedHashMap<>();

    private SettlementData(List<Site> sites, List<Link> links, List<Home> homes, List<PendingOccupation> occupations) {
        sites.forEach(site -> this.sites.put(site.id, site));
        links.forEach(link -> this.links.put(link.golem(), link));
        homes.forEach(home -> this.homes.put(home.resident(), home));
        occupations.forEach(occupation -> pendingOccupations.put(occupation.site(), occupation.winner()));
    }

    private record PendingOccupation(UUID site, UUID winner) {
        private static final Codec<PendingOccupation> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("site").forGetter(PendingOccupation::site),
                UUIDUtil.CODEC.fieldOf("winner").forGetter(PendingOccupation::winner)
        ).apply(instance, PendingOccupation::new));
    }

    static final class Site {
        private static final Codec<Site> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("id").forGetter(site -> site.id),
                Identifier.CODEC.fieldOf("dimension").forGetter(site -> site.dimension),
                BlockPos.CODEC.fieldOf("center").forGetter(site -> site.center),
                Codec.STRING.fieldOf("province").forGetter(site -> site.province),
                Codec.STRING.fieldOf("scale").forGetter(site -> site.scale),
                Codec.BOOL.fieldOf("adopted").forGetter(site -> site.adopted),
                Codec.BOOL.fieldOf("initialized").forGetter(site -> site.initialized),
                Codec.BOOL.fieldOf("occupied").forGetter(site -> site.occupied),
                UUIDUtil.CODEC.optionalFieldOf("ruler").forGetter(site -> Optional.ofNullable(site.ruler)),
                UUIDUtil.CODEC.optionalFieldOf("successor").forGetter(site -> Optional.ofNullable(site.successor)),
                Codec.LONG.fieldOf("vacant_since").forGetter(site -> site.vacantSince),
                Codec.INT.fieldOf("spawn_serial").forGetter(site -> site.serial),
                Unit.CODEC.listOf(0, MAX_UNITS).fieldOf("units").forGetter(site -> List.copyOf(site.units.values())),
                Codec.intRange(CityLayout.LEGACY_WIDTH, KingdomOptions.MAX_CITY_WIDTH)
                        .optionalFieldOf("city_width", CityLayout.LEGACY_WIDTH).forGetter(Site::width),
                Codec.BOOL.optionalFieldOf("city_populated", false).forGetter(site -> site.populated),
                Formation.CODEC.optionalFieldOf("modern_population").forGetter(site -> site.formation)
        ).apply(instance, Site::new));

        final UUID id;
        final Identifier dimension;
        final BlockPos center;
        final String province;
        final String scale;
        final boolean adopted;
        final CityLayout city;
        final Optional<Formation> formation;
        boolean initialized;
        boolean occupied;
        boolean populated;
        UUID ruler;
        UUID successor;
        long vacantSince;
        int serial;
        int workCursor;
        final Map<UUID, Unit> units = new LinkedHashMap<>();

        Site(UUID id, Identifier dimension, BlockPos center, String province, String scale, boolean adopted) {
            this(id, dimension, center, province, scale, adopted, CityLayout.LEGACY_WIDTH);
        }

        Site(UUID id, Identifier dimension, BlockPos center, String province, String scale, boolean adopted, int width) {
            this(id, dimension, center, province, scale, adopted, width, false);
        }

        Site(UUID id, Identifier dimension, BlockPos center, String province, String scale,
             boolean adopted, int width, boolean modern) {
            this(id, dimension, center, province, scale, adopted, width, modern, 0);
        }

        Site(UUID id, Identifier dimension, BlockPos center, String province, String scale,
             boolean adopted, int width, boolean modern, int houseVersion) {
            this(id, dimension, center, province, scale, adopted, false, false, Optional.empty(),
                    Optional.empty(), -1L, 0, List.of(), width, false,
                    modern ? Optional.of(Formation.configured(KingdomOptions.Scale.valueOf(scale.toUpperCase(Locale.ROOT)), houseVersion))
                            : Optional.empty());
        }

        private Site(UUID id, Identifier dimension, BlockPos center, String province, String scale, boolean adopted,
                     boolean initialized, boolean occupied, Optional<UUID> ruler, Optional<UUID> successor,
                     long vacantSince, int serial, List<Unit> units, int width, boolean populated,
                     Optional<Formation> formation) {
            this.id = id;
            this.dimension = dimension;
            this.center = center.immutable();
            this.province = province;
            this.scale = scale;
            this.adopted = adopted;
            this.formation = formation;
            city = width == CityLayout.LEGACY_WIDTH ? null : new CityLayout(center, width, cityScale(), formation.isPresent(),
                    formation.map(Formation::houseVersion).orElse(0));
            this.initialized = initialized;
            this.occupied = occupied;
            this.populated = populated;
            this.ruler = ruler.orElse(null);
            this.successor = successor.orElse(null);
            this.vacantSince = vacantSince;
            this.serial = serial;
            units.forEach(unit -> this.units.put(unit.id(), unit));
        }

        int width() { return city == null ? CityLayout.LEGACY_WIDTH : city.width(); }

        KingdomOptions.Scale cityScale() { return KingdomOptions.Scale.valueOf(scale.toUpperCase(Locale.ROOT)); }
    }

    /** Freeze new founder targets when a city is first discovered. */
    record Formation(int civilians, int guards, int golems, int houseVersion) {
        private static final Codec<Formation> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.intRange(0, 200).fieldOf("civilians").forGetter(Formation::civilians),
                Codec.intRange(0, 100).fieldOf("guards").forGetter(Formation::guards),
                Codec.intRange(0, 15).fieldOf("golems").forGetter(Formation::golems),
                Codec.INT.optionalFieldOf("house_version", 0).forGetter(Formation::houseVersion)
        ).apply(instance, Formation::new));

        Formation(int civilians, int guards, int golems) {
            this(civilians, guards, golems, 0);
        }

        static Formation configured(KingdomOptions.Scale scale, int houseVersion) {
            var options = KingdomOptions.current();
            int civilians = Math.min(options.civilianCap(), options.profile(scale).civilians());
            return new Formation(civilians, options.modernGuardTarget(scale), options.modernGolemTarget(scale), houseVersion);
        }
    }

    record Unit(UUID id, Duty duty, boolean dead, long changedAt, Optional<BlockPos> post, boolean mobile) {
        Unit(UUID id, Duty duty, boolean dead, long changedAt) {
            this(id, duty, dead, changedAt, Optional.empty(), false);
        }

        Unit died(long now) {
            return new Unit(id, duty, true, now, post, mobile);
        }

        private static final Codec<Unit> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("id").forGetter(Unit::id),
                Duty.CODEC.fieldOf("duty").forGetter(Unit::duty),
                Codec.BOOL.fieldOf("dead").forGetter(Unit::dead),
                Codec.LONG.fieldOf("changed_at").forGetter(Unit::changedAt),
                BlockPos.CODEC.optionalFieldOf("duty_post").forGetter(Unit::post),
                Codec.BOOL.optionalFieldOf("mobile_patrol", false).forGetter(Unit::mobile)
        ).apply(instance, Unit::new));
    }

    record Link(UUID golem, UUID owner, UUID smith, Identifier dimension, BlockPos forge) {
        private static final Codec<Link> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("golem").forGetter(Link::golem),
                UUIDUtil.CODEC.fieldOf("owner").forGetter(Link::owner),
                UUIDUtil.CODEC.fieldOf("smith").forGetter(Link::smith),
                Identifier.CODEC.fieldOf("dimension").forGetter(Link::dimension),
                BlockPos.CODEC.fieldOf("forge").forGetter(Link::forge)
        ).apply(instance, Link::new));
    }

    record Home(UUID resident, UUID group, Identifier dimension, BlockPos entrance, BlockPos bed, boolean designated) {
        private static final Codec<Home> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("resident").forGetter(Home::resident),
                UUIDUtil.CODEC.fieldOf("group").forGetter(Home::group),
                Identifier.CODEC.fieldOf("dimension").forGetter(Home::dimension),
                BlockPos.CODEC.fieldOf("entrance").forGetter(Home::entrance),
                BlockPos.CODEC.fieldOf("bed").forGetter(Home::bed),
                Codec.BOOL.optionalFieldOf("designated", false).forGetter(Home::designated)
        ).apply(instance, Home::new));
    }
}
