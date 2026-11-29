package dev.kingdomsofmc.fabric.medieval.settlement;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.SettlementBlockEvents;
import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout.District;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.fabric.wanderer.Wanderers.PastJob;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** Work schedules are sampled only for active, loaded settlements. */
final class SettlementWork {
    private static final int[] REPAIR_MERLONS = {-12, -10, 10, 12};
    private static final Map<Item, Resource> WAREHOUSE_RESOURCES = Map.of(
            Items.WHEAT, Resource.FOOD, Items.IRON_INGOT, Resource.IRON, Items.GOLD_INGOT, Resource.GOLD,
            Items.COBBLESTONE, Resource.STONE, Items.EMERALD, Resource.TREASURY);

    private SettlementWork() { }

    static void tick(ServerLevel level, SettlementData.Site site, UUID owner, Kingdoms kingdoms,
                     NpcRoster roster, long now) {
        if (site.adopted) return;
        boolean daytime = Math.floorMod(level.getDefaultClockTime(), 24_000L) < 12_000;
        boolean workStep = Math.floorMod(now + site.center.getX() * 20L, 200) == 0;
        if (workStep && site.formation.isPresent()) restoreWorkshops(level, site, owner, kingdoms);
        var units = List.copyOf(site.units.values());
        int sample = site.city == null ? units.size() : Math.min(24, units.size());
        for (int index = 0; index < sample; index++) {
            var unit = units.get(Math.floorMod(site.workCursor + index, units.size()));
            Duty duty = unit.duty();
            if (unit.dead() || duty == Duty.GOLEM || duty == Duty.DISCHARGED || duty.military()
                    || !(level.getEntity(unit.id()) instanceof Villager villager) || !villager.isAlive()
                    || villager.isBaby() || villager.isSleeping() || villager.getBrain().isActive(Activity.PANIC)
                    || (site.city == null ? !SettlementService.close(villager, site.center, 48) : !nearCityWorker(level, villager))
                    || kingdoms.citizenRealm(unit.id()).map(Kingdoms.Realm::owner).filter(owner::equals).isEmpty()
                    || roster.find(unit.id()).map(profile -> profile.role().military()).orElse(false)) continue;
            var workshop = site.formation.isPresent() ? CityPopulation.occupation(site.city, duty) : null;
            BlockPos station = site.city != null ? cityStation(level, site, villager, duty, daytime)
                    : !daytime && duty != Duty.KING ? site.center.offset(-16, 0, 14) : SettlementService.station(site, duty);
            if (!SettlementService.loaded(level, station)) continue;
            if (daytime && duty == Duty.FARMER) {
                farm(level, villager, station, owner, kingdoms, roster);
                continue;
            }
            if (site.city == null && daytime && duty == Duty.BUILDER && repairWall(level, site, villager, owner, kingdoms, workStep)) {
                continue;
            }
            if (!SettlementService.close(villager, station, 3)) {
                walk(villager, station);
            } else if (daytime && workStep && KingdomOptions.current().generateProfessionBuildings()) {
                switch (duty) {
                    case HUNTER, RANCHER, COOK, STOREKEEPER, HEALER -> {
                        if (workshop != null) {
                            BlockPos work = CityPopulation.surface(level, workshop.workstation(site.center.getY())).below();
                            if (SettlementService.loaded(level, work) && SettlementService.close(villager, work, 4)) {
                                Wanderers.performSettlementWork(level, villager, PastJob.valueOf(duty.name()), work,
                                        owner, kingdoms, pos -> site.city.contains(pos.getX(), pos.getZ(), 0));
                            }
                        }
                    }
                    case MERCHANT -> trade(owner, kingdoms);
                    case MINER -> {
                        BlockPos start = site.city == null ? site.center.offset(14, 0, -12) : station.offset(3, 0, -1);
                        gather(level, villager, start, site.city == null ? start.south(2) : start, owner, kingdoms, false);
                    }
                    case CARPENTER -> {
                        BlockPos start = site.city == null ? site.center.offset(-16, 0, -13) : station.offset(-3, 0, -1);
                        gather(level, villager, start, site.city == null ? start.offset(0, 1, 2) : start, owner, kingdoms, true);
                    }
                    case PORTER -> storeDelivery(level, site, villager, owner, kingdoms, station);
                    default -> { }
                }
            }
        }
        if (site.city != null && !units.isEmpty()) site.workCursor = (site.workCursor + sample) % units.size();
    }

    private static void restoreWorkshops(ServerLevel level, SettlementData.Site site, UUID owner, Kingdoms kingdoms) {
        for (var unit : site.units.values()) {
            Duty duty = unit.duty();
            if (unit.dead() || profession(duty, true).equals(VillagerProfession.NONE)
                    || !(level.getEntity(unit.id()) instanceof Villager villager) || !villager.isAlive()
                    || villager.isBaby() || villager.getVillagerXp() != 0
                    || kingdoms.citizenRealm(unit.id()).map(Kingdoms.Realm::owner).filter(owner::equals).isEmpty()) continue;
            var plot = CityPopulation.occupation(site.city, duty);
            if (plot != null) bindWorkshop(level, site, villager, duty, plot);
        }
    }

    private static boolean nearCityWorker(ServerLevel level, Villager villager) {
        return level.players().stream().anyMatch(player -> player.isAlive() && !player.isSpectator()
                && villager.distanceToSqr(player) < 64 * 64);
    }

