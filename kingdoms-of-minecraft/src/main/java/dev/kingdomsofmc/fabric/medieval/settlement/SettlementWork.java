package dev.kingdomsofmc.fabric.medieval.settlement;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.SettlementBlockEvents;
import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout.District;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.fabric.wanderer.Wanderers.PastJob;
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
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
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
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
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
    private static final int CROP_SEARCH_INTERVAL = 40;
    private static final AttachmentType<WorkCycle> WORK_CYCLE = AttachmentRegistry.createDefaulted(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "settlement_work_cycle"), WorkCycle::new);
    private static final Map<Item, Resource> WAREHOUSE_RESOURCES = Map.of(
            Items.WHEAT, Resource.FOOD, Items.IRON_INGOT, Resource.IRON, Items.GOLD_INGOT, Resource.GOLD,
            Items.COBBLESTONE, Resource.STONE, Items.EMERALD, Resource.TREASURY);

    private SettlementWork() { }

    private static final class WorkCycle {
        UUID site;
        Duty duty;
        CityLayout.Plot workshop;
        long nextWork;
        long nextBinding;
        long nextCropSearch;
        BlockPos crop;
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
            work.nextCropSearch = now;
            work.crop = null;
        }
        var workshop = work.workshop;
        if (workshop != null && villager.getVillagerXp() == 0 && now >= work.nextBinding) {
            work.nextBinding = now + WORK_INTERVAL;
            bindWorkshop(level, site, villager, duty, workshop);
        }
        BlockPos station = site.city == null ? SettlementService.station(site, duty)
                : cityStation(level, site, villager, duty, workshop);
        if (!SettlementService.loaded(level, station)) return;
        if (duty == Duty.FARMER) {
            farm(level, villager, station, owner, kingdoms, roster, work, now);
            return;
        }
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
        switch (duty) {
            case HUNTER, RANCHER, COOK, STOREKEEPER, HEALER -> {
                if (workshop == null) return;
                BlockPos post = workshop.workstation(station.getY());
                if (!SettlementService.loaded(level, post) || !SettlementService.close(villager, post, 4)) return;
                BlockPos stock = site.city.houseVersion() >= 2 ? post.offset(-3, 0, -2) : post;
                Wanderers.performSettlementWork(level, villager, PastJob.valueOf(duty.name()), post, stock,
                        owner, kingdoms, pos -> site.city.contains(pos.getX(), pos.getZ(), 0));
                if (duty == Duty.HUNTER && Wanderers.isHunting(villager)) work.nextWork = now + 20;
            }
            case MERCHANT -> {
                if (trade(owner, kingdoms)) ProfessionActions.play(villager, Action.WORK, 16);
            }
            case MINER -> {
                BlockPos start = site.city == null ? site.center.offset(14, 0, -12) : station.offset(3, 0, -1);
                gather(level, villager, start, site.city == null ? start.south(2) : start, owner, kingdoms, false);
            }
            case CARPENTER -> {
                BlockPos start = site.city == null ? site.center.offset(-16, 0, -13) : station.offset(-3, 0, -1);
                gather(level, villager, start, site.city == null ? start.offset(0, 1, 2) : start, owner, kingdoms, true);
            }
            case PORTER -> storeDelivery(level, site, villager, owner, kingdoms, station, workshop);
            default -> { }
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

    private static void farm(ServerLevel level, Villager worker, BlockPos station, UUID owner, Kingdoms kingdoms,
                             NpcRoster roster, WorkCycle work, long now) {
        if (!level.getGameRules().get(GameRules.MOB_GRIEFING)) return;
        if (!SettlementService.close(worker, station, 12)) {
            walk(worker, station);
            return;
        }
        if (work.crop != null && (!work.crop.closerThan(station, 8) || !matureWheat(level, work.crop))) work.crop = null;
        if (work.crop == null && now >= work.nextCropSearch) {
            work.nextCropSearch = now + CROP_SEARCH_INTERVAL;
            work.crop = matureCrop(level, station, worker.blockPosition());
        }
        BlockPos crop = work.crop;
        if (crop == null) {
            if (!SettlementService.close(worker, station, 3)) walk(worker, station);
            return;
        }
        if (!SettlementService.close(worker, crop, 2.5)) {
            walk(worker, crop);
            return;
        }
        var replacement = Blocks.WHEAT.defaultBlockState();
        if (!SettlementBlockEvents.BEFORE_CHANGE.invoker().allow(level, crop, worker, replacement)) return;
        try {
            kingdoms.add(owner, Resource.FOOD, 1);
        } catch (Kingdoms.Failure full) {
            return;
        }
        if (!level.setBlockAndUpdate(crop, replacement)) {
            kingdoms.spend(owner, Resource.FOOD, 1);
            return;
        }
        ProfessionActions.harvestAndSow(worker);
        worker.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
        work.crop = null;
        work.nextCropSearch = now;
        var profile = roster.find(worker.getUUID()).orElse(null);
        if (profile != null && profile.stage() == NpcRoster.Stage.ADULT) roster.addExperience(worker.getUUID(), 1);
    }

    private static boolean matureWheat(ServerLevel level, BlockPos pos) {
        if (!SettlementService.loaded(level, pos)) return false;
        var state = level.getBlockState(pos);
        return state.is(Blocks.WHEAT) && ((CropBlock) Blocks.WHEAT).isMaxAge(state)
                && level.getBlockState(pos.below()).is(Blocks.FARMLAND);
    }

    private static BlockPos matureCrop(ServerLevel level, BlockPos station, BlockPos worker) {
        BlockPos nearest = null;
        double distance = Double.POSITIVE_INFINITY;
        int minX = station.getX() - 5;
        int maxX = station.getX() + 5;
        int minZ = station.getZ() - 5;
        int maxZ = station.getZ() + 5;
        int floor = station.getY();
        var pos = new BlockPos.MutableBlockPos();
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                var chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (int z = Math.max(minZ, cz << 4); z <= Math.min(maxZ, (cz << 4) + 15); z++) {
                    for (int x = Math.max(minX, cx << 4); x <= Math.min(maxX, (cx << 4) + 15); x++) {
                        for (int y = floor - 1; y <= floor + 1; y++) {
                            var state = chunk.getBlockState(pos.set(x, y, z));
                            if (!state.is(Blocks.WHEAT) || !((CropBlock) Blocks.WHEAT).isMaxAge(state)) continue;
                            double current = pos.distSqr(worker);
                            if (current >= distance || !chunk.getBlockState(pos.set(x, y - 1, z)).is(Blocks.FARMLAND)) continue;
                            distance = current;
                            nearest = new BlockPos(x, y, z);
                        }
                    }
                }
            }
        }
        return nearest;
    }

    private static boolean trade(UUID owner, Kingdoms kingdoms) {
        var realm = kingdoms.realm(owner).orElse(null);
        if (realm == null || realm.balance(Resource.FOOD) < 30
                || realm.balance(Resource.TREASURY) > Kingdoms.MAX_RESOURCE - 2) return false;
        kingdoms.spend(owner, Resource.FOOD, 4);
        kingdoms.add(owner, Resource.TREASURY, 2);
        return true;
    }

    private static void gather(ServerLevel level, Villager worker, BlockPos min, BlockPos max, UUID owner,
                               Kingdoms kingdoms, boolean wood) {
        if (!level.getGameRules().get(GameRules.MOB_GRIEFING)) return;
        for (int y = max.getY(); y >= min.getY(); y--) {
            for (int z = min.getZ(); z <= max.getZ(); z++) {
                var pos = new BlockPos(min.getX(), y, z);
                if (!SettlementService.loaded(level, pos) || !SettlementService.close(worker, pos, 3)) continue;
                var stock = level.getBlockState(pos);
                Resource material = wood && stock.is(BlockTags.LOGS) ? Resource.WOOD :
                        !wood && (stock.is(Blocks.IRON_ORE) || stock.is(Blocks.DEEPSLATE_IRON_ORE)) ? Resource.IRON :
                        !wood && stock.is(Blocks.STONE) ? Resource.STONE : null;
                if (material != null && harvest(level, pos, worker, owner, kingdoms, material)) return;
            }
        }
    }

    private static boolean harvest(ServerLevel level, BlockPos pos, Villager worker, UUID owner, Kingdoms kingdoms,
                                   Resource material) {
        BlockState air = Blocks.AIR.defaultBlockState();
        if (!SettlementBlockEvents.BEFORE_CHANGE.invoker().allow(level, pos, worker, air)) return false;
        try {
            kingdoms.add(owner, material, 1);
        } catch (Kingdoms.Failure full) {
            return false;
        }
        if (!level.setBlockAndUpdate(pos, air)) {
            kingdoms.spend(owner, material, 1);
            return false;
        }
        ProfessionActions.play(worker, material == Resource.WOOD ? Action.CHOP : Action.MINE, 20);
        worker.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
        return true;
    }

    private static boolean repairWall(ServerLevel level, SettlementData.Site site, Villager worker, UUID owner,
                                      Kingdoms kingdoms, boolean workStep) {
        if (!KingdomOptions.current().generateCityWalls() || !level.getGameRules().get(GameRules.MOB_GRIEFING)
                || kingdoms.realm(owner).map(realm -> realm.balance(Resource.STONE)).orElse(0) == 0) return false;
        BlockState masonry = masonry(site);
        for (int x : REPAIR_MERLONS) {
            BlockPos gap = site.center.offset(x, 5, 28);
            if (!SettlementService.loaded(level, gap) || !level.getBlockState(gap).isAir()) continue;
            BlockState support = level.getBlockState(gap.below());
            if (!support.equals(masonry) || !SettlementService.clear(level, gap.north(), 2)) continue;
            if (!SettlementService.close(worker, gap, 2)) {
                walk(worker, gap.north());
            } else if (workStep && level.getEntities(null, new AABB(gap)).isEmpty()
                    && SettlementBlockEvents.BEFORE_CHANGE.invoker().allow(level, gap, worker, support)) {
                kingdoms.spend(owner, Resource.STONE, 1);
                if (!level.setBlockAndUpdate(gap, support)) kingdoms.add(owner, Resource.STONE, 1);
                else {
                    ProfessionActions.play(worker, Action.BUILD, 20);
                    worker.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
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

    private static void storeDelivery(ServerLevel level, SettlementData.Site site, Villager worker, UUID owner,
                                      Kingdoms kingdoms, BlockPos station, CityLayout.Plot workshop) {
        BlockPos[] barrels = site.city == null ? new BlockPos[] {site.center.offset(5, 0, 19), site.center.offset(9, 0, 22)}
                : new BlockPos[] {station.offset(-3, 0, -1), station.offset(3, 0, -1)};
        for (BlockPos pos : barrels) {
            if (SettlementService.loaded(level, pos) && SettlementService.close(worker, pos, 4)
                    && level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel
                    && collectDelivery(worker, owner, kingdoms, barrel)) return;
        }
        if (workshop == null) return;
        BlockPos post = workshop.workstation(station.getY());
        if (SettlementService.loaded(level, post) && SettlementService.close(worker, post, 4)
                && level.getBlockEntity(post) instanceof BarrelBlockEntity barrel
                && collectDelivery(worker, owner, kingdoms, barrel)) return;
        if (site.city.houseVersion() < 2) return;
        BlockPos supply = post.offset(-3, 0, -2);
        if (SettlementService.loaded(level, supply) && SettlementService.close(worker, supply, 6)
                && level.getBlockEntity(supply) instanceof ChestBlockEntity chest && chest.getLootTable() == null) {
            collectDelivery(worker, owner, kingdoms, chest);
        }
    }

    private static boolean collectDelivery(Villager worker, UUID owner, Kingdoms kingdoms, Container stock) {
        for (int slot = 0; slot < stock.getContainerSize(); slot++) {
            ItemStack stack = stock.getItem(slot);
            Resource resource = stack.is(ItemTags.LOGS) ? Resource.WOOD : WAREHOUSE_RESOURCES.get(stack.getItem());
            if (resource == null) continue;
            int amount = Math.min(stack.getCount(), 8);
            try {
                kingdoms.add(owner, resource, amount);
            } catch (Kingdoms.Failure full) {
                continue;
            }
            stock.removeItem(slot, amount);
            ProfessionActions.play(worker, Action.WORK, 16);
            worker.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
            return true;
        }
        return false;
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
