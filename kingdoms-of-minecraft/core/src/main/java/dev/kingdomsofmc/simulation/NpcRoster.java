package dev.kingdomsofmc.simulation;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Server-side profiles keyed by the actual Minecraft entity UUID. */
public final class NpcRoster {
    static final int MAX_PROFILES = 16_384;
    static final int MAX_EXPERIENCE = 9_900;
    static final long ADULT_TICKS = 24_000;
    static final long ELDER_TICKS = ADULT_TICKS * 200;
    static final long MAX_AGE_TICKS = ADULT_TICKS * 4_000;
    static final long MAX_TRAINING_TICKS = ADULT_TICKS * 7;
    static final long BIRTH_COOLDOWN_TICKS = ADULT_TICKS * 3;

    private static final List<String> MALE_NAMES = List.of("An", "Arin", "Bảo", "Darian", "Khải", "Milo");
    private static final List<String> FEMALE_NAMES = List.of("Hà", "Iona", "Lina", "Mai", "Nhi", "Talia");
    private static final List<String> SURNAMES = List.of("Alder", "Duskwood", "Lê", "Rowan", "Trần", "Vũ");

    private final Map<UUID, Profile> profiles = new LinkedHashMap<>();
    private long lastTick = -1;
    private boolean dirty;

    public enum Sex {
        MALE, FEMALE
    }

    public enum Stage {
        NEWBORN, CHILD, ADOLESCENT, ADULT, ELDER
    }

    public enum Role {
        CIVILIAN, FARMER, LUMBERJACK, MINER, BUILDER, GUARD, INFANTRY, ARCHER,
        SMITH, CROSSBOWMAN, SHIELD_GUARD, CAVALRY, ELITE;

        public boolean military() {
            return switch (this) {
                case GUARD, INFANTRY, ARCHER, CROSSBOWMAN, SHIELD_GUARD, CAVALRY, ELITE -> true;
                default -> false;
            };
        }
    }

    public record Training(Role role, long remainingTicks) {
        public Training {
            Objects.requireNonNull(role, "role");
            if (!role.military() || remainingTicks <= 0 || remainingTicks > MAX_TRAINING_TICKS) {
                throw new IllegalArgumentException("Invalid military training");
            }
        }
    }

    public record Profile(UUID id, String name, Sex sex, long ageTicks, Role role, Training training,
                          int experience, int morale, int loyalty, UUID partner, UUID mother,
                          UUID father, long birthCooldownTicks) {
        public Profile {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(sex, "sex");
            Objects.requireNonNull(role, "role");
            validateName(name);
            if (ageTicks < 0 || ageTicks > MAX_AGE_TICKS || experience < 0 || experience > MAX_EXPERIENCE
                    || morale < 0 || morale > 100 || loyalty < 0 || loyalty > 100
                    || birthCooldownTicks < 0 || birthCooldownTicks > BIRTH_COOLDOWN_TICKS) {
                throw new IllegalArgumentException("NPC profile values are out of bounds");
            }
            if (ageTicks < ADULT_TICKS && (role != Role.CIVILIAN || training != null || partner != null)) {
                throw new IllegalArgumentException("A young NPC cannot have a job, training, or partner");
            }
            if ((mother == null) != (father == null) || id.equals(partner) || id.equals(mother)
                    || id.equals(father) || (mother != null && mother.equals(father))) {
                throw new IllegalArgumentException("Invalid NPC family references");
            }
        }

        public Stage stage() {
            if (ageTicks < 2_400) {
                return Stage.NEWBORN;
            }
            if (ageTicks < 14_400) {
                return Stage.CHILD;
            }
            if (ageTicks < ADULT_TICKS) {
                return Stage.ADOLESCENT;
            }
            return ageTicks >= ELDER_TICKS ? Stage.ELDER : Stage.ADULT;
        }

        public int level() {
            return 1 + experience / 100;
        }

        Profile withRole(Role newRole, Training newTraining, int newExperience, int newMorale) {
            return new Profile(id, name, sex, ageTicks, newRole, newTraining, newExperience, newMorale, loyalty,
                    partner, mother, father, birthCooldownTicks);
        }

        Profile withFamily(UUID newPartner, long newCooldown) {
            return new Profile(id, name, sex, ageTicks, role, training, experience, morale, loyalty,
                    newPartner, mother, father, newCooldown);
        }
    }