    private static BlockPos cityStation(ServerLevel level, SettlementData.Site site, Villager villager, Duty duty, boolean day) {
        BlockPos position = villager.blockPosition();
        if (duty == Duty.KING) return site.city.throne();
        if (day && site.formation.isPresent()) {
            var plot = CityPopulation.occupation(site.city, duty);
            if (plot != null) return CityPopulation.surface(level, plot.entrance(site.center.getY()));
        }
        if (day && duty == Duty.SMITH) return CityPopulation.surface(level, CityPopulation.forge(site.city, position));
        District district = !day ? District.RESIDENTIAL : switch (duty) {
            case FARMER -> District.FARM;
            case MERCHANT -> District.MARKET;
            case PORTER -> District.WAREHOUSE;
            case BUILDER, MINER, CARPENTER -> District.CRAFT;
            default -> District.RESIDENTIAL;
        };
        return CityPopulation.surface(level, CityPopulation.closest(site.city, district, position));
    }

    static void profession(Villager villager, SettlementData.Site site, Duty duty, boolean generated) {
        var level = (ServerLevel) villager.level();
        if (generated) villager.setVillagerData(villager.getVillagerData().withType(level.registryAccess(), type(site.province)));
        if (generated) {
            villager.setVillagerData(villager.getVillagerData().withProfession(level.registryAccess(), profession(duty, site.formation.isPresent())));
            if (site.formation.isPresent()) {
                var plot = CityPopulation.occupation(site.city, duty);
                if (plot != null) bindWorkshop(level, site, villager, duty, plot);
            }
        }
        if (!generated || villager.isBaby() || duty.military() || duty == Duty.KING) return;
        ItemStack held = switch (duty) {
            case FARMER -> new ItemStack(Items.WOODEN_HOE);
            case SMITH, MINER -> new ItemStack(Items.IRON_PICKAXE);
            case CARPENTER -> new ItemStack(Items.IRON_AXE);
            case BUILDER -> new ItemStack(Items.WOODEN_SHOVEL);
            default -> ItemStack.EMPTY;
        };
        if (!held.isEmpty()) {
            villager.setItemSlot(EquipmentSlot.MAINHAND, held);
            villager.setDropChance(EquipmentSlot.MAINHAND, 0.0F);
        }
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
                             NpcRoster roster) {
        if (!level.getGameRules().get(GameRules.MOB_GRIEFING)) return;
        BlockPos crop = matureCrop(level, station, worker);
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
        worker.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
        var profile = roster.find(worker.getUUID()).orElse(null);
        if (profile != null && profile.stage() == NpcRoster.Stage.ADULT) roster.addExperience(worker.getUUID(), 1);
    }

    private static BlockPos matureCrop(ServerLevel level, BlockPos station, Villager worker) {
        BlockPos nearest = null;
        double distance = Double.POSITIVE_INFINITY;
        for (BlockPos pos : BlockPos.betweenClosed(station.offset(-5, -1, -5), station.offset(5, 1, 5))) {
            if (!SettlementService.loaded(level, pos)) continue;
            var state = level.getBlockState(pos);
            if (!state.is(Blocks.WHEAT) || !(state.getBlock() instanceof CropBlock wheat) || !wheat.isMaxAge(state)
                    || !level.getBlockState(pos.below()).is(Blocks.FARMLAND)) continue;
            double current = pos.distSqr(worker.blockPosition());
            if (current < distance) {
                distance = current;
                nearest = pos.immutable();
            }
        }
        return nearest;
    }

    private static void trade(UUID owner, Kingdoms kingdoms) {
        var realm = kingdoms.realm(owner).orElse(null);
        if (realm == null || realm.balance(Resource.FOOD) < 30
                || realm.balance(Resource.TREASURY) > Kingdoms.MAX_RESOURCE - 2) return;
        kingdoms.spend(owner, Resource.FOOD, 4);
        kingdoms.add(owner, Resource.TREASURY, 2);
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
                else worker.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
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
                                      Kingdoms kingdoms, BlockPos station) {
        BlockPos[] barrels = site.city == null ? new BlockPos[] {site.center.offset(5, 0, 19), site.center.offset(9, 0, 22)}
                : new BlockPos[] {station.offset(-3, 0, -1), station.offset(3, 0, -1)};
        for (BlockPos pos : barrels) {
            if (!SettlementService.loaded(level, pos) || !SettlementService.close(worker, pos, 4)
                    || !(level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)) continue;
            for (int slot = 0; slot < barrel.getContainerSize(); slot++) {
                ItemStack stack = barrel.getItem(slot);
                Resource resource = stack.is(ItemTags.LOGS) ? Resource.WOOD : WAREHOUSE_RESOURCES.get(stack.getItem());
                if (resource == null) continue;
                int amount = Math.min(stack.getCount(), 8);
                try {
                    kingdoms.add(owner, resource, amount);
                } catch (Kingdoms.Failure full) {
                    continue;
                }
                barrel.removeItem(slot, amount);
                worker.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
                return;
            }
        }
    }

    private static void walk(Villager villager, BlockPos station) {
        var brain = villager.getBrain();
        var target = brain.getMemory(MemoryModuleType.WALK_TARGET);
        if (target.isPresent() && target.orElseThrow().getTarget().currentBlockPosition().equals(station)) return;
        brain.setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(station, 0.55F, 1));
    }
}
