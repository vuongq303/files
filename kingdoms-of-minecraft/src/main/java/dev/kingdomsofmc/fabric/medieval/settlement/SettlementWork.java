package dev.kingdomsofmc.fabric.medieval.settlement;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.fabric.BlueprintConstruction;
import dev.kingdomsofmc.fabric.KingdomsMod;
import dev.kingdomsofmc.fabric.SettlementBlockEvents;
import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout.District;
import dev.kingdomsofmc.fabric.villager.BuilderFocus;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.fabric.wanderer.Wanderers.Career;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.npc.villager.VillagerType;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;

import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** Work schedules are sampled only for active, loaded settlements. */
final class SettlementWork {
    private static final int[] REPAIR_MERLONS = {-12, -10, 10, 12};
    private static final int WORK_INTERVAL = 200;
    private static final AttachmentType<WorkCycle> WORK_CYCLE = AttachmentRegistry.createDefaulted(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "settlement_work_cycle"), WorkCycle::new);

    private SettlementWork() { }

    private static final class WorkCycle {
        UUID site;
        Duty duty;
        CityLayout.Plot workshop;
        long nextWork;
        long nextBinding;
        long cargoReadyAt;
    }

    static void tickWorker(ServerLevel level, SettlementData.Site site, UUID owner, Kingdoms kingdoms,
                           NpcRoster roster, long now, SettlementData.Unit unit, Villager villager) {
        Duty duty = unit.duty();
        if (site.adopted || unit.dead() || duty == Duty.GOLEM || duty == Duty.DISCHARGED
                || duty == Duty.KING || duty.military() || !villager.isAlive() || villager.isBaby() || villager.isSleeping()
                || villager.isTrading() || villager.isPassenger()
                || Math.floorMod(level.getDefaultClockTime(), 24_000L) >= 12_000
                || villager.getBrain().isActive(Activity.PANIC) || villager.getBrain().isActive(Activity.HIDE)
                || villager.getBrain().isActive(Activity.RAID) || villager.getBrain().isActive(Activity.PRE_RAID)
                || kingdoms.citizenOwner(unit.id()).filter(owner::equals).isEmpty()
                || roster.find(unit.id()).map(profile -> profile.role().military()).orElse(false)) return;

        var work = ((AttachmentTarget) (Object) villager).getAttachedOrCreate(WORK_CYCLE);
        if (work.duty != duty || !site.id.equals(work.site)) {
            work.site = site.id;
            work.duty = duty;
            work.workshop = site.formation.isPresent() ? CityPopulation.occupation(site.city, duty) : null;
            work.nextBinding = now + Math.floorMod(unit.id().hashCode(), WORK_INTERVAL);
            work.nextWork = work.nextBinding;
        }
        if (duty == Duty.MINER) {
            var careers = KingdomsMod.wanderers(level.getServer());
            if (careers != null) careers.registerExistingMiner(villager);
            return;
        }
        var workshop = work.workshop;
        if (Wanderers.hasWorkCargo(villager)) {
            if (now < work.cargoReadyAt) return;
            BlockPos depot = site.city == null ? SettlementService.station(site, Duty.PORTER)
                    : CityPopulation.surface(level, CityPopulation.closest(site.city, District.WAREHOUSE, villager.blockPosition()));
            if (!SettlementService.loaded(level, depot)) return;
            if (SettlementService.close(villager, depot, 2)) Wanderers.deliverWorkCargo(level, villager, owner);
            else walk(villager, depot);
            return;
        }
        Predicate<BlockPos> owned = pos -> site.city == null
                ? kingdoms.territory(new Kingdoms.Land(level.dimension().identifier().toString(), pos.getX() >> 4,
                        pos.getZ() >> 4)).filter(realm -> realm.owner().equals(owner)).isPresent()
                : site.city.contains(pos.getX(), pos.getZ(), 0);
        if (workshop != null && villager.getVillagerXp() == 0 && now >= work.nextBinding) {
            work.nextBinding = now + WORK_INTERVAL;
            bindWorkshop(level, site, villager, duty, workshop);
        }
        BlockPos station = site.city == null ? SettlementService.station(site, duty)
                : cityStation(level, site, villager, duty, workshop);
        if (!SettlementService.loaded(level, station)) return;
        boolean workStep = now >= work.nextWork;
        if (site.city == null && duty == Duty.BUILDER && repairWall(level, site, villager, owner, kingdoms, workStep)) {
            if (workStep) work.nextWork = now + WORK_INTERVAL;
            return;
        }
        if (!SettlementService.close(villager, station, 3)) {
            walk(villager, station);
            return;
        }
        if (!workStep || !KingdomOptions.current().generateProfessionBuildings()) return;
        work.nextWork = now + WORK_INTERVAL;
        if (duty != Duty.BUILDER) {
            var career = duty == Duty.MERCHANT ? Career.TRADER : Career.valueOf(duty.name());
            BlockPos post = workshop == null ? station : workshop.workstation(station.getY());
            if (Wanderers.performRegisteredWork(level, villager, owner, career, post, null, owned)) {
                work.cargoReadyAt = now + (career == Career.FISHERMAN ? 60 : 20);
                if (roster.find(villager.getUUID()).filter(profile -> profile.stage() == NpcRoster.Stage.ADULT).isPresent()) {
                    roster.addExperience(villager.getUUID(), 1);
                }
            }
            if (duty == Duty.HUNTER && Wanderers.isHunting(villager)) work.nextWork = now + 23;
        }
    }

    static void tickCourt(Villager ruler, SettlementData.Site site) {
        if (ruler.isSleeping() || ruler.getBrain().isActive(Activity.PANIC)
                || !(ruler.level() instanceof ServerLevel level)) return;
        BlockPos throne = site.city == null ? SettlementService.station(site, Duty.KING) : site.city.throne();
        if (SettlementService.loaded(level, throne) && !SettlementService.close(ruler, throne, 3)) walk(ruler, throne);
    }

    private static BlockPos cityStation(ServerLevel level, SettlementData.Site site, Villager villager, Duty duty,
                                        CityLayout.Plot workshop) {
        BlockPos position = villager.blockPosition();
        if (workshop != null) return CityPopulation.surface(level, workshop.entrance(site.center.getY()));
        if (duty == Duty.SMITH) return CityPopulation.surface(level, CityPopulation.forge(site.city, position));
        District district = switch (duty) {
            case FARMER -> District.FARM;
            case MERCHANT -> District.MARKET;
            case PORTER -> District.WAREHOUSE;
            case BUILDER, MINER, CARPENTER -> District.CRAFT;
            default -> District.RESIDENTIAL;
        };
        return CityPopulation.surface(level, CityPopulation.closest(site.city, district, position));
    }

    static void profession(Villager villager, SettlementData.Site site, Duty duty, boolean generated) {
        professionLook(villager, duty);
        var level = (ServerLevel) villager.level();
        if (generated) villager.setVillagerData(villager.getVillagerData().withType(level.registryAccess(), type(site.province)));
        if (generated) {
            villager.setVillagerData(villager.getVillagerData().withProfession(level.registryAccess(), profession(duty, site.formation.isPresent())));
            if (site.formation.isPresent()) {
                var plot = CityPopulation.occupation(site.city, duty);
                if (plot != null) bindWorkshop(level, site, villager, duty, plot);
            }
        }
    }

    static void professionLook(Villager villager, Duty duty) {
        if (duty.military() || Wanderers.selectedCareer(villager) != null) return;
        var look = switch (duty) {
            case KING, CIVILIAN, DISCHARGED, GOLEM -> null;
            case MERCHANT -> VillagerPresentation.ProfessionLook.TRADER;
            default -> VillagerPresentation.ProfessionLook.valueOf(duty.name());
        };
        VillagerPresentation.setProfessionLook(villager, look);
    }

    private static void bindWorkshop(ServerLevel level, SettlementData.Site site, Villager villager,
                                     Duty duty, CityLayout.Plot plot) {
        var profession = profession(duty, true);
        if (profession.equals(VillagerProfession.NONE)) return;
        BlockPos target = plot.workstation(site.center.getY());
        if (!SettlementService.loaded(level, target)) return;
        var brain = villager.getBrain();
        if (villager.getVillagerData().profession().is(profession)
                && brain.getMemory(MemoryModuleType.JOB_SITE).filter(job -> job.dimension().equals(level.dimension())
                && sameColumn(job.pos(), target)).isPresent()) return;
        var job = level.registryAccess().lookupOrThrow(Registries.VILLAGER_PROFESSION)
                .getOrThrow(profession).value().heldJobSite();
        var manager = level.getPoiManager();
        BlockPos position = manager.getInChunk(job, ChunkPos.containing(target), PoiManager.Occupancy.ANY)
                .map(PoiRecord::getPos).filter(pos -> sameColumn(pos, target))
                .min(Comparator.comparingDouble(target::distSqr)).orElse(null);
        if (position == null) return;
        GlobalPos assigned = GlobalPos.of(level.dimension(), position);
        if (brain.getMemory(MemoryModuleType.JOB_SITE).filter(assigned::equals).isEmpty()) {
            boolean alreadyReserved = brain.getMemory(MemoryModuleType.POTENTIAL_JOB_SITE).filter(assigned::equals).isPresent();
            if (!alreadyReserved && !reserveWorkshop(level, site, villager, assigned, job)) return;
            if (!alreadyReserved) villager.releasePoi(MemoryModuleType.POTENTIAL_JOB_SITE);
            brain.eraseMemory(MemoryModuleType.POTENTIAL_JOB_SITE);
            villager.releasePoi(MemoryModuleType.JOB_SITE);
            brain.setMemory(MemoryModuleType.JOB_SITE, assigned);
        }
        villager.setVillagerData(villager.getVillagerData().withProfession(level.registryAccess(), profession));
        villager.refreshBrain(level);
    }

    private static boolean reserveWorkshop(ServerLevel level, SettlementData.Site site, Villager worker, GlobalPos assigned,
                                           Predicate<Holder<PoiType>> type) {
        var manager = level.getPoiManager();
        BlockPos position = assigned.pos();
        if (manager.take(type, (poi, pos) -> position.equals(pos), position, 1).isPresent()) return true;
        for (var unit : site.units.values()) {
            if (unit.dead() || unit.id().equals(worker.getUUID())
                    || !(level.getEntity(unit.id()) instanceof Villager other) || !other.isAlive()
                    || other.getVillagerXp() != 0) continue;
            var brain = other.getBrain();
            boolean current = brain.getMemory(MemoryModuleType.JOB_SITE).filter(assigned::equals).isPresent();
            boolean pending = brain.getMemory(MemoryModuleType.POTENTIAL_JOB_SITE).filter(assigned::equals).isPresent();
            if (!current && !pending) continue;
            var ownPlot = CityPopulation.occupation(site.city, unit.duty());
            if (ownPlot != null && sameColumn(ownPlot.workstation(site.center.getY()), position)) return false;
            if (current) {
                other.releasePoi(MemoryModuleType.JOB_SITE);
                brain.eraseMemory(MemoryModuleType.JOB_SITE);
            } else other.releasePoi(MemoryModuleType.POTENTIAL_JOB_SITE);
            if (pending) brain.eraseMemory(MemoryModuleType.POTENTIAL_JOB_SITE);
            return manager.take(type, (poi, pos) -> position.equals(pos), position, 1).isPresent();
        }
        return false;
    }

    private static boolean sameColumn(BlockPos first, BlockPos second) {
        return first.getX() == second.getX() && first.getZ() == second.getZ();
    }

    static void removeMilitaryEquipment(Villager villager) {
        for (EquipmentSlot slot : new EquipmentSlot[] {
                EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
                EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND
        }) {
            villager.setItemSlot(slot, ItemStack.EMPTY);
        }
    }

    private static ResourceKey<VillagerType> type(String province) {
        return switch (province) {
            case "desert" -> VillagerType.DESERT;
            case "taiga" -> VillagerType.TAIGA;
            case "snow" -> VillagerType.SNOW;
            case "savanna" -> VillagerType.SAVANNA;
            case "swamp" -> VillagerType.SWAMP;
            case "jungle" -> VillagerType.JUNGLE;
            default -> VillagerType.PLAINS;
        };
    }

    private static ResourceKey<VillagerProfession> profession(Duty duty, boolean modern) {
        return switch (duty) {
            case FARMER -> VillagerProfession.FARMER;
            case FISHERMAN -> VillagerProfession.FISHERMAN;
            case SHEPHERD -> VillagerProfession.SHEPHERD;
            case BUTCHER -> VillagerProfession.BUTCHER;
            case LEATHERWORKER -> VillagerProfession.LEATHERWORKER;
            case SMITH -> modern ? VillagerProfession.TOOLSMITH : VillagerProfession.ARMORER;
            case MINER -> modern ? VillagerProfession.ARMORER : VillagerProfession.TOOLSMITH;
            case ARMORER -> VillagerProfession.ARMORER;
            case TOOLSMITH -> VillagerProfession.TOOLSMITH;
            case WEAPONSMITH -> VillagerProfession.WEAPONSMITH;
            case BUILDER, MASON -> VillagerProfession.MASON;
            case CARTOGRAPHER -> VillagerProfession.CARTOGRAPHER;
            case CLERIC -> VillagerProfession.CLERIC;
            case MERCHANT -> modern ? VillagerProfession.CARTOGRAPHER : VillagerProfession.CLERIC;
            case LIBRARIAN -> VillagerProfession.LIBRARIAN;
            case CARPENTER, FLETCHER -> VillagerProfession.FLETCHER;
            default -> VillagerProfession.NONE;
        };
    }

    private static boolean repairWall(ServerLevel level, SettlementData.Site site, Villager worker, UUID owner,
                                      Kingdoms kingdoms, boolean workStep) {
        if (!KingdomOptions.current().generateCityWalls() || !level.getGameRules().get(GameRules.MOB_GRIEFING)
                || KingdomsMod.warehouse(level.getServer()) == null) return false;
        var stock = KingdomsMod.warehouse(level.getServer());
        BlockState masonry = masonry(site);
        if (stock.count(owner, masonry.getBlock().asItem()) == 0) return false;
        for (int x : REPAIR_MERLONS) {
            BlockPos gap = site.center.offset(x, 5, 28);
            if (!SettlementService.loaded(level, gap) || !level.getBlockState(gap).isAir()) continue;
            BlockState support = level.getBlockState(gap.below());
            if (!support.equals(masonry) || !SettlementService.clear(level, gap.north(), 2)) continue;
            if (!BlueprintConstruction.canWorkAt(worker, gap)) {
                BuilderFocus.clear(worker);
                walk(worker, gap.north());
                return true;
            }
            worker.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            worker.getNavigation().stop();
            BuilderFocus.lookAt(worker, gap);
            if (workStep && BuilderFocus.facing(worker, gap) && level.getEntities(null, new AABB(gap)).isEmpty()
                    && SettlementBlockEvents.BEFORE_CHANGE.invoker().allow(level, gap, worker, support)) {
                if (stock.work(owner, Map.of(masonry.getBlock().asItem(), 1), 1, null, 0, worker.getRandom(),
                        java.util.List.of(), () -> level.setBlockAndUpdate(gap, support))) {
                    ProfessionActions.playBuildImpact(worker, Action.BUILD_PLACE, gap, support.getBlock().asItem());
                    var sound = support.getSoundType();
                    level.playSound(null, gap, sound.getPlaceSound(), SoundSource.BLOCKS,
                            (sound.getVolume() + 1F) / 2F, sound.getPitch() * 0.8F);
                }
            }
            return true;
        }
        return false;
    }

    private static BlockState masonry(SettlementData.Site site) {
        String province = KingdomOptions.current().biomeSpecificArchitecture() ? site.province : "plains";
        var wall = switch (province) {
            case "desert" -> Blocks.CUT_SANDSTONE;
            case "taiga" -> Blocks.COBBLESTONE;
            case "snow" -> Blocks.POLISHED_DEEPSLATE;
            case "savanna" -> Blocks.RED_SANDSTONE;
            case "swamp" -> Blocks.MOSSY_STONE_BRICKS;
            case "jungle" -> Blocks.MOSSY_COBBLESTONE;
            default -> Blocks.STONE_BRICKS;
        };
        return wall.defaultBlockState();
    }

    private static void walk(Villager villager, BlockPos station) {
        var brain = villager.getBrain();
        var target = brain.getMemory(MemoryModuleType.WALK_TARGET);
        if (target.isPresent() && target.orElseThrow().getTarget().currentBlockPosition().equals(station)) return;
        var active = villager.getNavigation().getPath();
        if (active != null && !active.isDone() && active.getTarget().equals(station)) return;
        brain.setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(station, 0.55F, 1));
    }
}