    public static NpcRoster load(Path path) throws IOException {
        return NpcRosterFile.load(path);
    }

    public static NpcRoster loadBackup(Path path) throws IOException {
        return NpcRosterFile.loadBackup(path);
    }

    public void save(Path path) throws IOException {
        snapshot().save(path);
        dirty = false;
    }

    public record Snapshot(long lastTick, List<Profile> profiles) {
        public Snapshot {
            profiles = List.copyOf(profiles);
        }

        public void save(Path path) throws IOException {
            NpcRosterFile.save(path, lastTick, profiles);
        }
    }

    public Snapshot snapshot() {
        return new Snapshot(lastTick, all());
    }

    public Snapshot takeSnapshot() {
        Snapshot snapshot = snapshot();
        dirty = false;
        return snapshot;
    }

    public void markDirty() {
        dirty = true;
    }

    public boolean dirty() {
        return dirty;
    }

    public Optional<Profile> find(UUID id) {
        return Optional.ofNullable(profiles.get(id));
    }

    public List<Profile> all() {
        return List.copyOf(profiles.values());
    }

    public Profile register(UUID id, String name, boolean adult) {
        Objects.requireNonNull(id, "id");
        Profile previous = profiles.get(id);
        if (previous != null) {
            return previous;
        }
        ensureCapacity();
        return update(newProfile(id, name, adult ? ADULT_TICKS : 0, null, null));
    }

    public int remainingCapacity() {
        return MAX_PROFILES - profiles.size();
    }

    /** Validate all profiles before updating. A zero training duration commissions a ready military hire. */
    public void recruitBatch(List<UUID> citizens, Role role, int trainingTicks) {
        recruitBatch(citizens, role, trainingTicks, () -> {});
    }

    /** Finalize a hire against its staged roles, restoring the previous profiles if delivery fails. */
    public void recruitBatch(List<UUID> citizens, Role role, int trainingTicks, Runnable deliver) {
        recruitBatch(citizens, role, trainingTicks, deliver, true, ADULT_TICKS);
    }

    /** Admit a resident as a civilian while preserving their age and any existing family profile. */
    public void recruitCivilian(UUID citizen, long ticksUntilAdult, Runnable deliver) {
        long initialAge = ADULT_TICKS - Math.clamp(ticksUntilAdult, 0, ADULT_TICKS);
        recruitBatch(List.of(citizen), Role.CIVILIAN, 0, deliver, false, initialAge);
    }

    private void recruitBatch(List<UUID> citizens, Role role, int trainingTicks, Runnable deliver,
                              boolean adultOnly, long initialAge) {
        Objects.requireNonNull(role, "role");
        Training training = role.military() && trainingTicks != 0 ? new Training(role, trainingTicks) : null;
        var staged = new LinkedHashMap<UUID, Profile>();
        var previous = new LinkedHashMap<UUID, Profile>();
        int added = 0;
        for (UUID id : citizens) {
            Objects.requireNonNull(id, "citizen");
            Profile profile = profiles.get(id);
            previous.put(id, profile);
            if (profile == null) {
                profile = newProfile(id, null, initialAge, null, null);
                added++;
            }
            if ((adultOnly && profile.ageTicks() < ADULT_TICKS) || profile.role().military() || profile.training() != null) {
                throw new IllegalStateException("Only available adult civilians can join this recruitment.");
            }
            Profile recruited = profile.withRole(training == null ? role : Role.CIVILIAN, training,
                    profile.experience(), profile.morale());
            if (staged.putIfAbsent(id, recruited) != null) throw new IllegalArgumentException("Duplicate recruitment candidate.");
        }
        if (added > remainingCapacity()) throw new IllegalStateException("NPC roster is full.");
        staged.values().forEach(this::update);
        try {
            deliver.run();
        } catch (RuntimeException failure) {
            previous.forEach((id, profile) -> {
                if (profile == null) profiles.remove(id);
                else profiles.put(id, profile);
            });
            throw failure;
        }
    }

    public void standDown(UUID id) {
        Profile profile = profiles.get(id);
        if (profile != null && (profile.role().military() || profile.training() != null)) {
            update(profile.withRole(Role.CIVILIAN, null, profile.experience(), profile.morale()));
        }
    }

