package dev.kingdomsofmc.fabric.wanderer;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Land;
import dev.kingdomsofmc.fabric.BlueprintConstruction.Worksite;
import dev.kingdomsofmc.fabric.IronChains;
import dev.kingdomsofmc.fabric.KingdomsMod;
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
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.rabbit.Rabbit;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** A wanderer remains the same native villager when recruited, trained or sent to a base. */
public final class Wanderers {
    public static final int MAX_BUILDERS_PER_REALM = 2;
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
    private static final AttachmentType<List<ItemStack>> WORK_CARGO = AttachmentRegistry.createPersistent(
            id("resident_work_cargo"), ItemStack.CODEC.listOf(0, 32));
    private static final AttachmentType<Boolean> CAREER_AT_SITE = AttachmentRegistry.create(id("resident_active_worksite"));
    private static final AttachmentType<Boolean> EXITING_MINE = AttachmentRegistry.create(id("resident_leaving_mine"));

    private final MinecraftServer server;
    private final Kingdoms kingdoms;
    private final NpcRoster roster;
    private final Map<UUID, Villager> loaded = new LinkedHashMap<>();
    private final Map<UUID, WalkTarget> walking = new LinkedHashMap<>();
    private final Map<UUID, CareerCycle> careers = new LinkedHashMap<>();
    private final ArrayDeque<UUID> orders = new ArrayDeque<>();
    private Access access = Access.LEGACY;

    private static final class CareerCycle {
        Worksite site;
        long nextSearch;
        long nextPath;
        long nextProduction;
        long holdUntil;
        boolean entered;
        List<BlockPos> mineRoute = List.of();
        int mineStep = -1;
        BlockPos mineFooting;
        double mineFootingY;
        long nextMineRescue;
        boolean returning;
        boolean crossingMine;
        boolean recoveringMine;
        GlobalPos stock;
    }

