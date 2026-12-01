package dev.kingdomsofmc.fabric.wanderer;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Land;
import dev.kingdomsofmc.fabric.IronChains;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation;
import dev.kingdomsofmc.simulation.NpcRoster;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** A wanderer remains the same native villager when recruited, trained or sent to a base. */
public final class Wanderers {
    private static final String WANDERER_TAG = "kingdomsofmc.wanderer";
    private static final int MAX_UPDATES_PER_PASS = 24;
    private static final double HIRE_RANGE = 6.0;
    private static final double ORDER_RANGE = 96.0;
    private static final AttachmentType<Profile> PROFILE = AttachmentRegistry.createPersistent(
            id("wanderer_profile"), Profile.CODEC);
    private static final AttachmentType<Order> ORDER = AttachmentRegistry.createPersistent(
            id("wanderer_order"), Order.CODEC);

    private static final AttachmentType<WorkAssignment> JOB = AttachmentRegistry.createPersistent(
            id("wanderer_work"), WorkAssignment.CODEC);
    private static final AttachmentType<PastJob> INTENDED_JOB = AttachmentRegistry.createPersistent(
            id("recruited_profession"), PastJob.CODEC);
    private static final AttachmentType<Career> CAREER = AttachmentRegistry.createPersistent(
            id("resident_career"), StringRepresentable.fromEnum(Career::values));
    private static final AttachmentType<Boolean> CAREER_PENDING = AttachmentRegistry.createPersistent(
            id("resident_career_pending"), Codec.BOOL);
    private static final AttachmentType<ItemStack> CARGO = AttachmentRegistry.createPersistent(
            id("wanderer_cargo"), ItemStack.CODEC);

    private final MinecraftServer server;
    private final Kingdoms kingdoms;
    private final NpcRoster roster;
    private final Map<UUID, Villager> loaded = new LinkedHashMap<>();
    private final Map<UUID, WalkTarget> walking = new LinkedHashMap<>();
    private final Map<UUID, Long> nextWork = new LinkedHashMap<>();
    private final ArrayDeque<UUID> orders = new ArrayDeque<>();
    private Access access = Access.LEGACY;

    public static void register() {
        // Initialize persistent attachment types before Minecraft starts decoding entities.
    }

    public Wanderers(MinecraftServer server, Kingdoms kingdoms, NpcRoster roster) {
        this.server = Objects.requireNonNull(server);
        this.kingdoms = Objects.requireNonNull(kingdoms);
        this.roster = Objects.requireNonNull(roster);
    }

    /** The primary realm service supplies authority, entry, and registered-base validation. */
    public interface Access {
        Access LEGACY = new Access() {};

        default UUID employer(ServerPlayer player) {
            return player.getUUID();
        }

        default UUID manager(ServerPlayer player) {
            return employer(player);
        }

        default boolean workerEligible(UUID realmOwner, Villager villager) {
            return true;
        }

        default boolean withinWorkHours(Villager villager) {
            return true;
        }

        default boolean ownsWorksite(UUID realmOwner, ServerLevel level, BlockPos site) {
            return false;
        }

        default boolean registeredBase(UUID realmOwner, GlobalPos position) {
            return false;
        }
    }

    public void access(Access access) {
        this.access = Objects.requireNonNull(access);
    }

    public enum PastJob implements StringRepresentable {
        FARMER, SMITH, MINER, LUMBERJACK, BUILDER, CARPENTER, HUNTER, RANCHER,
        TRADER, COOK, PORTER, STOREKEEPER, HEALER;

        private static final Codec<PastJob> CODEC = StringRepresentable.fromEnum(PastJob::values);

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }

        public String stationRequirement() {
            return switch (this) {
                case FARMER -> "Select a wheat crop planted on farmland.";
                case MINER -> "Select one stone, deepslate, or iron ore block to mine.";
                case LUMBERJACK -> "Select one log to cut.";
                case SMITH -> "Select an owned furnace or blast furnace for collecting finished iron.";
                case COOK -> "Select an owned furnace or smoker for collecting cooked food.";
                case CARPENTER -> "Select an owned barrel stocked with oak logs and space for planks.";
                case PORTER -> "Select the source barrel, then a separate receiving barrel.";
                case STOREKEEPER -> "Select an owned barrel stocked with goods to deposit.";
                case RANCHER -> "Select an owned feed barrel near compatible adult animals.";
                case HEALER -> "Select an owned barrel stocked with golden apples for treatment.";
                case HUNTER -> "Select a campfire near wild adult rabbits.";
                case TRADER -> "Select a market bell. Trading uses four stock food and leaves a food reserve.";
                case BUILDER -> "Select the builder role for your active blueprint project.";
            };
        }
    }

    public enum Career implements StringRepresentable {
        CIVILIAN(Role.CIVILIAN), FARMER(Role.FARMER, PastJob.FARMER), SMITH(Role.SMITH, PastJob.SMITH),
        MINER(Role.MINER, PastJob.MINER), LUMBERJACK(Role.LUMBERJACK, PastJob.LUMBERJACK), BUILDER(Role.BUILDER),
        CARPENTER(PastJob.CARPENTER), HUNTER(PastJob.HUNTER), RANCHER(PastJob.RANCHER), TRADER(PastJob.TRADER),
        COOK(PastJob.COOK), PORTER(PastJob.PORTER), STOREKEEPER(PastJob.STOREKEEPER), HEALER(PastJob.HEALER),
        FISHERMAN(VillagerProfession.FISHERMAN), SHEPHERD(VillagerProfession.SHEPHERD),
        BUTCHER(VillagerProfession.BUTCHER), LEATHERWORKER(VillagerProfession.LEATHERWORKER),
        ARMORER(VillagerProfession.ARMORER), TOOLSMITH(VillagerProfession.TOOLSMITH),
        WEAPONSMITH(VillagerProfession.WEAPONSMITH), MASON(VillagerProfession.MASON),
        CARTOGRAPHER(VillagerProfession.CARTOGRAPHER), CLERIC(VillagerProfession.CLERIC),
        LIBRARIAN(VillagerProfession.LIBRARIAN), FLETCHER(VillagerProfession.FLETCHER),
        INFANTRY(Role.INFANTRY), GUARD(Role.GUARD), ARCHER(Role.ARCHER), CROSSBOWMAN(Role.CROSSBOWMAN),
        SHIELD_GUARD(Role.SHIELD_GUARD), CAVALRY(Role.CAVALRY), ELITE(Role.ELITE);

        private final Role role;
        private final PastJob work;
        private final ResourceKey<VillagerProfession> vanilla;

        Career(Role role) { this(role, null); }
        Career(PastJob work) { this(Role.CIVILIAN, work); }
        Career(Role role, PastJob work) {
            this.role = role;
            this.work = work;
            this.vanilla = null;
        }
        Career(ResourceKey<VillagerProfession> vanilla) {
            this.role = Role.CIVILIAN;
            this.work = null;
            this.vanilla = vanilla;
        }

        public Role role() { return role; }
        public PastJob work() { return work; }
        public ResourceKey<VillagerProfession> vanilla() { return vanilla; }

        @Override
        public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }

        public static Career fromVanilla(Villager villager) {
            if (villager.getVillagerData().profession().is(VillagerProfession.FARMER)) return FARMER;
            for (Career career : values()) {
                if (career.vanilla != null && villager.getVillagerData().profession().is(career.vanilla)) return career;
            }
            return null;
        }
    }

    public record Profile(int age, int workSkill, int combatSkill, PastJob pastJob) {
        private static final Codec<Profile> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.intRange(18, 75).fieldOf("age").forGetter(Profile::age),
                Codec.intRange(1, 5).fieldOf("work_skill").forGetter(Profile::workSkill),
                Codec.intRange(1, 5).fieldOf("combat_skill").forGetter(Profile::combatSkill),
                PastJob.CODEC.fieldOf("past_job").forGetter(Profile::pastJob)
        ).apply(instance, Profile::new));

        public static Profile fromId(UUID id) {
            var random = new java.util.Random(id.getMostSignificantBits() ^ id.getLeastSignificantBits());
            return new Profile(random.nextInt(18, 64), random.nextInt(1, 6), random.nextInt(1, 6),
                    PastJob.values()[random.nextInt(PastJob.values().length)]);
        }
    }

    public record Order(Optional<UUID> follower, Optional<GlobalPos> base) {
        private static final Codec<Order> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.optionalFieldOf("follow_player").forGetter(Order::follower),
                GlobalPos.CODEC.optionalFieldOf("base").forGetter(Order::base)
        ).apply(instance, Order::new));
    }

    public record WorkAssignment(PastJob job, GlobalPos station, Optional<GlobalPos> destination) {
        private static final Codec<WorkAssignment> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                PastJob.CODEC.fieldOf("job").forGetter(WorkAssignment::job),
                GlobalPos.CODEC.fieldOf("station").forGetter(WorkAssignment::station),
                GlobalPos.CODEC.optionalFieldOf("destination").forGetter(WorkAssignment::destination)
        ).apply(instance, WorkAssignment::new));
    }

    public static WorkAssignment profession(Villager villager) {
        return attachments(villager).getAttached(JOB);
    }

    public static PastJob intendedProfession(Villager villager) {
        return attachments(villager).getAttached(INTENDED_JOB);
    }

    public static Career selectedCareer(Villager villager) {
        return attachments(villager).getAttached(CAREER);
    }

    public static boolean careerPending(Villager villager) {
        return attachments(villager).getAttachedOrElse(CAREER_PENDING, false);
    }

    public static boolean isWanderer(Villager villager) {
        return profile(villager) != null || villager.entityTags().contains(WANDERER_TAG);
    }

    public static Profile profile(Villager villager) {
        Profile saved = attachments(villager).getAttached(PROFILE);
        if (saved == null && villager.entityTags().contains(WANDERER_TAG)) {
            return Profile.fromId(villager.getUUID());
        }
        return saved;
    }

    public static NpcRoster.Sex sex(Villager villager) {
        return (villager.getUUID().hashCode() & 1) == 0 ? NpcRoster.Sex.FEMALE : NpcRoster.Sex.MALE;
    }

    public static int trainingTicks(Villager villager, int baseTicks) {
        var traits = profile(villager);
        return traits == null ? baseTicks : Math.max(20, baseTicks - baseTicks * (traits.combatSkill() - 1) / 20);
    }

    public static Order orders(Villager villager) {
        return attachments(villager).getAttached(ORDER);
    }

    public boolean hasActiveFollow(Villager villager) {
        var order = orders(villager);
        if (order == null || order.follower().isEmpty() || villager.isPassenger()) return false;
        var player = server.getPlayerList().getPlayer(order.follower().orElseThrow());
        var owner = kingdoms.citizenOwner(villager.getUUID()).orElse(null);
        return owner != null && player != null && player.level() == villager.level() && !player.isSpectator()
                && player.distanceToSqr(villager) <= ORDER_RANGE * ORDER_RANGE
                && (owner.equals(access.manager(player)) || owner.equals(access.employer(player)));
    }

    public void onLoad(Villager villager) {
        if (!managed(villager)) return;
        var profile = profile(villager);
        if (profile != null && attachments(villager).getAttached(PROFILE) == null) {
            attachments(villager).setAttached(PROFILE, profile);
        }
        track(villager);
        if (kingdoms.citizenOwner(villager.getUUID()).isEmpty()) {
            onRelease(villager);
        } else if (VillagerPresentation.outfit(villager) == VillagerPresentation.Outfit.WANDERER) {
            VillagerPresentation.setOutfit(villager, VillagerPresentation.Outfit.CIVILIAN);
        }
    }

    private static boolean managed(Villager villager) {
        return isWanderer(villager) || profession(villager) != null || orders(villager) != null
                || intendedProfession(villager) != null || selectedCareer(villager) != null || careerPending(villager)
                || attachments(villager).getAttached(CARGO) != null;
    }

    public void onUnload(Villager villager) {
        if (!loaded.remove(villager.getUUID(), villager)) return;
        walking.remove(villager.getUUID());
        nextWork.remove(villager.getUUID());
        orders.remove(villager.getUUID());
    }

    public void discoverLoaded() {
        for (ServerLevel level : server.getAllLevels()) {
            level.getEntities(EntityTypes.VILLAGER, Wanderers::managed).forEach(this::onLoad);
        }
    }

    public void tick(long now) {
        int passes = Math.min(orders.size(), MAX_UPDATES_PER_PASS);
        for (int offset = 0; offset < passes; offset++) {
            UUID id = orders.removeFirst();
            orders.addLast(id);
            Villager villager = loaded.get(id);
            if (villager.isAlive()) updateOrder(villager, now);
            if (orders.isEmpty()) break;
        }
    }

    /** Run a native worker's existing job at a settlement-owned, loaded workplace. */
    public static boolean performSettlementWork(ServerLevel level, Villager worker, PastJob job, BlockPos station,
                                                BlockPos supplies, UUID owner, Kingdoms kingdoms,
                                                java.util.function.Predicate<BlockPos> inRealm) {
        if (!loaded(level, station) || !inRealm.test(station)) return false;
        if (!loaded(level, supplies) || !inRealm.test(supplies)) supplies = null;
        var assignment = new WorkAssignment(job, GlobalPos.of(level.dimension(), station), Optional.empty());
        return WandererWork.performSettlement(level, worker, assignment, supplies, owner, kingdoms, inRealm);
    }

    public static boolean isHunting(Villager worker) {
        return WandererWork.isHunting(worker);
    }

    public static boolean isWorkplace(ServerLevel level, PastJob job, GlobalPos station) {
        return station.dimension().equals(level.dimension()) && loaded(level, station.pos())
                && WandererWork.suitable(level, new WorkAssignment(job, station, Optional.empty()));
    }

    /** Called after an authorized recruitment transaction has enrolled this exact entity UUID. */
    public void receiveRecruit(Villager villager, GlobalPos arrival, PastJob job, GlobalPos station, GlobalPos destination) {
        clearOrder(villager);
        clearProfession(villager);
        clearCareer(villager);
        if (isWanderer(villager)) {
            VillagerPresentation.setOutfit(villager, VillagerPresentation.Outfit.CIVILIAN);
            if (villager.getVillagerData().profession().is(VillagerProfession.NITWIT)) {
                villager.setVillagerData(villager.getVillagerData().withProfession(villager.level().registryAccess(), VillagerProfession.NONE));
            }
        }
        if (job != null) {
            attachments(villager).setAttached(JOB, new WorkAssignment(job, station, Optional.ofNullable(destination)));
        }
        attachments(villager).setAttached(ORDER, new Order(Optional.empty(), Optional.of(arrival)));
        track(villager);
    }

    /** A paid hire is already inside the realm and can settle before receiving a worksite. */
    public void receiveHire(Villager villager, PastJob intendedJob, boolean wanderer) {
        clearOrder(villager);
        clearProfession(villager);
        clearCareer(villager);
        if (intendedJob == null && roster.find(villager.getUUID()).filter(npc -> npc.role().military()).isEmpty()) {
            attachments(villager).setAttached(CAREER_PENDING, true);
        }
        if (wanderer && !isWanderer(villager)) {
            villager.addTag(WANDERER_TAG);
            attachments(villager).setAttached(PROFILE, Profile.fromId(villager.getUUID()));
        }
        VillagerPresentation.setOutfit(villager, VillagerPresentation.Outfit.CIVILIAN);
        if (villager.getVillagerData().profession().is(VillagerProfession.NITWIT)) {
            villager.setVillagerData(villager.getVillagerData()
                    .withProfession(villager.level().registryAccess(), VillagerProfession.NONE));
        }
        UUID owner = kingdoms.citizenOwner(villager.getUUID()).orElse(null);
        if (owner != null && villager.level() instanceof ServerLevel level) {
            clearForeignPoi(level, villager, owner, MemoryModuleType.HOME);
            if (careerPending(villager)) {
                releaseWorkPoi(villager, MemoryModuleType.JOB_SITE);
                releaseWorkPoi(villager, MemoryModuleType.POTENTIAL_JOB_SITE);
                setVanillaProfession(villager, level, VillagerProfession.NITWIT);
            } else {
                clearForeignPoi(level, villager, owner, MemoryModuleType.JOB_SITE);
                clearForeignPoi(level, villager, owner, MemoryModuleType.POTENTIAL_JOB_SITE);
            }
        }
        villager.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        villager.getNavigation().stop();
        if (intendedJob != null && intendedJob != PastJob.BUILDER) {
            attachments(villager).setAttached(INTENDED_JOB, intendedJob);
        }
        if (managed(villager)) track(villager);
    }

    public void receiveDirectCivilian(Villager villager) {
        receiveHire(villager, null, false);
    }

    public void chooseCareer(ServerPlayer player, Villager villager, Career career) {
        UUID owner = requireControl(player, villager);
        if (!access.workerEligible(owner, villager)) throw new IllegalStateException("kingdomsofmc.profession.need_badge");

        if (career.role().military()) roster.commission(villager.getUUID(), career.role());
        else roster.assign(villager.getUUID(), career.role());
        clearOrder(villager);
        clearProfession(villager);
        clearCareer(villager);
        if (villager.level() instanceof ServerLevel level) {
            releaseWorkPoi(villager, MemoryModuleType.JOB_SITE);
            releaseWorkPoi(villager, MemoryModuleType.POTENTIAL_JOB_SITE);
            setVanillaProfession(villager, level, VillagerProfession.NITWIT);
        }
        saveCareer(villager, career);
        if (villager.level() instanceof ServerLevel level && career.vanilla() != null) {
            findCareerSite(villager, level, owner, career, level.getGameTime());
        }
    }

    public void chooseCareerSite(ServerPlayer player, Villager villager, Career career, GlobalPos station, GlobalPos destination) {
        UUID owner = requireControl(player, villager);
        var existingJob = profession(villager);
        boolean managedWork = career.work() != null && (intendedProfession(villager) == career.work()
                || existingJob != null && existingJob.job() == career.work());
        if (selectedCareer(villager) != career && !managedWork && Career.fromVanilla(villager) != career) {
            throw new IllegalStateException("kingdomsofmc.panel.invalid_action");
        }
        if (career.work() != null) {
            assignProfession(player, villager, career.work(), station, destination);
        } else {
            var level = (ServerLevel) villager.level();
            if (career.vanilla() == null || destination != null || !access.workerEligible(owner, villager)
                    || !validWorksite(owner, level, station, villager) || !bindVanillaWorksite(villager, level, career, station.pos())) {
                throw new IllegalStateException("kingdomsofmc.profession.no_worksite");
            }
            saveCareer(villager, career);
        }
    }

    private void saveCareer(Villager villager, Career career) {
        attachments(villager).removeAttached(CAREER_PENDING);
        attachments(villager).setAttached(CAREER, career);
        VillagerPresentation.setProfessionLook(villager, VillagerPresentation.ProfessionLook.valueOf(career.name()));
        track(villager);
    }

    private static void clearCareer(Villager villager) {
        attachments(villager).removeAttached(CAREER);
        attachments(villager).removeAttached(CAREER_PENDING);
        VillagerPresentation.setProfessionLook(villager, null);
    }

    private static void releaseWorkPoi(Villager villager, MemoryModuleType<GlobalPos> memory) {
        if (!villager.getBrain().hasMemoryValue(memory)) return;
        villager.releasePoi(memory);
        villager.getBrain().eraseMemory(memory);
    }

    private static void setVanillaProfession(Villager villager, ServerLevel level, ResourceKey<VillagerProfession> profession) {
        if (villager.getVillagerData().profession().is(profession)) return;
        villager.setVillagerData(villager.getVillagerData().withProfession(level.registryAccess(), profession));
        villager.refreshBrain(level);
    }

    private void clearForeignPoi(ServerLevel level, Villager villager, UUID owner, MemoryModuleType<GlobalPos> memory) {
        var brain = villager.getBrain();
        var point = brain.getMemory(memory).orElse(null);
        if (point == null || point.dimension().equals(level.dimension()) && ownsWorksite(owner, level, point.pos())) return;
        villager.releasePoi(memory);
        brain.eraseMemory(memory);
    }

    public void setFollowing(ServerPlayer player, Villager villager, boolean following) {
        requireWanderer(villager);
        requireControl(player, villager);
        clearOrder(villager);
        if (following) attachments(villager).setAttached(ORDER,
                new Order(Optional.of(player.getUUID()), Optional.empty()));
    }

    public void sendToBase(ServerPlayer player, Villager villager, GlobalPos base) {
        requireWanderer(villager);
        UUID owner = requireControl(player, villager);
        var level = (ServerLevel) villager.level();
        if (!base.dimension().equals(level.dimension()) || !loaded(level, base.pos())
                || villager.distanceToSqr(Vec3.atBottomCenterOf(base.pos())) > ORDER_RANGE * ORDER_RANGE
                || !(access.registeredBase(owner, base) || ownsChunk(owner, level, base.pos()))) {
            throw new IllegalStateException("Choose a reachable registered base or owned chunk in this dimension.");
        }
        clearOrder(villager);
        attachments(villager).setAttached(ORDER, new Order(Optional.empty(), Optional.of(base)));
    }

    public void assignWork(ServerPlayer player, Villager villager, NpcRoster.Role role) {
        UUID owner = requireControl(player, villager);
        if (role != NpcRoster.Role.CIVILIAN && !access.workerEligible(owner, villager)) {
            throw new IllegalStateException("Promote the worker to Silver before assigning a profession.");
        }
        if (role != NpcRoster.Role.CIVILIAN && role != NpcRoster.Role.FARMER && role != NpcRoster.Role.BUILDER) {
            throw new IllegalArgumentException("This work assignment needs an implemented work site.");
        }
        roster.assign(villager.getUUID(), role);
        clearProfession(villager);
        clearOrder(villager);
        saveCareer(villager, Career.valueOf(role.name()));
    }

    public void assignProfession(ServerPlayer player, Villager villager, PastJob job, GlobalPos station, GlobalPos destination) {
        UUID owner = requireControl(player, villager);
        if (job == PastJob.BUILDER) {
            assignWork(player, villager, NpcRoster.Role.BUILDER);
            return;
        }
        if (!access.workerEligible(owner, villager)) throw new IllegalStateException("Promote the worker to Silver first.");
        var level = (ServerLevel) villager.level();
        if (!validWorksite(owner, level, station, villager)) {
            throw new IllegalStateException("Select a loaded worksite inside your kingdom, within 96 blocks of the worker.");
        }
        if (job == PastJob.PORTER) {
            if (!validWorksite(owner, level, destination, villager) || station.equals(destination)
                    || station.pos().distSqr(destination.pos()) > 48 * 48
                    || !level.getBlockState(destination.pos()).is(Blocks.BARREL)) {
                throw new IllegalStateException("Select a separate, owned destination barrel within 48 blocks of the source.");
            }
        } else if (destination != null) {
            throw new IllegalArgumentException("Only a porter has a delivery destination.");
        }
        var assignment = new WorkAssignment(job, station, Optional.ofNullable(destination));
        if (!WandererWork.suitable(level, assignment)) throw new IllegalStateException(job.stationRequirement());
        NpcRoster.Role role = switch (job) {
            case LUMBERJACK -> NpcRoster.Role.LUMBERJACK;
            case MINER -> NpcRoster.Role.MINER;
            default -> NpcRoster.Role.CIVILIAN;
        };
        roster.assign(villager.getUUID(), role);
        clearProfession(villager);
        clearOrder(villager);
        attachments(villager).setAttached(JOB, assignment);
        saveCareer(villager, Career.valueOf(job.name()));
    }

    public void onDeath(Villager villager) {
        if (managed(villager)) clearProfession(villager);
    }

    public void onRelease(Villager villager) {
        if (!managed(villager)) return;
        clearOrder(villager);
        clearProfession(villager);
        if ((selectedCareer(villager) != null || careerPending(villager)) && villager.level() instanceof ServerLevel level) {
            releaseWorkPoi(villager, MemoryModuleType.JOB_SITE);
            releaseWorkPoi(villager, MemoryModuleType.POTENTIAL_JOB_SITE);
            setVanillaProfession(villager, level, VillagerProfession.NONE);
        }
        clearCareer(villager);
        if (isWanderer(villager)) VillagerPresentation.setOutfit(villager, VillagerPresentation.Outfit.WANDERER);
        else untrackIdle(villager);
    }

    private static void requireWanderer(Villager villager) {
        if (!isWanderer(villager)) throw new IllegalArgumentException("This travel order is available for recruited wanderers.");
    }

    private void updateOrder(Villager villager, long now) {
        var order = orders(villager);
        var job = profession(villager);
        UUID owner = kingdoms.citizenOwner(villager.getUUID()).orElse(null);
        if (owner == null) {
            if (order != null || job != null || intendedProfession(villager) != null || selectedCareer(villager) != null
                    || careerPending(villager) || !isWanderer(villager)
                    || VillagerPresentation.outfit(villager) != VillagerPresentation.Outfit.WANDERER) onRelease(villager);
            return;
        }
        Career career = selectedCareer(villager);
        if (order == null && job == null && (career == null || career.vanilla() == null)) {
            if (attachments(villager).getAttached(CARGO) != null) clearProfession(villager);
            untrackIdle(villager);
            return;
        }
        var profile = roster.find(villager.getUUID()).orElse(null);
        if (profile == null || profile.role().military()
                || profile.training() != null && (order == null || order.base().isEmpty())) {
            clearOrder(villager);
            clearProfession(villager);
            untrackIdle(villager);
            return;
        }
        boolean follows = order != null && order.follower().isPresent();
        if (IronChains.isLinked(villager) || !follows && !access.withinWorkHours(villager)
                || villager.isSleeping() || villager.isPassenger()
                || !follows && (villager.getTarget() != null || villager.getBrain().isActive(Activity.PANIC))) {
            stopWalking(villager);
            WandererWork.stopHunting(villager);
            return;
        }
        var level = (ServerLevel) villager.level();
        if (order == null) {
            if (job != null) work(villager, level, owner, job, now);
            else findCareerSite(villager, level, owner, career, now);
        } else if (order.follower().isPresent()) {
            WandererWork.stopHunting(villager);
            var player = server.getPlayerList().getPlayer(order.follower().orElseThrow());
            if (player == null || player.level() != level || player.isSpectator()) {
                stopWalking(villager);
                return;
            }
            double range = player.distanceToSqr(villager);
            if (!owner.equals(access.manager(player)) && !owner.equals(access.employer(player))) clearOrder(villager);
            else if (range > 9 && range <= ORDER_RANGE * ORDER_RANGE) walk(villager, new WalkTarget(player, 0.68F, 3));
            else stopWalking(villager);
        } else if (order.base().isPresent()) {
            WandererWork.stopHunting(villager);
            GlobalPos base = order.base().orElseThrow();
            if (!base.dimension().equals(level.dimension())
                    || !(access.registeredBase(owner, base) || ownsWorksite(owner, level, base.pos()))) {
                clearOrder(villager);
            } else if (villager.distanceToSqr(Vec3.atBottomCenterOf(base.pos())) <= 9) {
                clearOrder(villager);
            } else if (loaded(level, base.pos())) {
                walk(villager, new WalkTarget(base.pos(), 0.66F, 2));
            }
        }
    }

    private void track(Villager villager) {
        UUID id = villager.getUUID();
        if (loaded.put(id, villager) == null) orders.addLast(id);
    }

    private void untrackIdle(Villager villager) {
        if (!managed(villager)) onUnload(villager);
    }

    private void findCareerSite(Villager villager, ServerLevel level, UUID owner, Career career, long now) {
        UUID id = villager.getUUID();
        if (now < nextWork.getOrDefault(id, 0L) || !access.workerEligible(owner, villager)
                || !level.hasNearbyAlivePlayer(villager.getX(), villager.getY(), villager.getZ(), 64)) return;
        nextWork.put(id, now + 240);
        findVanillaCareerSite(villager, level, owner, career);
    }

    private void findVanillaCareerSite(Villager villager, ServerLevel level, UUID owner, Career career) {
        var manager = level.getPoiManager();
        var type = level.registryAccess().lookupOrThrow(Registries.VILLAGER_PROFESSION)
                .getOrThrow(career.vanilla()).value().heldJobSite();
        var present = villager.getBrain().getMemory(MemoryModuleType.JOB_SITE).orElse(null);
        if (validWorksite(owner, level, present, villager) && manager.exists(present.pos(), type)) return;
        releaseWorkPoi(villager, MemoryModuleType.JOB_SITE);
        releaseWorkPoi(villager, MemoryModuleType.POTENTIAL_JOB_SITE);
        setVanillaProfession(villager, level, VillagerProfession.NITWIT);

        BlockPos origin = villager.blockPosition();
        manager.getInRange(type, origin, 16, PoiManager.Occupancy.HAS_SPACE)
                .map(poi -> poi.getPos()).filter(pos -> validWorksite(owner, level, GlobalPos.of(level.dimension(), pos), villager))
                .sorted(Comparator.comparingDouble(origin::distSqr)).limit(6)
                .anyMatch(pos -> bindVanillaWorksite(villager, level, career, pos));
    }

    private static boolean bindVanillaWorksite(Villager villager, ServerLevel level, Career career, BlockPos station) {
        var manager = level.getPoiManager();
        var type = level.registryAccess().lookupOrThrow(Registries.VILLAGER_PROFESSION)
                .getOrThrow(career.vanilla()).value().heldJobSite();
        var job = GlobalPos.of(level.dimension(), station);
        if (villager.getBrain().getMemory(MemoryModuleType.JOB_SITE).filter(job::equals).isPresent()
                && manager.exists(station, type)) return true;
        var path = villager.getNavigation().createPath(station, 1);
        if (path == null || !path.canReach() || manager.take(type, (poi, pos) -> station.equals(pos), station, 1).isEmpty()) return false;
        releaseWorkPoi(villager, MemoryModuleType.JOB_SITE);
        releaseWorkPoi(villager, MemoryModuleType.POTENTIAL_JOB_SITE);
        villager.getBrain().setMemory(MemoryModuleType.JOB_SITE, job);
        setVanillaProfession(villager, level, career.vanilla());
        return true;
    }

    private void work(Villager villager, ServerLevel level, UUID owner, WorkAssignment job, long now) {
        if (!access.workerEligible(owner, villager)) {
            stopWalking(villager);
            return;
        }
        ItemStack cargo = attachments(villager).getAttached(CARGO);
        GlobalPos target = cargo == null ? job.station() : job.destination().orElse(job.station());
        if (!validWorksite(owner, level, target, villager)) {
            stopWalking(villager);
            return;
        }
        if (selectedCareer(villager) != null && cargo == null && !WandererWork.suitable(level, job)) {
            clearProfession(villager);
            return;
        }
        double distance = villager.distanceToSqr(Vec3.atCenterOf(target.pos()));
        if (distance > 6.25) {
            WandererWork.stopHunting(villager);
            walk(villager, new WalkTarget(target.pos(), 0.62F, 2));
        } else if (now >= nextWork.getOrDefault(villager.getUUID(), 0L)) {
            var traits = profile(villager);
            int interval = traits == null ? 120 : 144 - traits.workSkill() * 8;
            nextWork.put(villager.getUUID(), now + interval);
            if (job.job() == PastJob.PORTER) {
                if (carry(villager, level, job, cargo, target.pos())) roster.addExperience(villager.getUUID(), 1);
            } else if (WandererWork.perform(level, villager, job, owner, kingdoms, pos -> ownsWorksite(owner, level, pos))) {
                roster.addExperience(villager.getUUID(), 1);
                if (job.job() == PastJob.LUMBERJACK || job.job() == PastJob.MINER) clearProfession(villager);
            } else if (job.job() == PastJob.HUNTER && WandererWork.isHunting(villager)) {
                nextWork.put(villager.getUUID(), now + 20);
            }
        }
    }

    private static boolean carry(Villager worker, ServerLevel level, WorkAssignment job, ItemStack cargo, BlockPos target) {
        if (cargo == null) {
            var supplied = WandererWork.pickup(level, job.station().pos());
            if (supplied.isEmpty()) return false;
            attachments(worker).setAttached(CARGO, supplied);
        } else if (WandererWork.deliver(level, target, cargo)) {
            attachments(worker).removeAttached(CARGO);
        } else return false;
        ProfessionActions.play(worker, ProfessionActions.Action.WORK, 16);
        worker.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
        return true;
    }

    private void clearProfession(Villager villager) {
        WandererWork.stopHunting(villager);
        var assignment = profession(villager);
        var cargo = attachments(villager).getAttached(CARGO);
        if (cargo != null && villager.level() instanceof ServerLevel level) {
            var source = assignment == null ? null : assignment.station();
            UUID owner = kingdoms.citizenOwner(villager.getUUID()).orElse(null);
            boolean returned = owner != null && validWorksite(owner, level, source, villager)
                    && WandererWork.deliver(level, source.pos(), cargo);
            if (returned || villager.spawnAtLocation(level, cargo) != null) attachments(villager).removeAttached(CARGO);
        }
        attachments(villager).removeAttached(JOB);
        attachments(villager).removeAttached(INTENDED_JOB);
        nextWork.remove(villager.getUUID());
        stopWalking(villager);
    }

    private boolean validWorksite(UUID owner, ServerLevel level, GlobalPos target, Villager worker) {
        return target != null && target.dimension().equals(level.dimension()) && loaded(level, target.pos())
                && worker.distanceToSqr(Vec3.atCenterOf(target.pos())) <= ORDER_RANGE * ORDER_RANGE
                && ownsWorksite(owner, level, target.pos());
    }

    private boolean ownsWorksite(UUID owner, ServerLevel level, BlockPos pos) {
        return access.ownsWorksite(owner, level, pos) || ownsChunk(owner, level, pos);
    }

    private void walk(Villager villager, WalkTarget target) {
        var previous = walking.get(villager.getUUID());
        if (previous != null && previous.getTarget().currentBlockPosition().equals(target.getTarget().currentBlockPosition())
                && villager.getBrain().getMemory(MemoryModuleType.WALK_TARGET).filter(previous::equals).isPresent()) return;
        walking.put(villager.getUUID(), target);
        villager.getBrain().setMemory(MemoryModuleType.WALK_TARGET, target);
    }

    private void clearOrder(Villager villager) {
        attachments(villager).removeAttached(ORDER);
        stopWalking(villager);
    }

    private void stopWalking(Villager villager) {
        var target = walking.remove(villager.getUUID());
        if (target != null && villager.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == target) {
            villager.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            villager.getNavigation().stop();
        }
    }

    private UUID requireControl(ServerPlayer player, Villager villager) {
        UUID owner = access.manager(player);
        if (owner == null || villager.isBaby() || !reachable(player, villager)
                || kingdoms.citizenOwner(villager.getUUID()).filter(owner::equals).isEmpty()) {
            throw new IllegalStateException("Approach an adult worker who belongs to a kingdom you manage.");
        }
        return owner;
    }

    private static boolean reachable(ServerPlayer player, Villager villager) {
        return !player.isSpectator() && villager.isAlive() && villager.level() == player.level()
                && villager.distanceToSqr(player) <= HIRE_RANGE * HIRE_RANGE && player.hasLineOfSight(villager);
    }

    private boolean ownsChunk(UUID owner, ServerLevel level, BlockPos pos) {
        return kingdoms.territory(land(level, pos)).filter(realm -> owner.equals(realm.owner())).isPresent();
    }

    private static Land land(ServerLevel level, BlockPos pos) {
        return new Land(level.dimension().identifier().toString(), pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static boolean loaded(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("kingdomsofmc", path);
    }

    private static AttachmentTarget attachments(Villager villager) {
        return (AttachmentTarget) villager;
    }
}