    public boolean remove(UUID id) {
        Profile removed = profiles.remove(id);
        if (removed == null) {
            return false;
        }
        if (removed.partner() != null) {
            Profile partner = profiles.get(removed.partner());
            if (partner != null && id.equals(partner.partner())) {
                update(partner.withFamily(null, partner.birthCooldownTicks()));
            }
        }
        dirty = true;
        return true;
    }

    public Profile assign(UUID id, Role role) {
        Objects.requireNonNull(role, "role");
        if (role.military()) {
            throw new IllegalArgumentException("Use military training to assign that role");
        }
        Profile profile = requireAdult(id);
        if (profile.training() != null) {
            throw new IllegalStateException("NPC is already training");
        }
        return update(profile.withRole(role, null, profile.experience(), profile.morale()));
    }

    /** Free an excess construction slot without changing the resident's training or family. */
    public void releaseBuilder(UUID id) {
        Profile profile = profiles.get(id);
        if (profile != null && profile.role() == Role.BUILDER) {
            update(profile.withRole(Role.CIVILIAN, profile.training(), profile.experience(), profile.morale()));
        }
    }

    public Profile train(UUID id, Role role, long now, int durationTicks) {
        Training training = new Training(role, durationTicks);
        advance(now);
        Profile profile = requireAdult(id);
        if (profile.training() != null || profile.role() == role) {
            throw new IllegalStateException("NPC already has that role or is training");
        }
        return update(profile.withRole(profile.role(), training, profile.experience(), profile.morale()));
    }

    /** Adopt an already trained adult from a generated garrison. */
    public Profile commission(UUID id, Role role) {
        if (!role.military()) throw new IllegalArgumentException("A garrison requires a military role");
        Profile profile = requireAdult(id);
        if (profile.role() == role && profile.training() == null) return profile;
        return update(profile.withRole(role, null, profile.experience(), profile.morale()));
    }