    public static void register() {
        WandererWork.register();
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

    public Career currentCareer(Villager villager) {
        Career selected = selectedCareer(villager);
        if (selected != null && selected != Career.CIVILIAN) return selected;
        var profile = roster.find(villager.getUUID()).orElse(null);
        if (profile != null && profile.role().military()) return Career.valueOf(profile.role().name());
        if (careerPending(villager) || selected == Career.CIVILIAN) return null;
        var assignment = profession(villager);
        if (assignment != null) return Career.valueOf(assignment.job().name());
        var intended = intendedProfession(villager);
        if (intended != null) return Career.valueOf(intended.name());
        if (profile != null && profile.role() != Role.CIVILIAN) return Career.valueOf(profile.role().name());
        return Career.fromVanilla(villager);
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
        UUID id = villager.getUUID();
        boolean resident = kingdoms.citizenOwner(id).isPresent();
        if (resident) {
            var profile = roster.find(id).orElse(null);
            if (profile != null && profile.role() == Role.BUILDER && selectedCareer(villager) != Career.BUILDER) {
                saveCareer(villager, Career.BUILDER);
            } else if (profile != null && profile.role() != Role.BUILDER && hasSavedBuilderCareer(villager)) {
                // The roster can be migrated while this villager's chunk is unloaded.
                setResidentCareer(villager, Career.valueOf(profile.role().name()));
            }
        }
        if (!managed(villager)) return;
        var profile = profile(villager);
        if (profile != null && attachments(villager).getAttached(PROFILE) == null) {
            attachments(villager).setAttached(PROFILE, profile);
        }
        track(villager);
        if (!resident) {
            onRelease(villager);
        } else if (VillagerPresentation.outfit(villager) == VillagerPresentation.Outfit.WANDERER) {
            VillagerPresentation.setOutfit(villager, VillagerPresentation.Outfit.CIVILIAN);
        }
        if (resident && !careerPending(villager)) {
            Career career = currentCareer(villager);
            if (career != null) saveCareer(villager, career);
        }
    }

    private static boolean managed(Villager villager) {
        return isWanderer(villager) || profession(villager) != null || orders(villager) != null
                || intendedProfession(villager) != null || selectedCareer(villager) != null || careerPending(villager)
                || attachments(villager).getAttached(CARGO) != null || attachments(villager).getAttached(WORK_CARGO) != null;
    }

    public void onUnload(Villager villager) {
        if (!loaded.remove(villager.getUUID(), villager)) return;
        walking.remove(villager.getUUID());
        careers.remove(villager.getUUID());
        orders.remove(villager.getUUID());
        clearMineExit(villager);
    }

    public void discoverLoaded() {
        for (ServerLevel level : server.getAllLevels()) {
            level.getEntities(EntityTypes.VILLAGER, villager -> managed(villager)
                    || registeredBuilder(villager.getUUID())).forEach(this::onLoad);
        }
    }

    public void tick(long now) {
        int passes = Math.min(orders.size(), MAX_UPDATES_PER_PASS);
        for (int offset = 0; offset < passes; offset++) {
            UUID id = orders.removeFirst();
            orders.addLast(id);
            Villager villager = loaded.get(id);
            if (villager.isAlive() && villager.level() instanceof ServerLevel level
                    && level.isPositionEntityTicking(villager.blockPosition())) updateOrder(villager, now);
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

    public void registerExistingMiner(Villager worker) {
        if (selectedCareer(worker) == null) saveCareer(worker, Career.MINER);
    }

    public static boolean hasWorkCargo(Villager worker) {
        return attachments(worker).hasAttached(WORK_CARGO);
    }

    /** Only loot produced by a paid shot at this exact tracked quarry goes into a hunter's custody. */
    public static Villager huntingBeneficiary(LivingEntity quarry, DamageSource source) {
        if (!(quarry instanceof Rabbit) || !(source.getDirectEntity() instanceof Arrow arrow)
                || !(source.getEntity() instanceof Villager hunter) || !hunter.isAlive() || hunter.level() != quarry.level()
                || !WandererWork.paidShotFor(arrow, quarry.getUUID())) return null;
        return hunter;
    }

    public static boolean acceptHuntLoot(Villager hunter, ItemStack stack) {
        if (stack.isEmpty()) return true;
        var previous = attachments(hunter).getAttached(WORK_CARGO);
        if (previous != null && previous.size() >= 32) return false;
        var cargo = previous == null ? new ArrayList<ItemStack>() : new ArrayList<>(previous);
        cargo.add(stack.copy());
        attachments(hunter).setAttached(WORK_CARGO, List.copyOf(cargo));
        return true;
    }

    public static boolean deliverWorkCargo(ServerLevel level, Villager worker, UUID owner) {
        List<ItemStack> cargo = attachments(worker).getAttached(WORK_CARGO);
        if (cargo == null) return false;
        var warehouse = KingdomsMod.warehouse(level.getServer());
        if (warehouse == null || !warehouse.deposit(owner, cargo)) return false;
        attachments(worker).removeAttached(WORK_CARGO);
        return true;
    }

    public static boolean performRegisteredWork(ServerLevel level, Villager worker, UUID owner, Career career,
                                                BlockPos station, Worksite mine, java.util.function.Predicate<BlockPos> inRealm) {
        var warehouse = KingdomsMod.warehouse(level.getServer());
        if (warehouse == null || hasWorkCargo(worker) || !loaded(level, station) || !inRealm.test(station)) return false;
        var output = mine == null ? CareerProduction.workAt(level, worker, owner, career, station, inRealm, warehouse)
                : CareerProduction.work(level, worker, owner, career, mine, inRealm);
        if (output == null) return false;
        if (!output.isEmpty()) attachments(worker).setAttached(WORK_CARGO, output);
        return true;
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
        VillagerPresentation.setProfessionLook(villager, VillagerPresentation.ProfessionLook.CIVILIAN);
    }

    public static boolean schedulesCareer(Villager villager) {
        Career career = selectedCareer(villager);
        return career != null && career != Career.CIVILIAN && career != Career.BUILDER && !career.role().military();
    }

    public static boolean atActiveCareerSite(Villager villager) {
        return Boolean.TRUE.equals(attachments(villager).getAttached(CAREER_AT_SITE));
    }

    public static boolean exitingMine(Villager villager) {
        return Boolean.TRUE.equals(attachments(villager).getAttached(EXITING_MINE));
    }

    public String selectionLock(UUID owner, Villager villager, Career career) {
        if (currentCareer(villager) != null || career == Career.CIVILIAN) return "profession.fixed";
        if (career.role().military() && career != Career.INFANTRY) return "profession.fixed";
        if (career == Career.BUILDER) {
            var realm = kingdoms.realm(owner).orElse(null);
            if (realm == null || builderIds(realm).limit(MAX_BUILDERS_PER_REALM).count() >= MAX_BUILDERS_PER_REALM) {
                return "profession.builder_cap";
            }
        } else if (!(villager.level() instanceof ServerLevel level) || CareerWorkplaces.find(level, owner, villager, career) == null) {
            return "profession.need_structure";
        }
        return "";
    }

    public void chooseCareer(ServerPlayer player, Villager villager, Career career) {
        if (!server.isSameThread()) throw new IllegalStateException("kingdomsofmc.profession.fixed");
        UUID owner = requireControl(player, villager);
        if (!access.workerEligible(owner, villager)) throw new IllegalStateException("kingdomsofmc.profession.need_badge");
        String reason = selectionLock(owner, villager, career);
        if (!reason.isEmpty()) throw new IllegalStateException("kingdomsofmc." + reason);

        if (career.role().military()) roster.commission(villager.getUUID(), career.role());
        else roster.assign(villager.getUUID(), career.role());
        clearOrder(villager);
        setResidentCareer(villager, career);
    }

    public void reconcileBuilderLimit(Kingdoms.Realm realm, Predicate<UUID> hasReservation) {
        // Keep the crew of already confirmed projects first, then choose consistently by UUID.
        builderIds(realm).sorted(Comparator.comparingInt((UUID id) -> hasReservation.test(id) ? 0 : 1)
                .thenComparing(Comparator.naturalOrder())).skip(MAX_BUILDERS_PER_REALM).forEach(id -> {
            roster.releaseBuilder(id);
            for (ServerLevel level : server.getAllLevels()) {
                if (level.getEntity(id) instanceof Villager worker) {
                    setResidentCareer(worker, Career.CIVILIAN);
                    break;
                }
            }
        });
    }

    private Stream<UUID> builderIds(Kingdoms.Realm realm) {
        return realm.citizens().stream().filter(this::registeredBuilder);
    }

    private boolean registeredBuilder(UUID id) {
        return roster.find(id).filter(profile -> profile.role() == Role.BUILDER).isPresent();
    }

    private static boolean hasSavedBuilderCareer(Villager villager) {
        var assignment = profession(villager);
        return selectedCareer(villager) == Career.BUILDER || intendedProfession(villager) == PastJob.BUILDER
                || assignment != null && assignment.job() == PastJob.BUILDER;
    }

    private void setResidentCareer(Villager villager, Career career) {
        clearProfession(villager);
        if (villager.level() instanceof ServerLevel level) {
            releaseWorkPoi(villager, MemoryModuleType.JOB_SITE);
            releaseWorkPoi(villager, MemoryModuleType.POTENTIAL_JOB_SITE);
            setVanillaProfession(villager, level, nativeProfession(career));
        }
        saveCareer(villager, career);
    }

    public void chooseCareerSite(ServerPlayer player, Villager villager, Career career, GlobalPos station, GlobalPos destination) {
        throw new IllegalStateException("kingdomsofmc.profession.fixed");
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

    private static ResourceKey<VillagerProfession> nativeProfession(Career career) {
        if (career == Career.SMITH) return VillagerProfession.TOOLSMITH;
        return career.vanilla() == null ? VillagerProfession.NITWIT : career.vanilla();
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
        chooseCareer(player, villager, Career.valueOf(role.name()));
    }

    public void assignProfession(ServerPlayer player, Villager villager, PastJob job, GlobalPos station, GlobalPos destination) {
        throw new IllegalStateException("kingdomsofmc.profession.need_structure");
    }

    public void onDeath(Villager villager) {
        if (managed(villager)) clearProfession(villager);
        dropWorkCargo(villager);
    }

    public void onRelease(Villager villager) {
        if (!managed(villager)) return;
        Career previous = currentCareer(villager);
        if (previous != null && previous != selectedCareer(villager)) attachments(villager).setAttached(CAREER, previous);
        clearOrder(villager);
        clearProfession(villager);
        dropWorkCargo(villager);
        if ((selectedCareer(villager) != null || careerPending(villager)) && villager.level() instanceof ServerLevel level) {
            releaseWorkPoi(villager, MemoryModuleType.JOB_SITE);
            releaseWorkPoi(villager, MemoryModuleType.POTENTIAL_JOB_SITE);
            setVanillaProfession(villager, level, VillagerProfession.NONE);
        }
        attachments(villager).removeAttached(CAREER_PENDING);
        VillagerPresentation.setProfessionLook(villager, null);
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
            if (order != null || job != null || intendedProfession(villager) != null
                    || careerPending(villager) || attachments(villager).hasAttached(WORK_CARGO)
                    || VillagerPresentation.outfit(villager) != VillagerPresentation.Outfit.WANDERER) onRelease(villager);
            onUnload(villager);
            return;
        }
        Career career = selectedCareer(villager);
        var profile = roster.find(villager.getUUID()).orElse(null);
        if (profile == null || profile.role().military()
                || profile.training() != null && (order == null || order.base().isEmpty())) {
            clearOrder(villager);
            clearProfession(villager);
            onUnload(villager);
            return;
        }
        var level = (ServerLevel) villager.level();
        if (career == Career.MINER && recoverMine(villager, level, owner, order == null, now)) return;
        boolean follows = order != null && order.follower().isPresent();
        if (villager.isNoAi() || IronChains.isLinked(villager) || !follows && !access.withinWorkHours(villager)
                || villager.isSleeping() || villager.isPassenger()
                || !follows && (villager.getTarget() != null || villager.getBrain().isActive(Activity.PANIC))) {
            if (career == Career.MINER && !villager.isNoAi() && !IronChains.isLinked(villager)
                    && !villager.isSleeping() && !villager.isPassenger()
                    && Math.floorMod(level.getDefaultClockTime(), 24_000L) >= 12_000L
                    && leaveMineToSleep(villager, level, owner, now)) return;
            clearMineExit(villager);
            stopWalking(villager);
            WandererWork.stopHunting(villager);
            if (schedulesCareer(villager)) ProfessionActions.stop(villager);
            return;
        }
        clearMineExit(villager);
        if (order == null) {
            if (schedulesCareer(villager)) {
                if (job != null) clearProfession(villager);
                workCareer(villager, level, owner, career, now);
            } else if (job != null) {
                if (career == null) saveCareer(villager, Career.valueOf(job.job().name()));
            } else onUnload(villager);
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

    private boolean recoverMine(Villager worker, ServerLevel level, UUID owner, boolean working, long now) {
        var cycle = careers.get(worker.getUUID());
        if (KingdomsMod.rescueMiner(level, worker, null, null, now)) {
            pauseMineTravel(worker, careers.computeIfAbsent(worker.getUUID(), ignored -> new CareerCycle()));
            return true;
        }
        if (cycle == null) return false;
        if (cycle.recoveringMine) {
            cycle.recoveringMine = false;
            cycle.mineStep = -1;
            cycle.crossingMine = false;
            cycle.nextPath = now;
            cycle.mineFooting = null;
        }
        if (!working || worker.isNoAi() || worker.isSleeping() || worker.isPassenger() || IronChains.isLinked(worker)
                || cycle.site == null || cycle.mineRoute.isEmpty()
                || !cycle.site.entrance().dimension().equals(level.dimension())) return false;

        BlockPos feet = worker.blockPosition();
        int routeY = mineRouteHeight(cycle, feet);
        if (routeY == Integer.MIN_VALUE) return false;
        double belowRoute = routeY - worker.getY();
        if (belowRoute < 2.75D) {
            if (worker.onGround() && belowRoute >= -2.0D) {
                cycle.mineFooting = BlockPos.containing(worker.getX(), worker.getY() + 0.5D, worker.getZ());
                cycle.mineFootingY = worker.getY();
            }
            return false;
        }
        boolean belowFooting = cycle.mineFooting != null && cycle.mineFootingY - worker.getY() >= 3.0D;
        if (now < cycle.nextMineRescue || !belowFooting && worker.fallDistance < 3.0D
                || !access.workerEligible(owner, worker)) return false;

        cycle.nextMineRescue = now + 20 + Math.floorMod(worker.getUUID().hashCode(), 7);
        var footing = cycle.mineFooting;
        if (!belowFooting || !level.hasChunkAt(footing)) {
            footing = cycle.mineRoute.stream().filter(pos -> pos.getY() - worker.getY() >= 3.0D)
                    .filter(level::hasChunkAt).min(Comparator.comparingDouble(pos -> pos.distToCenterSqr(worker.position())))
                    .orElse(null);
        }
        if (footing == null || !KingdomsMod.rescueMiner(level, worker, cycle.site, footing, now)) return false;
        pauseMineTravel(worker, cycle);
        return true;
    }

    private void pauseMineTravel(Villager worker, CareerCycle cycle) {
        if (!cycle.recoveringMine) {
            cycle.recoveringMine = true;
            stopWalking(worker);
            ProfessionActions.stop(worker);
        }
        if (!exitingMine(worker)) attachments(worker).setAttached(EXITING_MINE, true);
    }

    private static int mineRouteHeight(CareerCycle cycle, BlockPos feet) {
        var entrance = cycle.mineRoute.getFirst();
        var station = cycle.mineRoute.getLast();
        int alongX = Integer.signum(station.getX() - entrance.getX());
        int alongZ = Integer.signum(station.getZ() - entrance.getZ());
        int x = feet.getX() - entrance.getX();
        int z = feet.getZ() - entrance.getZ();
        int along = x * alongX + z * alongZ;
        int length = Math.abs(entrance.getX() - station.getX()) + Math.abs(entrance.getZ() - station.getZ());
        if (along < -2 || along > length + 2 || Math.abs(x * alongZ - z * alongX) > 4) return Integer.MIN_VALUE;
        // Mine stairs lose one block per step and end in a level chamber.
        return Math.max(station.getY(), entrance.getY() - Math.max(0, along));
    }

    private void workCareer(Villager worker, ServerLevel level, UUID owner, Career career, long now) {
        if (!access.workerEligible(owner, worker)) {
            stopCareerTravel(worker);
            return;
        }
        var clock = careers.computeIfAbsent(worker.getUUID(), ignored -> new CareerCycle());
        if (now >= clock.nextSearch) {
            clock.nextSearch = now + 160 + Math.floorMod(worker.getUUID().hashCode(), 35);
            var projects = KingdomsMod.blueprints(level.getServer());
            if (projects == null || clock.site == null || !projects.worksiteActive(level, clock.site)) {
                clock.site = CareerWorkplaces.find(level, owner, worker, career);
                clock.entered = false;
                clock.stock = null;
                if (career == Career.MINER) {
                    clock.mineRoute = clock.site == null || projects == null ? List.of() : projects.mineRoute(clock.site);
                    clock.mineStep = -1;
                    clock.mineFooting = null;
                    clock.crossingMine = false;
                }
            }
            if (clock.site != null) {
                var warehouse = CareerWorkplaces.warehouse(level, owner, worker);
                clock.stock = warehouse == null ? clock.site.entrance() : warehouse.entrance();
                if (!atActiveCareerSite(worker)) attachments(worker).setAttached(CAREER_AT_SITE, true);
            } else {
                stopCareerTravel(worker);
                return;
            }
        }
        if (clock.site == null) return;
        if (now < clock.nextPath) {
            // Handoff between known waypoints before movement ends, without scanning the worksite again.
            if (mineWaypointReached(worker, clock)) walkMine(worker, clock, clock.returning);
            return;
        }
        clock.nextPath = now + (level.hasNearbyAlivePlayer(worker.getX(), worker.getY(), worker.getZ(), 96) ? 18 : 46);
        var projects = KingdomsMod.blueprints(level.getServer());
        if (projects == null || !projects.worksiteActive(level, clock.site)) {
            clock.site = null;
            clock.nextSearch = now + 100;
            stopCareerTravel(worker);
            return;
        }
        BlockPos entrance = clock.site.entrance().pos();
        List<ItemStack> cargo = attachments(worker).getAttached(WORK_CARGO);
        boolean delivering = cargo != null && !cargo.isEmpty();
        if (delivering && now < clock.holdUntil) return;
        boolean mine = career == Career.MINER;
        boolean belowSurface = worker.getY() < entrance.getY() - 3;
        if (mine) {
            if (delivering && (clock.entered || belowSurface) && walkMine(worker, clock, true)) return;
            if (!delivering) {
                if (!clock.entered && !belowSurface
                        && !entrance.closerToCenterThan(worker.position(), 2)) {
                    walk(worker, new WalkTarget(entrance, 0.64F, 1));
                    return;
                }
                clock.entered = true;
                if (walkMine(worker, clock, false)) return;
            }
        }
        GlobalPos destination = delivering ? clock.stock : clock.site.station();
        if (destination == null || !destination.dimension().equals(level.dimension()) || !loaded(level, destination.pos())
                || !ownsWorksite(owner, level, destination.pos())) {
            stopCareerTravel(worker);
            return;
        }
        if (worker.position().distanceToSqr(Vec3.atBottomCenterOf(destination.pos())) > (mine ? 3.25 : 7.0)) {
            walk(worker, new WalkTarget(destination.pos(), 0.64F, 1));
            return;
        }
        if (delivering) {
            var warehouse = KingdomsMod.warehouse(level.getServer());
            if (warehouse != null && warehouse.deposit(owner, cargo)) {
                attachments(worker).removeAttached(WORK_CARGO);
                clock.entered = false;
            }
            return;
        }
        if (now < clock.nextProduction) return;
        clock.nextProduction = now + CareerProduction.interval(career) + Math.floorMod(worker.getUUID().hashCode(), 25);
        setVanillaProfession(worker, level, nativeProfession(career));
        List<ItemStack> produced = CareerProduction.work(level, worker, owner, career, clock.site,
                target -> ownsWorksite(owner, level, target));
        if (produced != null) {
            if (!produced.isEmpty()) {
                attachments(worker).setAttached(WORK_CARGO, produced);
                clock.holdUntil = now + (mine ? 40 : career == Career.FISHERMAN ? 60 : 20);
            }
            roster.addExperience(worker.getUUID(), 1);
        }
    }

    private boolean leaveMineToSleep(Villager worker, ServerLevel level, UUID owner, long now) {
        var cycle = careers.computeIfAbsent(worker.getUUID(), ignored -> new CareerCycle());
        if (cycle.site == null && now >= cycle.nextSearch) {
            cycle.nextSearch = now + 160;
            cycle.site = CareerWorkplaces.find(level, owner, worker, Career.MINER);
            if (cycle.site != null) {
                cycle.mineRoute = KingdomsMod.blueprints(level.getServer()).mineRoute(cycle.site);
                cycle.mineStep = -1;
                cycle.mineFooting = null;
                cycle.crossingMine = false;
            }
        }
        if (cycle.site == null || cycle.mineRoute.isEmpty()) return false;
        var entrance = cycle.site.entrance().pos();
        boolean belowSurface = worker.getY() < entrance.getY() - 2
                && cycle.mineRoute.stream().anyMatch(point -> point.closerToCenterThan(worker.position(), 6.0));
        if (!belowSurface && !exitingMine(worker)) return false;
        if (!exitingMine(worker)) attachments(worker).setAttached(EXITING_MINE, true);
        ProfessionActions.stop(worker);
        if (now < cycle.nextPath && !mineWaypointReached(worker, cycle)) return true;
        cycle.nextPath = now + 12;
        if (walkMine(worker, cycle, true)) return true;
        cycle.entered = false;
        stopWalking(worker);
        return false;
    }

    private boolean walkMine(Villager worker, CareerCycle cycle, boolean returning) {
        List<BlockPos> route = cycle.mineRoute;
        if (route.isEmpty()) return false;
        if (cycle.mineStep < 0 || cycle.returning != returning) {
            cycle.returning = returning;
            cycle.mineStep = 0;
            double best = Double.POSITIVE_INFINITY;
            for (int step = 0; step < route.size(); step++) {
                double distance = route.get(step).distToCenterSqr(worker.position());
                if (distance >= best) continue;
                best = distance;
                cycle.mineStep = step;
            }
        }
        int last = returning ? 0 : route.size() - 1;
        BlockPos waypoint = route.get(cycle.mineStep);
        if (reachedMineWaypoint(worker, waypoint)) {
            if (cycle.mineStep == last) {
                cycle.crossingMine = false;
                if (returning) cycle.entered = false;
                return false;
            }
            cycle.mineStep += returning ? -1 : 1;
            waypoint = route.get(cycle.mineStep);
        }
        cycle.crossingMine = true;
        walk(worker, new WalkTarget(waypoint, 0.68F, 1));
        return true;
    }

    private static boolean mineWaypointReached(Villager worker, CareerCycle cycle) {
        return cycle.crossingMine && reachedMineWaypoint(worker, cycle.mineRoute.get(cycle.mineStep));
    }

    private static boolean reachedMineWaypoint(Villager worker, BlockPos waypoint) {
        return waypoint.distManhattan(worker.blockPosition()) <= 1
                || waypoint.closerToCenterThan(worker.position(), 1.8);
    }

    private static void clearMineExit(Villager worker) {
        if (exitingMine(worker)) attachments(worker).removeAttached(EXITING_MINE);
    }

    private void stopCareerTravel(Villager worker) {
        var cycle = careers.get(worker.getUUID());
        if (cycle != null) cycle.crossingMine = false;
        if (atActiveCareerSite(worker)) attachments(worker).removeAttached(CAREER_AT_SITE);
        stopWalking(worker);
        ProfessionActions.stop(worker);
    }

    private static void dropWorkCargo(Villager worker) {
        var cargo = attachments(worker).removeAttached(WORK_CARGO);
        if (cargo != null && worker.level() instanceof ServerLevel level) cargo.forEach(stack -> worker.spawnAtLocation(level, stack));
    }

    private void track(Villager villager) {
        UUID id = villager.getUUID();
        if (loaded.put(id, villager) == null) orders.addLast(id);
    }

    private void untrackIdle(Villager villager) {
        if (!managed(villager)) onUnload(villager);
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
                && previous.getSpeedModifier() == target.getSpeedModifier()
                && previous.getCloseEnoughDist() == target.getCloseEnoughDist()
                && villager.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == previous) return;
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