    public Profile addExperience(UUID id, int amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("Experience awarded must be positive");
        }
        Profile profile = requireAdult(id);
        int gained = Math.min(amount, MAX_EXPERIENCE - profile.experience());
        return update(profile.withRole(profile.role(), profile.training(), profile.experience() + gained,
                profile.morale()));
    }

    /** Uses an absolute game clock. A restored world clock starts a new baseline on rollback. */
    public void advance(long now) {
        if (now < 0) {
            throw new IllegalArgumentException("Game tick must be nonnegative");
        }
        if (now == lastTick) {
            return;
        }
        long elapsed = lastTick < 0 ? 0 : Math.max(0, now - lastTick);
        lastTick = now;
        if (profiles.isEmpty()) {
            return;
        }
        dirty = true;
        if (elapsed > 0) {
            profiles.replaceAll((id, profile) -> advance(profile, elapsed));
        }
    }

    /**
     * Records a relationship between unrelated adults. The adapter validates realm membership and
     * in-world prerequisites before calling this method.
     */
    public void linkPartners(UUID first, UUID second) {
        Profile one = requireAdult(first);
        Profile two = requireAdult(second);
        if (one.stage() != Stage.ADULT || two.stage() != Stage.ADULT || one.sex() == two.sex()
                || one.partner() != null || two.partner() != null || related(one, two)) {
            throw new IllegalStateException("NPC profiles are ineligible to form a family");
        }
        update(one.withFamily(second, one.birthCooldownTicks()));
        update(two.withFamily(first, two.birthCooldownTicks()));
    }

    /** Records a child after the adapter has verified housing, food, safety, and entity creation. */
    public Profile registerChild(UUID child, String name, UUID first, UUID second) {
        Objects.requireNonNull(child, "child");
        ensureCapacity();
        if (profiles.containsKey(child)) {
            throw new IllegalStateException("NPC is already registered");
        }
        Profile one = requireAdult(first);
        Profile two = requireAdult(second);
        if (!second.equals(one.partner()) || !first.equals(two.partner()) || one.stage() != Stage.ADULT
                || two.stage() != Stage.ADULT || one.birthCooldownTicks() > 0 || two.birthCooldownTicks() > 0) {
            throw new IllegalStateException("NPC profiles are ineligible to grow their family");
        }
        UUID mother = one.sex() == Sex.FEMALE ? first : second;
        UUID father = one.sex() == Sex.MALE ? first : second;
        Profile baby = newProfile(child, name, 0, mother, father);
        update(one.withFamily(second, BIRTH_COOLDOWN_TICKS));
        update(two.withFamily(first, BIRTH_COOLDOWN_TICKS));
        return update(baby);
    }

    static NpcRoster restore(long lastTick, List<Profile> saved) {
        if (lastTick < -1 || saved.size() > MAX_PROFILES) {
            throw new IllegalArgumentException("Invalid saved roster size or clock");
        }
        NpcRoster roster = new NpcRoster();
        roster.lastTick = lastTick;
        for (Profile profile : saved) {
            if (roster.profiles.putIfAbsent(profile.id(), profile) != null) {
                throw new IllegalArgumentException("Duplicate NPC profile");
            }
        }
        for (Profile profile : saved) {
            if (profile.partner() == null) {
                continue;
            }
            Profile partner = roster.profiles.get(profile.partner());
            if (partner == null || !profile.id().equals(partner.partner()) || partner.sex() == profile.sex()
                    || related(profile, partner)) {
                throw new IllegalArgumentException("Invalid saved NPC partners");
            }
        }
        return roster;
    }

    private static Profile advance(Profile profile, long elapsed) {
        long age = profile.ageTicks() + Math.min(elapsed, MAX_AGE_TICKS - profile.ageTicks());
        Training training = profile.training();
        Role role = profile.role();
        int experience = profile.experience();
        int morale = profile.morale();
        if (training != null) {
            long remaining = training.remainingTicks() - elapsed;
            if (remaining > 0) {
                training = new Training(training.role(), remaining);
            } else {
                role = training.role();
                experience = Math.min(MAX_EXPERIENCE, experience + 25);
                morale = Math.min(100, morale + 3);
                training = null;
            }
        }
        return new Profile(profile.id(), profile.name(), profile.sex(), age, role, training, experience,
                morale, profile.loyalty(), profile.partner(), profile.mother(), profile.father(),
                Math.max(0, profile.birthCooldownTicks() - elapsed));
    }

    private Profile requireAdult(UUID id) {
        Profile profile = profiles.get(id);
        if (profile == null) {
            throw new IllegalArgumentException("NPC profile does not exist");
        }
        if (profile.ageTicks() < ADULT_TICKS) {
            throw new IllegalStateException("NPC must be an adult");
        }
        return profile;
    }

    private void ensureCapacity() {
        if (profiles.size() >= MAX_PROFILES) {
            throw new IllegalStateException("NPC roster is full");
        }
    }

    private Profile update(Profile profile) {
        Profile previous = profiles.put(profile.id(), profile);
        dirty |= !profile.equals(previous);
        return profile;
    }

    private static Profile newProfile(UUID id, String name, long age, UUID mother, UUID father) {
        Sex sex = defaultSex(id);
        String storedName = name == null ? "" : name.strip();
        return new Profile(id, storedName, sex, age, Role.CIVILIAN, null, 0, 70, 70,
                null, mother, father, 0);
    }

    public static Sex defaultSex(UUID id) {
        return (id.hashCode() & 1) == 0 ? Sex.FEMALE : Sex.MALE;
    }

    public static String legacyGeneratedName(UUID id) {
        int seed = id.hashCode();
        List<String> names = defaultSex(id) == Sex.FEMALE ? FEMALE_NAMES : MALE_NAMES;
        return names.get(Math.floorMod(seed >> 1, names.size())) + " "
                + SURNAMES.get(Math.floorMod(seed >> 5, SURNAMES.size()));
    }

    private static boolean related(Profile one, Profile two) {
        if (one.id().equals(two.id()) || one.id().equals(two.mother()) || one.id().equals(two.father())
                || two.id().equals(one.mother()) || two.id().equals(one.father())) {
            return true;
        }
        return one.mother() != null && (one.mother().equals(two.mother()) || one.father().equals(two.father()));
    }

    private static void validateName(String name) {
        if (name == null || name.length() > 64 || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("NPC name field must contain at most 64 characters without control characters");
        }
    }
}
