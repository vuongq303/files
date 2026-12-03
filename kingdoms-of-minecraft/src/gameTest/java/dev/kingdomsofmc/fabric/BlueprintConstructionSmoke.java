package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Action;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Request;
import dev.kingdomsofmc.fabric.medieval.world.Blueprint;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintCatalog;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintPlan;
import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import dev.kingdomsofmc.fabric.medieval.world.KingdomMine;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

public final class BlueprintConstructionSmoke {
    private static final String RESIDENCE = "house_terrace";
    private static final String WORKSHOP = "fletcher";
    private static final String ARENA = "kingdoms_game_test:royal_castle_arena";
    private static final String DAY = "kingdoms_game_test:overworld_blueprint_working_day";

    @GameTest(structure = ARENA, environment = DAY)
    public void commandStickGoesFromAvailableDesignsThroughPlacementToConfirmedProject(GameTestHelper test) {
        BlockPos origin = test.absolutePos(new BlockPos(26, 12, 33));
        var yard = estate(test, origin, origin.offset(-20, -10, -20), origin.offset(20, 25, 20), false);
        var session = yard.session();
        var ruler = yard.ruler();
        var view = new ManagementService.View(ruler, 100);
        var legacy = new Action("field_mark", "Legacy upkeep", "", "", "", List.of());
        var catalog = BlueprintMenu.section(session, ruler, view, yard.owner(), null, List.of(legacy));
        test.assertValueEqual(catalog.rows().stream().map(row -> row.id()).toList(),
                BlueprintCatalog.definitions().stream().map(definition -> definition.id().toString()).toList(),
                "Opening construction exposes every available blueprint directly");
        test.assertTrue(catalog.actions().stream().noneMatch(action -> action.id().equals(legacy.id())),
                "The main catalog is not mixed with old work controls");
        BlueprintMenu.apply(session, ruler, view, request(view, "blueprint_projects", "", List.of(), false));
        test.assertTrue(BlueprintMenu.section(session, ruler, view, yard.owner(), null, List.of(legacy)).actions().contains(legacy),
                "Secondary project management retains the existing work controls");
        BlueprintMenu.apply(session, ruler, view, request(view, "blueprint_back", "", List.of(), false));
        for (int i = 0; i < 7; i++) {
            var palette = BlueprintMenu.section(session, ruler, view, yard.owner(), null, List.of()).actions().stream()
                    .filter(action -> action.id().equals("blueprint_palette")).findFirst().orElseThrow();
            BlueprintMenu.apply(session, ruler, view,
                    request(view, palette.id(), "", List.of(palette.fields().getFirst().initial()), false));
        }
        var design = BlueprintMenu.section(session, ruler, view, yard.owner(), null, List.of()).rows().stream()
                .filter(row -> row.id().equals(fullId(WORKSHOP))).findFirst().orElseThrow();
        Action inspect = design.actions().getFirst();
        test.assertValueEqual(inspect.fields().getFirst().choices().size(), 1, "Clicking a design has no palette form");
        String province = inspect.fields().getFirst().initial();
        BlueprintMenu.apply(session, ruler, view, request(view, inspect.id(), design.id(), List.of(province), false));
        var details = BlueprintMenu.section(session, ruler, view, yard.owner(), null, List.of());
        test.assertTrue(details.rows().size() == 1 && details.rows().getFirst().details().isEmpty(),
                "The unplaced design shows dimensions and materials without capacity or timing statistics");
        var needs = view.building.plan.required();
        var groupedNeeds = BuildMaterials.totals(needs);
        var materialView = BlueprintMenu.materialSnapshot(session, view, yard.owner());
        test.assertTrue(materialView.materials().size() == groupedNeeds.size()
                        && materialView.materials().stream().allMatch(row -> row.have() == 0),
                "Every material group uses the live empty warehouse");
        Item slabs = BuildMaterials.group(Items.OAK_SLAB);
        int slabNeed = groupedNeeds.getOrDefault(slabs, 0);
        test.assertTrue(slabNeed >= 3, "The workshop requires enough slabs to mix two variants");
        var supplied = new HashMap<>(needs);
        supplied.keySet().removeIf(item -> BuildMaterials.group(item) == slabs);
        supplied.put(Items.BIRCH_SLAB, slabNeed / 2);
        supplied.put(Items.BRICK_SLAB, slabNeed - slabNeed / 2 - 1);
        test.assertTrue(session.warehouse.deposit(yard.owner(), supplied.entrySet().stream().map(entry ->
                new ItemStack(entry.getKey(), entry.getValue()))
                .toList()), "Prepare all but one material unit in the live warehouse");
        test.assertTrue(session.warehouse.deposit(yard.owner(), new ItemStack(Items.NETHERRACK)),
                "An unrelated item remains available in the common warehouse");
        addStock(test, yard, Items.BREAD, 32);
        var worker = builder(test, yard, new BlockPos(33, 12, 35));
        var beforePayment = session.warehouse.blueprintStock(yard.owner());
        var liveMaterials = BlueprintMenu.materialSnapshot(session, view, yard.owner());
        var shortageRow = liveMaterials.materials().stream()
                .filter(row -> row.item().equals(BuiltInRegistries.ITEM.getKey(slabs))).findFirst().orElseThrow();
        test.assertTrue(shortageRow.have() == slabNeed - 1 && shortageRow.need() == slabNeed
                        && liveMaterials.revision() == materialView.revision()
                        && liveMaterials.session().equals(materialView.session()),
                "Both slab variants count toward the same live material group");
        Action pick = details.actions().stream().filter(action -> action.id().equals("blueprint_select")).findFirst().orElseThrow();
        test.assertTrue(pick.fields().isEmpty(), "Site choice does not open a grading form");
        BlueprintMenu.apply(session, ruler, view, request(view, pick.id(), "", List.of(), false));
        test.assertTrue(view.mode == ManagementService.Mode.BLUEPRINT_SITE && view.closedForWorld,
                "Choosing the site brings the player straight into world placement");
        ruler.snapTo(Vec3.atBottomCenterOf(origin.west(8)), -90.0F, 0.0F);
        foundation(test, origin, view.building.blueprint.rotated(Rotation.CLOCKWISE_90).bounds());
        test.assertTrue(BlueprintMenu.pick(session, ruler, view, origin) && view.building.quote.valid(),
                "The compass anchor yields a live server-authorized placement");
        test.assertValueEqual(view.building.rotation, Rotation.CLOCKWISE_90, "The preview entrance faces the player west of the site");
        ruler.snapTo(Vec3.atBottomCenterOf(origin.east(7)), 90.0F, 0.0F);
        test.assertTrue(session.blueprints.projects(yard.owner()).isEmpty(), "Picking a site does not start a project");
        var review = BlueprintMenu.section(session, ruler, view, yard.owner(), null, List.of());
        test.assertTrue(review.rows().size() == 1 && review.rows().getFirst().details().size() == 2
                        && review.actions().stream().noneMatch(action -> action.id().equals("blueprint_turn"))
                        && view.building.rotation == Rotation.CLOCKWISE_90 && view.building.origin.equals(origin),
                "Review keeps the selected facing after movement and presents no manual rotation control");
        Action confirm = review.actions().stream().filter(action -> action.id().equals("blueprint_start")).findFirst().orElseThrow();
        test.assertTrue(!confirm.confirmation().equals(Component.empty()) && confirm.fields().isEmpty(),
                "The final confirmation is the single explicit construction commitment");
        var request = request(view, confirm.id(), "", List.of(), true);
        test.assertTrue(ManagementService.accepted(confirm, request)
                        && !ManagementService.accepted(confirm, request(view, confirm.id(), "", List.of(), false)),
                "The submitted request must explicitly confirm the build");
        try {
            BlueprintMenu.apply(session, ruler, view, request);
            test.fail("An incomplete warehouse payment was accepted");
        } catch (IllegalStateException rejected) {
            test.assertValueEqual(rejected.getMessage(), "kingdomsofmc.blueprint.issue.payment",
                    "A confirmed shortage returns the localized no-payment message");
        }
        test.assertTrue(session.blueprints.projects(yard.owner()).isEmpty()
                        && session.warehouse.blueprintStock(yard.owner()).equals(beforePayment),
                "The failed attempt leaves the warehouse and project list unchanged");
        test.assertTrue(session.warehouse.deposit(yard.owner(), new ItemStack(Items.DARK_OAK_SLAB)),
                "Complete the group payment with a third slab variant");
        BlueprintMenu.apply(session, ruler, view, request);
        var project = session.blueprints.projects(yard.owner()).getFirst();
        supplied.merge(Items.DARK_OAK_SLAB, 1, Integer::sum);
        test.assertTrue(project.origin().equals(origin) && project.blueprint().toString().equals(fullId(WORKSHOP))
                        && project.province().equals(province) && project.rotation() == Rotation.CLOCKWISE_90
                        && project.stock().equals(supplied) && project.completed() == 0
                        && project.builders().equals(List.of(worker.getUUID()))
                        && session.warehouse.blueprintStock(yard.owner()).equals(Map.of(Items.NETHERRACK, 1, Items.BREAD, 32)),
                "Confirmation immediately mobilizes the builder and reserves the contributed material variants once");
        test.succeed();
    }

    private static Request request(ManagementService.View view, String action, String subject, List<String> arguments, boolean confirm) {
        return new Request(view.token, view.revision, 1, action, subject, arguments, confirm);
    }

    @GameTest
    public void blueprintRotatesBasementAndClearance(GameTestHelper test) {
        Blueprint unrotated = requiredPlan(test, RESIDENCE);
        test.assertTrue(unrotated.bounds().minY() < 0, "The house bounds include its cellar");
        test.assertTrue(unrotated.blocks().stream().anyMatch(block -> block.position().getY() < 0),
                "The basement includes actual blocks below the origin");
        for (Rotation rotation : Rotation.values()) {
            Blueprint rotated = unrotated.rotated(rotation);
            test.assertValueEqual(rotated.id(), unrotated.id(), "Rotation preserves the plan identifier");
            test.assertValueEqual(rotated.bounds(), expectedBounds(unrotated.bounds(), rotation),
                    "The entire reserved volume follows " + rotation);
            Map<BlockPos, Blueprint.Block> byPosition = rotated.blocks().stream()
                    .collect(Collectors.toUnmodifiableMap(Blueprint.Block::position, Function.identity()));
            test.assertValueEqual(byPosition.size(), unrotated.blocks().size(), "Rotation keeps the placement count");
            for (Blueprint.Block original : unrotated.blocks()) {
                BlockPos expected = rotate(original.position(), rotation);
                Blueprint.Block actual = byPosition.get(expected);
                test.assertTrue(actual != null && rotated.bounds().isInside(expected),
                        "The rotated block belongs to the full footprint at " + expected);
                test.assertValueEqual(actual.state(), original.state().rotate(rotation),
                        "Vanilla directional properties follow rotation at " + expected);
                test.assertValueEqual(actual.shelfItems(), original.shelfItems(),
                        "Rotation preserves the materials attached to a shelf");
            }
            var expectedClearance = unrotated.clearance().stream().map(position -> rotate(position, rotation))
                    .collect(Collectors.toSet());
            test.assertValueEqual(rotated.clearance().stream().collect(Collectors.toSet()), expectedClearance,
                    "The reserved air follows the basement and the walls");
        }
        test.succeed();
    }

    @GameTest(structure = ARENA, environment = DAY)
    public void siteQuoteAcceptsObstructionsAndPreservesBlocksUntilWorkStarts(GameTestHelper test) {
        Blueprint plan = requiredPlan(test, WORKSHOP);
        BlockPos origin = test.absolutePos(new BlockPos(26, 12, 33));
        foundation(test, origin, plan.bounds());
        Estate yard = estate(test, origin, origin.offset(-16, -12, -18), origin.offset(16, 26, 12), false);
        var construction = yard.session().blueprints;
        var owner = yard.owner();
        var clean = construction.quote(yard.session(), yard.ruler(), owner, fullId(WORKSHOP), "plains",
                origin, Rotation.NONE, false);
        test.assertTrue(clean.valid(), "The clear and supported site can be quoted: " + clean.reasonKey());
        var outsider = test.makeMockServerPlayerInLevel();
        outsider.snapTo(yard.ruler().position());
        test.runBeforeTestEnd(() -> test.getLevel().getServer().getPlayerList().remove(outsider));
        var foreign = construction.quote(yard.session(), outsider, owner, fullId(WORKSHOP), "plains",
                origin, Rotation.NONE, true);
        test.assertTrue(!foreign.valid() && foreign.reasonKey().endsWith(".realm"),
                "Knowledge of the realm and plot cannot debit another realm's warehouse");
        BlockPos target = origin.offset(plan.blocks().stream().filter(block -> block.position().getY() > 0)
                .findFirst().orElseThrow().position());

        var level = test.getLevel();
        level.setBlockAndUpdate(target, Blocks.BARREL.defaultBlockState());
        var barrel = (BarrelBlockEntity) level.getBlockEntity(target);
        test.assertTrue(barrel != null, "The existing barrel has a real block entity");
        barrel.setItem(0, new ItemStack(Items.DIAMOND, 3));
        BlockPos floor = plan.blocks().stream().filter(block -> block.position().getY() == 0).findFirst().orElseThrow().position();
        level.setBlockAndUpdate(origin.offset(floor).below(), Blocks.AIR.defaultBlockState());
        var occupied = construction.quote(yard.session(), yard.ruler(), owner, fullId(WORKSHOP), "plains",
                origin, Rotation.NONE, false);
        test.assertTrue(occupied.valid() && occupied.grading() > 0,
                "The site can include uneven ground and an existing container: " + occupied.reasonKey());
        occupied.required().forEach((item, quantity) -> addStock(test, yard, item, quantity));
        addStock(test, yard, Items.BREAD, 32);
        builder(test, yard, new BlockPos(26, 12, 33 + plan.bounds().maxZ() + 3));
        UUID project = construction.start(yard.session(), yard.ruler(), owner, fullId(WORKSHOP),
                "plains", origin, Rotation.NONE, false);
        test.assertTrue(level.getBlockEntity(target) == barrel && barrel.getItem(0).getCount() == 3
                        && view(construction, owner, project).stock().equals(occupied.required()),
                "Confirmation reserves materials while the existing container waits for a real builder");
        test.succeed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 12_000)
    public void builderCrossesExistingVoidOnATemporaryBridge(GameTestHelper test) {
        Blueprint model = requiredPlan(test, WORKSHOP);
        BlockPos localOrigin = new BlockPos(29, 12, 35);
        BlockPos origin = test.absolutePos(localOrigin);
        var level = test.getLevel();
        for (int x = -8; x <= 8; x++) {
            for (int z = -13; z <= 6; z++) {
                boolean perimeter = Math.abs(x) == 8 || z == -13 || z == 6;
                boolean gap = !perimeter && (z == 0 || z == 1);
                for (int y = -7; y <= 8; y++) {
                    var state = y == -7 || perimeter && y <= 5 || y == -1 && !gap
                            ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
                    level.setBlock(origin.offset(x, y, z), state, Block.UPDATE_CLIENTS);
                }
            }
        }
        var yard = estate(test, origin, origin.offset(-10, -9, -15), origin.offset(10, 12, 8), false);
        var construction = yard.session().blueprints;
        var quote = construction.quote(yard.session(), yard.ruler(), yard.owner(), fullId(WORKSHOP), "plains",
                origin, Rotation.NONE, true);
        test.assertTrue(quote.valid() && quote.grading() == 0,
                "The open chasm is not an obstacle to quote as mined");
        test.assertTrue(!quote.required().containsKey(Items.SCAFFOLDING), "Temporary access is outside the paid plan");
        quote.required().forEach((item, quantity) -> addStock(test, yard, item, quantity));
        addStock(test, yard, Items.BREAD, 64);
        var worker = registerBuilder(test, yard, localOrigin.south(3));
        worker.snapTo(Vec3.atBottomCenterOf(origin.south(3)));
        UUID id = construction.start(yard.session(), yard.ruler(), yard.owner(), fullId(WORKSHOP), "plains",
                origin, Rotation.NONE, true);
        var observed = new HashSet<BlockPos>();
        var crossed = new boolean[1];
        var previous = new Vec3[]{worker.position()};
        var largestStep = new double[1];
        test.onEachTick(() -> {
            var position = worker.position();
            largestStep[0] = Math.max(largestStep[0], position.distanceTo(previous[0]));
            previous[0] = position;
            for (int x = -7; x <= 7; x++) {
                for (int z = 0; z <= 1; z++) {
                    BlockPos deck = origin.offset(x, -1, z);
                    if (BuilderScaffolding.isScaffold(level.getBlockState(deck))) observed.add(deck);
                }
            }
            BlockPos feet = worker.blockPosition();
            crossed[0] |= observed.contains(feet.below()) && BuilderScaffolding.isScaffold(level.getBlockState(feet.below()));
        });
        test.startSequence().thenWaitUntil(() -> {
            test.assertTrue(crossed[0] && observed.size() >= 2,
                    "The worker physically crosses a real temporary bridge, at " + worker.blockPosition()
                            + ", bridge cells " + observed.size());
        }).thenWaitUntil(() -> {
            var job = view(construction, yard.owner(), id);
            test.assertTrue(job.status() == BlueprintConstruction.Status.COMPLETE,
                    "The paid worker crosses the chasm and finishes the workshop: " + job.completed() + "/" + job.total()
                            + " " + job.status() + " " + job.reasonKey() + ", position " + worker.blockPosition());
            test.assertTrue(job.stock().isEmpty(), "The workshop pays its original material bill once");
            test.assertTrue(largestStep[0] < 1.1D && worker.getHealth() == worker.getMaxHealth(),
                    "Crossing uses ordinary motion without a fall or teleport");
            for (int x = -7; x <= 7; x++) {
                for (int z = 0; z <= 1; z++) {
                    for (int y = -6; y <= -1; y++) {
                        test.assertTrue(level.getBlockState(origin.offset(x, y, z)).isAir(),
                                "Completion removes the bridge without filling the natural void");
                    }
                }
            }
            for (var cell : model.blocks()) {
                test.assertTrue(BlueprintConstruction.matches(level.getBlockState(origin.offset(cell.position())), cell.state()),
                        "The bridge never replaces an authored blueprint block at " + cell.position());
            }
        }).thenSucceed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 12_000)
    public void builderClimbsOutOfAPitAndResumesThePaidJobAfterUnload(GameTestHelper test) {
        var pit = paidPit(test);
        var yard = pit.yard();
        var origin = pit.origin();
        var bottom = pit.bottom();
        var worker = pit.trapped();
        var id = pit.project();
        var construction = yard.session().blueprints;
        var level = test.getLevel();
        var current = new Villager[]{worker};
        var ladder = new HashSet<BlockPos>();
        var climbed = new boolean[1];
        var reachedRim = new boolean[1];
        var checkpoint = new CompoundTag[1];
        var committed = new BlueprintConstruction.View[1];
        var savedY = new double[1];
        test.onEachTick(() -> {
            if (current[0].isRemoved()) return;
            var feet = current[0].blockPosition();
            for (int x = -1; x <= 1; x++) {
                for (int z = 0; z <= 2; z++) {
                    for (int y = -6; y < 0; y++) {
                        BlockPos cell = origin.offset(x, y, z);
                        if (level.getBlockState(cell).getBlock() instanceof LadderBlock) ladder.add(cell);
                    }
                }
            }
            climbed[0] |= current[0].onClimbable() && level.getBlockState(feet).getBlock() instanceof LadderBlock
                    && current[0].getY() >= bottom.getY() + 2;
            reachedRim[0] |= current[0].onGround() && current[0].getY() >= origin.getY();
        });
        test.startSequence().thenWaitUntil(() -> test.assertTrue(climbed[0],
                "The assigned builder climbs actual ladder cells before any reload: at " + worker.position()
                        + ", ladder cells " + ladder.size() + ", " + view(construction, yard.owner(), id).reasonKey()))
                .thenExecute(() -> {
                    committed[0] = view(construction, yard.owner(), id);
                    savedY[0] = worker.getY();
                    var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
                    worker.saveWithoutId(output);
                    checkpoint[0] = output.buildResult();
                    worker.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                    test.assertTrue(level.getEntity(worker.getUUID()) == null, "The original actor unloads during the climb");
                }).thenExecuteAfter(40, () -> {
                    try {
                        var persisted = BlueprintConstruction.load(construction.encode());
                        var restored = view(persisted, yard.owner(), id);
                        test.assertValueEqual(restored.builders(), List.of(worker.getUUID()), "The assigned builder survives disk reload");
                        test.assertValueEqual(restored.completed(), committed[0].completed(), "The paid progress survives disk reload");
                        test.assertValueEqual(restored.stock(), committed[0].stock(), "Escrow stays attached to the original project");
                    } catch (IOException failure) {
                        throw new IllegalStateException("Could not round trip the interrupted paid project", failure);
                    }
                    test.assertTrue(ladder.stream().anyMatch(cell -> level.getBlockState(cell).getBlock() instanceof LadderBlock),
                            "Physical ladder cells survive while the worker's entity is unloaded");
                    var reloaded = EntityTypes.VILLAGER.create(level, EntitySpawnReason.LOAD);
                    if (reloaded == null) throw test.assertionException("Could not reload the builder");
                    reloaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), checkpoint[0]));
                    test.assertTrue(level.addFreshEntity(reloaded), "The same saved worker returns without a duplicate");
                    test.assertTrue(reloaded.getUUID().equals(worker.getUUID()) && Math.abs(reloaded.getY() - savedY[0]) < .01D,
                            "The worker resumes from the saved position inside the pit");
                    current[0] = reloaded;
                    test.runBeforeTestEnd(reloaded::discard);
                }).thenWaitUntil(() -> {
                    test.assertTrue(reachedRim[0], "The reloaded builder reaches the permanent rim under its own motion at "
                            + current[0].position());
                }).thenWaitUntil(() -> {
                    var job = view(construction, yard.owner(), id);
                    test.assertTrue(job.status() == BlueprintConstruction.Status.COMPLETE && job.stock().isEmpty(),
                            "The builder finishes the same paid workshop after the rescue: " + job.completed() + "/" + job.total()
                                    + " " + job.status() + " " + job.reasonKey());
                    test.assertTrue(ladder.stream().noneMatch(cell -> level.getBlockState(cell).getBlock() instanceof LadderBlock),
                            "Completion reclaims the temporary ladders");
                    test.assertTrue(current[0].getHealth() == current[0].getMaxHealth()
                                    && level.getBlockState(bottom).isAir(),
                            "Rescue preserves the builder and leaves the pit floor open");
                    for (var cell : pit.design().blocks()) {
                        test.assertTrue(BlueprintConstruction.matches(level.getBlockState(origin.offset(cell.position())), cell.state()),
                                "The rescued builder completes the authored design at " + cell.position());
                    }
                }).thenSucceed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 3_600)
    public void idleBuilderContinuesTheFundedProjectWhileTheOriginalClimbsToSafety(GameTestHelper test) {
        var pit = paidPit(test);
        var yard = pit.yard();
        var construction = yard.session().blueprints;
        var original = pit.trapped();
        var id = pit.project();
        var before = view(construction, yard.owner(), id);
        test.assertValueEqual(before.builders(), List.of(original.getUUID()), "The trapped builder started the funded project");
        var substitute = registerBuilder(test, yard, pit.localOrigin().offset(3, 0, -2));
        substitute.snapTo(Vec3.atBottomCenterOf(pit.origin().offset(3, 0, -2)));
        var authored = pit.design().blocks().stream().map(cell -> pit.origin().offset(cell.position()))
                .collect(Collectors.toSet());
        var handedOff = new boolean[1];
        var climbed = new boolean[1];
        var builtDuringRescue = new boolean[1];
        var lastStock = new HashMap<>(before.stock());
        test.onEachTick(() -> {
            var current = view(construction, yard.owner(), id);
            test.assertTrue(current.builders().size() <= 1, "One NPC at a time can place paid building blocks");
            handedOff[0] |= current.builders().equals(List.of(substitute.getUUID()));
            BlockPos feet = original.blockPosition();
            climbed[0] |= original.onClimbable() && test.getLevel().getBlockState(feet).getBlock() instanceof LadderBlock
                    && original.getY() > pit.bottom().getY() + .5D;
            var originalCue = ProfessionActions.cue(original);
            var substituteCue = ProfessionActions.cue(substitute);
            if (handedOff[0] && original.getY() < pit.origin().getY()) {
                test.assertTrue(originalCue == null || !authored.contains(originalCue.target()),
                        "The first builder works only on the rescue while its paid task is handed off");
                builtDuringRescue[0] |= current.completed() > before.completed() && substituteCue != null
                        && substituteCue.action() == ProfessionActions.Action.BUILD_PLACE
                        && authored.contains(substituteCue.target());
            }
            current.stock().forEach((item, count) -> test.assertTrue(count <= lastStock.getOrDefault(item, 0),
                    "A handoff does not purchase a second material reserve"));
            lastStock.clear();
            lastStock.putAll(current.stock());
        });
        test.startSequence().thenWaitUntil(() -> {
            var job = view(construction, yard.owner(), id);
            test.assertTrue(handedOff[0] && builtDuringRescue[0] && climbed[0],
                    "The idle builder adds real blueprint blocks while the original physically climbs: crew "
                            + job.builders() + ", progress " + job.completed() + ", climbed " + climbed[0]);
            test.assertTrue(original.onGround() && original.getY() >= pit.origin().getY(),
                    "The original builder exits safely while its replacement keeps the project");
        }).thenExecute(() -> {
            test.assertTrue(original.getHealth() == original.getMaxHealth() && substitute.getHealth() == substitute.getMaxHealth(),
                    "Both builders survive the handoff and preserve normal movement");
            construction.action(yard.session(), yard.ruler(), yard.owner(), id, BlueprintConstruction.Action.CANCEL);
        }).thenSucceed();
    }

    private record PaidPit(Estate yard, Blueprint design, BlockPos localOrigin, BlockPos origin, BlockPos bottom,
                           Villager trapped, UUID project) {}

    private static PaidPit paidPit(GameTestHelper test) {
        Blueprint design = requiredPlan(test, WORKSHOP);
        BlockPos localOrigin = new BlockPos(29, 12, 35);
        BlockPos origin = test.absolutePos(localOrigin);
        BlockPos bottom = origin.south().below(6);
        var level = test.getLevel();
        for (int x = -7; x <= 7; x++) {
            for (int z = -12; z <= 6; z++) {
                boolean pit = Math.abs(x) <= 1 && z >= 0 && z <= 2;
                for (int y = -7; y <= 6; y++) {
                    var state = y < 0 && (!pit || y == -7)
                            ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
                    level.setBlock(origin.offset(x, y, z), state, Block.UPDATE_CLIENTS);
                }
            }
        }
        var yard = estate(test, origin, origin.offset(-10, -9, -15), origin.offset(10, 12, 8), false);
        var construction = yard.session().blueprints;
        var quote = construction.quote(yard.session(), yard.ruler(), yard.owner(), fullId(WORKSHOP), "plains",
                origin, Rotation.NONE, true);
        test.assertTrue(quote.valid() && quote.grading() == 0, "The terrain beside the paid plan contains an open pit");
        quote.required().forEach((item, quantity) -> addStock(test, yard, item, quantity));
        addStock(test, yard, Items.BREAD, 64);
        var trapped = registerBuilder(test, yard, localOrigin.south().below(6));
        trapped.snapTo(Vec3.atBottomCenterOf(bottom));
        UUID project = construction.start(yard.session(), yard.ruler(), yard.owner(), fullId(WORKSHOP), "plains",
                origin, Rotation.NONE, true);
        return new PaidPit(yard, design, localOrigin, origin, bottom, trapped, project);
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 560)
    public void nativeBuilderConsumesExactStockAndResumesAfterPause(GameTestHelper test) {
        Rotation rotation = Rotation.CLOCKWISE_90;
        Blueprint model = requiredPlan(test, WORKSHOP).rotated(rotation);
        BlockPos relativeOrigin = new BlockPos(26, 12, 33);
        BlockPos origin = test.absolutePos(relativeOrigin);
        foundation(test, origin, model.bounds());
        Estate yard = estate(test, origin, origin.offset(-17, -7, -18), origin.offset(17, 21, 18), false);
        var construction = yard.session().blueprints;
        var quote = construction.quote(yard.session(), yard.ruler(), yard.owner(), fullId(WORKSHOP), "plains",
                origin, rotation, false);
        test.assertTrue(quote.valid() && !quote.required().isEmpty(),
                "An unfunded clear site receives an exact bill: " + quote.reasonKey());
        quote.required().forEach((item, quantity) -> addStock(test, yard, item, quantity));
        addStock(test, yard, Items.BREAD, 64);
        int x = model.bounds().minX() - 2;
        var first = builder(test, yard, relativeOrigin.offset(x, 0, 0));
        var second = builder(test, yard, relativeOrigin.offset(x, 0, 2));
        UUID project = construction.start(yard.session(), yard.ruler(), yard.owner(), fullId(WORKSHOP),
                "plains", origin, rotation, false);
        var initial = view(construction, yard.owner(), project);
        test.assertTrue(initial.builderLimit() == 1 && initial.builders().size() == 1,
                "The workshop starts with one assigned builder while the other is idle");
        var assigned = initial.builders().getFirst().equals(first.getUUID()) ? first : second;
        var idle = assigned == first ? second : first;
        test.assertValueEqual(initial.stock(), quote.required(),
                "Confirmation reserves the exact material bill in the new project");
        for (Item item : quote.required().keySet()) {
            test.assertValueEqual(yard.session().warehouse.count(yard.owner(), item), 0,
                    "Confirmed materials are withdrawn once before builders start");
        }
        test.assertTrue(!construction.quote(yard.session(), yard.ruler(), yard.owner(), fullId(WORKSHOP),
                "plains", origin, rotation, false).valid(), "The queued footprint prevents a duplicate overlapping project");

        var observedSwing = new boolean[1];
        var idleWorked = new boolean[1];
        var paused = new BlueprintConstruction.View[1];
        var previousProgress = new int[1];
        var exceededWorkerBudget = new boolean[1];
        var player = yard.ruler();
        addItems(test, player, new ItemStack(Items.DIAMOND, 3));
        test.startSequence().thenWaitUntil(() -> {
            var assignedCue = ProfessionActions.cue(assigned);
            var idleCue = ProfessionActions.cue(idle);
            observedSwing[0] |= assignedCue != null && assignedCue.action() == ProfessionActions.Action.BUILD_PLACE;
            idleWorked[0] |= idleCue != null && idleCue.action() == ProfessionActions.Action.BUILD_PLACE;
            var current = view(construction, yard.owner(), project);
            exceededWorkerBudget[0] |= current.completed() - previousProgress[0] > 1;
            previousProgress[0] = current.completed();
            test.assertTrue(current.completed() >= 2 && current.builders().equals(List.of(assigned.getUUID()))
                            && observedSwing[0],
                    "The assigned native builder advances the site and swings a work tool");
        }).thenExecute(() -> {
            var active = view(construction, yard.owner(), project);
            test.assertTrue(!idleWorked[0], "The second nearby builder never places a block on this project");
            verifyReload(test, construction, active, yard.owner());
            verifyEscrowCheckpoint(test, yard, active);
            construction.action(yard.session(), player, yard.owner(), project, BlueprintConstruction.Action.PAUSE);
            paused[0] = view(construction, yard.owner(), project);
            test.assertValueEqual(paused[0].status(), BlueprintConstruction.Status.PAUSED, "Pause is immediately authoritative");
            test.assertTrue(!exceededWorkerBudget[0], "Each loaded builder commits at most one work group in a tick");
            assertLedgerMatchesCommittedCells(test, origin, quote.plan(), quote.required(), paused[0]);
            verifyReload(test, construction, paused[0], yard.owner());
        }).thenExecuteAfter(30, () -> {
            var current = view(construction, yard.owner(), project);
            test.assertValueEqual(current.completed(), paused[0].completed(), "Pausing prevents later placement");
            test.assertValueEqual(current.stock(), paused[0].stock(), "Pausing cannot withdraw materials");
            construction.action(yard.session(), player, yard.owner(), project, BlueprintConstruction.Action.RESUME);
        }).thenWaitUntil(() -> {
            var current = view(construction, yard.owner(), project);
            test.assertTrue(current.completed() > paused[0].completed(), "The same project resumes after pausing");
        }).thenExecute(() -> {
            var previous = view(construction, yard.owner(), project);
            assertLedgerMatchesCommittedCells(test, origin, quote.plan(), quote.required(), previous);
            construction.action(yard.session(), player, yard.owner(), project, BlueprintConstruction.Action.CANCEL);
            var cancelled = view(construction, yard.owner(), project);
            test.assertValueEqual(cancelled.status(), BlueprintConstruction.Status.CANCELLED, "Cancellation stops the project");
            test.assertTrue(!construction.action(yard.session(), player, yard.owner(), project, BlueprintConstruction.Action.REFUND),
                    "A successful cancellation cannot be refunded twice");
            for (var material : quote.required().entrySet()) {
                test.assertValueEqual(yard.session().warehouse.count(yard.owner(), material.getKey()),
                        previous.stock().getOrDefault(material.getKey(), 0), "Refund returns only unconsumed items to their warehouse");
            }
            test.assertValueEqual(player.getInventory().countItem(Items.DIAMOND), 3,
                    "Construction and refunds preserve the player's personal inventory");
            test.assertTrue(view(construction, yard.owner(), project).stock().isEmpty(), "Unused stock is refunded once");
            test.assertTrue(quote.plan().steps().stream().flatMap(step -> step.cells().stream())
                    .anyMatch(cell -> test.getLevel().getBlockState(origin.offset(cell.offset())).is(cell.state().getBlock())),
                    "Cancelling keeps the blocks already built");
        }).thenSucceed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 12_000)
    public void buildersClearObstructionsSalvageContentsAndRepairOnlyDamage(GameTestHelper test) {
        Blueprint model = requiredPlan(test, WORKSHOP);
        var plan = BlueprintPlan.compute(model);
        BlockPos relative = new BlockPos(26, 12, 33);
        BlockPos origin = test.absolutePos(relative);
        foundation(test, origin, model.bounds());
        Estate yard = estate(test, origin, origin.offset(-17, -7, -18), origin.offset(17, 21, 18), false);
        var construction = yard.session().blueprints;
        var chest = plan.steps().stream().filter(step -> step.cells().size() == 1
                && step.cells().getFirst().state().is(Blocks.CHEST)).findFirst().orElseThrow();
        BlockPos container = origin.offset(chest.cells().getFirst().offset());
        var level = test.getLevel();
        level.setBlockAndUpdate(container, Blocks.BARREL.defaultBlockState());
        var diamond = new ItemStack(Items.DIAMOND, 3);
        diamond.set(DataComponents.CUSTOM_NAME, Component.literal("Salvaged diamonds"));
        ((BarrelBlockEntity) level.getBlockEntity(container)).setItem(0, diamond.copy());
        BlockPos sentinel = origin.offset(model.bounds().maxX() + 1, 2, model.bounds().maxZ());
        level.setBlockAndUpdate(sentinel, Blocks.EMERALD_BLOCK.defaultBlockState());
        var floor = plan.steps().stream().filter(step -> step.phase() == BlueprintPlan.Phase.FOUNDATION
                        && step.cells().size() == 1)
                .findFirst().orElseThrow().cells().getFirst();
        var floorPos = origin.offset(floor.offset());
        level.setBlockAndUpdate(floorPos, floor.state());
        var quote = construction.quote(yard.session(), yard.ruler(), yard.owner(), fullId(WORKSHOP), "plains",
                origin, Rotation.NONE, false);
        test.assertTrue(quote.valid() && quote.grading() >= 1, "The real workshop with an obstruction can be confirmed");
        quote.required().forEach((item, quantity) -> addStock(test, yard, item, quantity));
        addStock(test, yard, Items.BREAD, 64);
        int front = model.bounds().maxZ() + 2;
        builder(test, yard, relative.offset(0, 0, front));
        UUID project = construction.start(yard.session(), yard.ruler(), yard.owner(), fullId(WORKSHOP),
                "plains", origin, Rotation.NONE, false);
        BlockPos lateObstruction = plan.steps().stream().filter(step -> step.phase() == BlueprintPlan.Phase.FOUNDATION
                        && step.cells().size() == 1 && !step.cells().getFirst().offset().equals(floor.offset()))
                .findFirst().orElseThrow().cells().getFirst().offset();
        level.setBlockAndUpdate(origin.offset(lateObstruction), Blocks.DIRT.defaultBlockState());
        construction.changePriority(yard.session(), yard.ruler(), yard.owner(), project, 2);
        var warehouse = yard.session().warehouse;
        int freeSlots = RealmWarehouse.SLOTS_PER_PAGE * RealmWarehouse.PAGE_COUNT - 1;
        test.assertTrue(warehouse.deposit(yard.owner(), Collections.nCopies(freeSlots, new ItemStack(Items.NETHERRACK, 64))),
                "Fill the warehouse beyond the single food slot after paying for the build");
        test.startSequence().thenWaitUntil(() -> {
            var current = view(construction, yard.owner(), project);
            test.assertTrue("kingdomsofmc.blueprint.issue.warehouse_full".equals(current.reasonKey()),
                    "Workers report that the obstruction's drops have nowhere to go, actual issue " + current.reasonKey());
        }).thenExecute(() -> {
            var barrel = (BarrelBlockEntity) level.getBlockEntity(container);
            test.assertTrue(barrel != null && barrel.getItem(0).getCount() == 3
                            && warehouse.count(yard.owner(), Items.DIAMOND) == 0,
                    "A full warehouse does not destroy or duplicate the existing container contents");
            test.assertTrue(warehouse.consume(yard.owner(), Map.of(Items.NETHERRACK, 64 * 4)),
                    "Make room for the three distinct recovered stacks");
        }).thenWaitUntil(() -> {
            var current = view(construction, yard.owner(), project);
            test.assertTrue(current.status() == BlueprintConstruction.Status.COMPLETE,
                    "The native builder finishes every workshop group (status " + current.status() + ", progress "
                            + current.completed() + "/" + current.total() + ", issue " + current.reasonKey() + ")");
        }).thenExecute(() -> {
            var finished = view(construction, yard.owner(), project);
            test.assertValueEqual(finished.completed(), finished.total(), "A complete workshop has no missing placements");
            test.assertValueEqual(finished.builderLimit(), 1, "The workshop has one assigned builder");
            test.assertTrue(finished.stock().isEmpty(), "The completed fixture consumed its exact quote");
            test.assertValueEqual(level.getBlockState(floorPos), floor.state(), "A correctly built block stays in place");
            test.assertTrue(level.getBlockState(sentinel).is(Blocks.EMERALD_BLOCK), "The work stays inside the authored footprint");
            test.assertTrue(warehouse.count(yard.owner(), Items.DIAMOND) == 3
                            && ItemStack.isSameItemSameComponents(diamond, warehouse.peekTool(yard.owner(), stack -> stack.is(Items.DIAMOND)))
                            && warehouse.count(yard.owner(), Items.BARREL) == 1
                            && warehouse.count(yard.owner(), Items.DIRT) == 1,
                    "The original barrel, named contents and later obstacle are deposited once");
            assertEmptyChest(test, container);
            level.setBlockAndUpdate(container, Blocks.AIR.defaultBlockState());
            test.assertTrue(construction.action(yard.session(), yard.ruler(), yard.owner(), project,
                    BlueprintConstruction.Action.REPAIR), "A finished project can inspect physical damage");
        }).thenWaitUntil(() -> {
            var repair = view(construction, yard.owner(), project);
            test.assertTrue(repair.status() == BlueprintConstruction.Status.WAITING_MATERIALS
                            && repair.missing().equals(chest.costs()),
                    "Repair quotes only the missing container (requested " + repair.missing() + ")");
        }).thenExecute(() -> deposit(test, yard, project, chest.costs())).thenWaitUntil(() -> {
            var repaired = view(construction, yard.owner(), project);
            test.assertTrue(repaired.status() == BlueprintConstruction.Status.COMPLETE && repaired.stock().isEmpty(),
                    "The repair consumes one replacement and restores the completed status");
            assertEmptyChest(test, container);
        }).thenSucceed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 1_200)
    public void paidMineSkipsCutCellsThatOpenIntoExistingCaveAir(GameTestHelper test) {
        Blueprint model = requiredPlan(test, KingdomMine.ID);
        BlockPos localOrigin = new BlockPos(27, 28, 36);
        BlockPos origin = test.absolutePos(localOrigin);
        var level = test.getLevel();
        for (var block : model.blocks()) {
            level.setBlock(origin.offset(block.position()), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (var air : model.clearance()) {
            level.setBlock(origin.offset(air), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (int x = -3; x <= 3; x++) {
            for (int z = 0; z <= 4; z++) {
                level.setBlock(origin.offset(x, -1, z), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        var existed = new BlockPos(-1, 0, -1);
        var opened = new BlockPos(0, 0, -1);
        var mined = new BlockPos(1, 0, -1);
        var cavity = origin.offset(1, -3, -1);
        level.setBlockAndUpdate(cavity, Blocks.CAVE_AIR.defaultBlockState());
        for (var cut : List.of(existed, opened, mined)) {
            test.assertTrue(model.clearance().contains(cut), "This is an authored mine excavation cell");
            level.setBlockAndUpdate(origin.offset(cut), Blocks.STONE.defaultBlockState());
        }
        var yard = estate(test, origin, origin.offset(-14, -23, -31), origin.offset(14, 8, 12), false);
        var session = yard.session();
        var construction = session.blueprints;
        var solid = construction.quote(session, yard.ruler(), yard.owner(), fullId(KingdomMine.ID), "plains",
                origin, Rotation.NONE, true);
        level.setBlockAndUpdate(origin.offset(existed), Blocks.CAVE_AIR.defaultBlockState());
        var quote = construction.quote(session, yard.ruler(), yard.owner(), fullId(KingdomMine.ID), "plains",
                origin, Rotation.NONE, true);
        test.assertTrue(solid.valid() && quote.valid(), "The same mine can be quoted with either existing stone or an open cave");
        test.assertValueEqual(quote.grading(), solid.grading() - 1, "Pre-existing cave air does not enter the cut ledger");
        test.assertValueEqual(quote.required(), solid.required(), "Cave air does not invent filler material");
        quote.required().forEach((item, quantity) -> addStock(test, yard, item, quantity));
        addStock(test, yard, Items.BREAD, 32);
        var worker = registerBuilder(test, yard, localOrigin.south());
        worker.snapTo(Vec3.atBottomCenterOf(origin.south()));
        UUID id = construction.start(session, yard.ruler(), yard.owner(), fullId(KingdomMine.ID), "plains",
                origin, Rotation.NONE, true);
        level.setBlockAndUpdate(origin.offset(opened), Blocks.CAVE_AIR.defaultBlockState());
        test.startSequence().thenWaitUntil(() -> {
            var current = view(construction, yard.owner(), id);
            test.assertTrue(current.completed() >= quote.grading() && level.getBlockState(origin.offset(mined)).isAir(),
                    "A cut that opens after payment is skipped and a real adjacent cut is completed: " + current.completed());
        }).thenExecute(() -> {
            test.assertValueEqual(session.warehouse.count(yard.owner(), Items.COBBLESTONE), 1,
                    "Only real excavation drops cobblestone");
            test.assertTrue(level.getBlockState(origin.offset(existed)).isAir()
                            && level.getBlockState(origin.offset(opened)).isAir()
                            && level.getBlockState(cavity).isAir(),
                    "The mine leaves the already open cave and unrelated deeper cavity intact");
            construction.action(session, yard.ruler(), yard.owner(), id, BlueprintConstruction.Action.CANCEL);
        }).thenSucceed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 4_000)
    public void minerClimbsFromAnUnexpectedFallAndResumesPaidWork(GameTestHelper test) {
        var level = test.getLevel();
        var model = requiredPlan(test, KingdomMine.ID);
        var relative = new BlockPos(26, 30, 33);
        var origin = test.absolutePos(relative);
        var entrance = origin.offset(KingdomMine.ENTRANCE);
        var drop = entrance.south(2);
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        for (BlockPos cell : model.clearance()) {
            level.setBlock(origin.offset(cell), Blocks.AIR.defaultBlockState(), flags);
        }
        for (var cell : model.blocks()) {
            level.setBlock(origin.offset(cell.position()), cell.state(), flags);
        }
        for (int x = -2; x <= 2; x++) for (int z = 0; z <= 5; z++) {
            for (int y = -5; y < 0; y++) {
                BlockPos cell = entrance.offset(x, y, z);
                boolean shaft = x >= -1 && x <= 0 && z >= 1 && z <= 3 && y > -5 && y < -1;
                if (shaft || z > 0 || level.getBlockState(cell).isAir()) {
                    level.setBlock(cell, shaft ? Blocks.AIR.defaultBlockState() : Blocks.STONE.defaultBlockState(), flags);
                }
            }
            if (z > 0) {
                level.setBlock(entrance.offset(x, 0, z), Blocks.AIR.defaultBlockState(), flags);
                level.setBlock(entrance.offset(x, 1, z), Blocks.AIR.defaultBlockState(), flags);
            }
        }
        var yard = estate(test, origin, origin.offset(-14, -26, -31), origin.offset(14, 8, 12), false);
        var session = yard.session();
        var construction = session.blueprints;
        var builder = registerBuilder(test, yard, relative.offset(2, 1, 4));
        var quote = construction.quote(session, yard.ruler(), yard.owner(), fullId(KingdomMine.ID), "plains",
                origin, Rotation.NONE, true);
        test.assertTrue(quote.valid(), "The prepared mine uses the normal project admission");
        quote.required().forEach((item, count) -> addStock(test, yard, item, count));
        addStock(test, yard, Items.BREAD, 16);
        UUID project = construction.start(session, yard.ruler(), yard.owner(), fullId(KingdomMine.ID), "plains",
                origin, Rotation.NONE, true);
        var cage = new ArrayList<BlockPos>();
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            cage.add(drop.relative(direction));
            cage.add(drop.relative(direction).above());
        }
        var pit = new BoundingBox(entrance.getX() - 1, entrance.getY() - 4, entrance.getZ() + 1,
                entrance.getX(), entrance.getY(), entrance.getZ() + 3);
        var mining = new MiningCareerFixture.Cycle[1];
        var ladders = new HashSet<BlockPos>();
        var previous = new Vec3[1];
        var fallen = new boolean[1];
        var rescuing = new boolean[1];
        var climbed = new boolean[1];
        test.onEachTick(() -> {
            if (previous[0] == null) return;
            Villager miner = mining[0].worker();
            Vec3 current = miner.position();
            test.assertTrue(current.distanceToSqr(previous[0]) < 2.25D,
                    "The living miner falls and climbs under native motion without teleporting");
            previous[0] = current;
            fallen[0] |= current.y < drop.getY() - 3.0D;
            rescuing[0] |= construction.recovering(miner);
            for (BlockPos pos : BlockPos.betweenClosed(pit.minX(), pit.minY(), pit.minZ(), pit.maxX(), pit.maxY(), pit.maxZ())) {
                if (BuilderRescue.isTemporary(level.getBlockState(pos)) && BuilderRescue.isLadder(level.getBlockState(pos))) {
                    ladders.add(pos.immutable());
                }
            }
            climbed[0] |= fallen[0] && current.y > drop.getY() - 2.0D && !miner.onGround()
                    && BuilderRescue.isLadder(level.getBlockState(miner.blockPosition()));
        });
        test.startSequence().thenWaitUntil(() -> test.assertValueEqual(view(construction, yard.owner(), project).status(),
                BlueprintConstruction.Status.COMPLETE, "The admitted ledger recognizes the prepared mine")).thenExecute(() -> {
            var worksite = construction.worksite(level, yard.owner(), builder, Set.of(KingdomMine.ID), Set.of());
            test.assertTrue(worksite != null, "The prepared mine provides an actual worksite");
            mining[0] = MiningCareerFixture.begin(test, session, yard.ruler(), yard.owner(), worksite);
            yard.ruler().snapTo(Vec3.atBottomCenterOf(entrance.offset(2, 0, 4)));
            cage.forEach(pos -> level.setBlock(pos, Blocks.STONE.defaultBlockState(), flags));
        }).thenWaitUntil(() -> test.assertTrue(Wanderers.atActiveCareerSite(mining[0].worker())
                        && mining[0].worker().onGround() && mining[0].worker().blockPosition().equals(drop),
                "The working miner establishes safe footing above the adjacent pit")).thenExecuteAfter(4, () -> {
            previous[0] = mining[0].worker().position();
            for (int x = -1; x <= 0; x++) for (int z = 1; z <= 3; z++) {
                level.setBlock(entrance.offset(x, -1, z), Blocks.AIR.defaultBlockState(), flags);
            }
            cage.forEach(pos -> level.setBlock(pos, Blocks.AIR.defaultBlockState(), flags));
        }).thenWaitUntil(() -> {
            Villager miner = mining[0].worker();
            test.assertTrue(fallen[0] && rescuing[0] && climbed[0] && !ladders.isEmpty(),
                    "The career NPC falls below the route and climbs a physical rescue ladder");
            test.assertTrue(miner.isAlive() && !construction.recovering(miner),
                    "The same worker reaches permanent ground and releases rescue ownership");
            previous[0] = null;
        }).thenWaitUntil(() -> mining[0].assertUnderground(test)).thenWaitUntil(() -> mining[0].assertDeposited(test))
                .thenWaitUntil(() -> test.assertTrue(ladders.stream().noneMatch(pos -> BuilderRescue.isTemporary(level.getBlockState(pos))),
                        "The completed mine reclaims temporary materials after the miner leaves the pit")).thenSucceed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 28_000)
    public void oneWorkerDigsPaidMineAndLeavesATraversableStaircase(GameTestHelper test) {
        Blueprint model = requiredPlan(test, KingdomMine.ID);
        BlockPos localOrigin = new BlockPos(26, 30, 33);
        BlockPos origin = test.absolutePos(localOrigin);
        var level = test.getLevel();
        var extent = model.bounds();
        for (int x = extent.minX() - 3; x <= extent.maxX() + 3; x++) {
            for (int z = extent.minZ() - 2; z <= extent.maxZ() + 5; z++) {
                for (int y = -KingdomMine.DEPTH - 2; y < 0; y++) {
                    level.setBlock(origin.offset(x, y, z), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }
        var yard = estate(test, origin, origin.offset(-14, -23, -31), origin.offset(14, 8, 12), false);
        var session = yard.session();
        var construction = session.blueprints;
        var quote = construction.quote(session, yard.ruler(), yard.owner(), fullId(KingdomMine.ID), "plains",
                origin, Rotation.NONE, true);
        test.assertTrue(quote.valid() && quote.grading() > 100 && quote.required().containsKey(Items.STONE_BRICK_STAIRS),
                "The fixed mine quotes covered excavation and the paid staircase, issue " + quote.reasonKey());
        quote.required().forEach((item, quantity) -> addStock(test, yard, item, quantity));
        var worker = builder(test, yard, localOrigin.offset(-1, 0, 2));
        var beforePayment = session.warehouse.blueprintStock(yard.owner());
        try {
            construction.start(session, yard.ruler(), yard.owner(), fullId(KingdomMine.ID), "plains",
                    origin, Rotation.NONE, true);
            test.fail("A site with no first meal was paid");
        } catch (IllegalStateException rejected) {
            test.assertValueEqual(rejected.getMessage(), "kingdomsofmc.blueprint.issue.food", "The launch gives the actual reason");
        }
        test.assertTrue(construction.projects(yard.owner()).isEmpty()
                        && session.warehouse.blueprintStock(yard.owner()).equals(beforePayment),
                "The failed launch retains all materials and leaves the builder free");
        addStock(test, yard, Items.BREAD, 64);
        UUID id = construction.start(session, yard.ruler(), yard.owner(), fullId(KingdomMine.ID), "plains",
                origin, Rotation.NONE, true);
        construction.changePriority(session, yard.ruler(), yard.owner(), id, 2);
        int firstY = worker.blockPosition().getY();
        boolean[] descended = {false};
        MiningCareerFixture.Cycle[] mining = new MiningCareerFixture.Cycle[1];
        test.startSequence().thenWaitUntil(() -> {
            var current = view(construction, yard.owner(), id);
            descended[0] |= worker.blockPosition().getY() <= firstY - 12;
            test.assertTrue(current.status() == BlueprintConstruction.Status.COMPLETE,
                    "One native builder must finish the paid mine (status " + current.status() + ", progress "
                            + current.completed() + "/" + current.total() + ", issue " + current.reasonKey()
                            + ", worker " + worker.blockPosition() + ")");
        }).thenExecute(() -> {
            test.assertValueEqual(model.bounds().minY(), -KingdomMine.DEPTH, "The built tunnel is exactly 20 blocks deep");
            test.assertTrue(descended[0],
                    "The builder really enters the quarry to finish work below surface reach");
            test.assertTrue(session.warehouse.count(yard.owner(), Items.BREAD) < 64,
                    "Digging and placing blocks spends real common stock food");
            test.assertTrue(session.warehouse.count(yard.owner(), Items.COBBLESTONE) >= quote.grading(),
                    "The excavated stone yields ordinary cobblestone in the warehouse");
            for (Item item : quote.required().keySet()) {
                if (item != Items.COBBLESTONE) {
                    test.assertValueEqual(session.warehouse.count(yard.owner(), item), 0, "Each quoted material is paid once");
                }
            }
            for (int i = 1; i <= KingdomMine.DEPTH; i++) {
                test.assertTrue(level.getBlockState(origin.offset(0, -i, -i)).getBlock() instanceof StairBlock,
                        "The center lane has its paid stair at depth " + i);
            }
            var site = construction.worksite(level, yard.owner(), worker, Set.of(KingdomMine.ID), Set.of());
            test.assertTrue(site != null && construction.worksiteActive(level, site)
                            && site.station().pos().equals(origin.offset(KingdomMine.WORKSTATION)),
                    "Only the completed and physically supported mine supplies the registered underground worksite");
            var route = construction.mineRoute(site);
            test.assertTrue(route.getFirst().equals(site.entrance().pos()) && route.getLast().equals(site.station().pos()),
                    "The route covers the entrance, staircase and workroom");
            for (int i = 0; i + 1 < route.size(); i++) {
                assertMineSegment(test, worker, route.get(i), route.get(i + 1));
                assertMineSegment(test, worker, route.get(i + 1), route.get(i));
            }
        }).thenWaitUntil(() -> {
            BlockPos ore = origin.offset(KingdomMine.sampleOffsets().getFirst());
            test.assertTrue(KingdomMine.isSample(level.getBlockState(ore)), "The completed mine renders real protected samples");
        }).thenExecute(() -> {
            BlockPos iron = origin.offset(KingdomMine.sampleOffsets().get(3));
            test.assertTrue(level.getBlockState(iron).is(Blocks.CHISELED_STONE_BRICKS),
                    "At level one the iron sample remains locked");
            yard.ruler().giveExperiencePoints(100_000);
            while (session.progression.level(yard.owner()) < 6) session.progression.upgrade(yard.ruler(), yard.owner());
        }).thenWaitUntil(() -> {
            BlockPos iron = origin.offset(KingdomMine.sampleOffsets().get(3));
            test.assertValueEqual(level.getBlockState(iron), KingdomMine.display(Blocks.IRON_ORE),
                    "Kingdom level six updates the display to iron");
        }).thenExecute(() -> {
            var site = construction.worksite(level, yard.owner(), worker, Set.of(KingdomMine.ID), Set.of());
            mining[0] = MiningCareerFixture.begin(test, session, yard.ruler(), yard.owner(), site);
        }).thenWaitUntil(() -> mining[0].assertUnderground(test))
                .thenWaitUntil(() -> mining[0].assertDeposited(test))
                .thenWaitUntil(() -> mining[0].assertUnderground(test))
                .thenExecute(() -> mining[0].startNight(test))
                .thenWaitUntil(() -> mining[0].assertAsleep(test)).thenExecute(() -> {
            BlockPos ore = origin.offset(KingdomMine.sampleOffsets().getFirst());
            var state = level.getBlockState(ore);
            yard.ruler().setGameMode(GameType.CREATIVE);
            test.assertTrue(!yard.ruler().gameMode.destroyBlock(ore) && level.getBlockState(ore) == state,
                    "Even creative player block breaking cannot harvest a representative sample");
            test.assertTrue(!new PistonStructureResolver(level, ore.south(), Direction.NORTH, true).resolve(),
                    "A vanilla piston cannot move the display block");
            level.explode(null, ore.getX() + 0.5, ore.getY() + 0.5, ore.getZ() + 0.5, 4,
                    Level.ExplosionInteraction.TNT);
            test.assertValueEqual(level.getBlockState(ore), state, "The display block survives a real TNT explosion");
            BlockPos natural = origin.east(8).above();
            level.setBlock(natural, Blocks.DIAMOND_ORE.defaultBlockState(), Block.UPDATE_CLIENTS);
            test.assertTrue(yard.ruler().gameMode.destroyBlock(natural) && level.getBlockState(natural).isAir(),
                    "The mine protection leaves ordinary Minecraft ore harvest rules unchanged");
        }).thenSucceed();
    }

    private static void assertMineSegment(GameTestHelper test, Villager actor, BlockPos from, BlockPos to) {
        actor.getNavigation().stop();
        actor.snapTo(Vec3.atBottomCenterOf(from));
        actor.setOnGround(true);
        var path = actor.getNavigation().createPath(to, 1);
        test.assertTrue(path != null && path.canReach(),
                "Native villager navigation reaches mine segment " + from + " → " + to + " (path end "
                        + (path == null ? null : path.getEndNode()) + ")");
    }

    private static void assertEmptyChest(GameTestHelper test, BlockPos pos) {
        test.assertTrue(test.getLevel().getBlockEntity(pos) instanceof RandomizableContainer chest
                        && chest.getLootTable() == null && chest.isEmpty(),
                "Player construction creates real storage with zero contents or generated loot");
    }

    private static void deposit(GameTestHelper test, Estate estate, UUID project, Map<Item, Integer> stock) {
        var player = estate.ruler();
        for (var entry : stock.entrySet()) {
            var item = entry.getKey();
            int remaining = entry.getValue();
            while (remaining > 0) {
                int stackSize = Math.min(remaining, new ItemStack(item).getMaxStackSize());
                addItems(test, player, new ItemStack(item, stackSize));
                remaining -= stackSize;
                if (player.getInventory().getFreeSlot() < 0) {
                    estate.session().blueprints.action(estate.session(), player, estate.owner(), project, BlueprintConstruction.Action.DEPOSIT);
                }
            }
        }
        estate.session().blueprints.action(estate.session(), player, estate.owner(), project, BlueprintConstruction.Action.DEPOSIT);
        for (Item item : stock.keySet()) {
            test.assertValueEqual(player.getInventory().countItem(item), 0, "The deposit withdraws the exact real items");
        }
        test.assertValueEqual(view(estate.session().blueprints, estate.owner(), project).stock(), stock,
                "All withdrawn items are credited exactly once");
        if (estate.session().warehouse.count(estate.owner(), Items.BREAD) == 0) addStock(test, estate, Items.BREAD, 64);
    }

    private static void addStock(GameTestHelper test, Estate estate, Item item, int count) {
        int stackLimit = new ItemStack(item).getMaxStackSize();
        for (int remaining = count; remaining > 0; remaining -= stackLimit) {
            test.assertTrue(estate.session().warehouse.deposit(estate.owner(),
                    new ItemStack(item, Math.min(remaining, stackLimit))), "The exact declared stack fits in the warehouse");
        }
    }

    private static void addItems(GameTestHelper test, ServerPlayer player, ItemStack stack) {
        test.assertTrue(player.getInventory().add(stack) && stack.isEmpty(), "The fixture must fit the test inventory stack");
    }

    private static BlueprintConstruction.View view(BlueprintConstruction construction, UUID owner, UUID project) {
        return construction.projects(owner).stream().filter(candidate -> candidate.id().equals(project)).findFirst().orElseThrow();
    }

    private static void assertLedgerMatchesCommittedCells(GameTestHelper test, BlockPos origin, BlueprintPlan.Plan plan,
                                                          Map<Item, Integer> deposited, BlueprintConstruction.View progress) {
        var spent = new HashMap<Item, Integer>();
        int committed = 0;
        for (var step : plan.steps()) {
            if (step.cells().stream().allMatch(cell ->
                    test.getLevel().getBlockState(origin.offset(cell.offset())).is(cell.state().getBlock()))) {
                committed++;
                step.costs().forEach((item, quantity) -> spent.merge(item, quantity, Integer::sum));
            }
        }
        test.assertValueEqual(committed, progress.completed(), "Progress counts the native groups actually built");
        test.assertTrue(!spent.isEmpty(), "Real committed groups consume blueprint material");
        var remainingGroups = BuildMaterials.totals(progress.stock());
        var spentGroups = BuildMaterials.totals(spent);
        for (var entry : BuildMaterials.totals(deposited).entrySet()) {
            test.assertValueEqual(remainingGroups.getOrDefault(entry.getKey(), 0),
                    entry.getValue() - spentGroups.getOrDefault(entry.getKey(), 0), "Every placed group is billed exactly once");
        }
    }

    private static void verifyReload(GameTestHelper test, BlueprintConstruction construction,
                                     BlueprintConstruction.View expected, UUID owner) {
        Path path = null;
        try {
            path = Files.createTempFile("kingdoms-blueprints-gametest", ".dat");
            construction.snapshot().save(path);
            var loaded = view(BlueprintConstruction.load(path), owner, expected.id());
            test.assertValueEqual(loaded.site(), expected.site(), "Reload retains the native site and dimension");
            test.assertValueEqual(loaded.rotation(), expected.rotation(), "Reload retains blueprint rotation");
            test.assertValueEqual(loaded.completed(), expected.completed(), "Reload retains exact progress");
            test.assertValueEqual(loaded.builders(), expected.builders(), "Reload retains the assigned worker UUIDs");
            test.assertValueEqual(loaded.stock(), expected.stock(), "Reload retains unused material stock");
            test.assertValueEqual(loaded.status(), expected.status(), "Reload retains the saved project status");
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to round-trip the native blueprint save", failure);
        } finally {
            if (path != null) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException failure) {
                    throw new IllegalStateException("Unable to remove the temporary blueprint save", failure);
                }
            }
        }
    }

    private static void verifyEscrowCheckpoint(GameTestHelper test, Estate yard, BlueprintConstruction.View expected) {
        var codec = RealmWarehouse.TYPE.codec();
        var ops = test.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var warehouse = yard.session().warehouse;
        var saved = codec.encodeStart(ops, warehouse).getOrThrow();
        var restored = codec.parse(ops, saved).getOrThrow();
        try {
            var jobs = restored.loadConstruction(Path.of("unused-blueprint-migration-file.dat"));
            var actual = view(jobs, yard.owner(), expected.id());
            test.assertValueEqual(actual.stock(), expected.stock(), "The same stock checkpoint retains unused escrow");
            test.assertValueEqual(actual.completed(), expected.completed(), "The same stock checkpoint retains work progress");
            test.assertValueEqual(restored.blueprintStock(yard.owner()), warehouse.blueprintStock(yard.owner()),
                    "Paid materials are not recreated in general warehouse inventory after reload");
        } catch (IOException error) {
            throw new IllegalStateException("Unable to read the shared warehouse checkpoint", error);
        }
    }

    private static Villager builder(GameTestHelper test, Estate yard, BlockPos relative) {
        var villager = registerBuilder(test, yard, relative);
        var level = test.getLevel();
        BlockPos head = test.absolutePos(relative.offset(0, 0, 5));
        BlockPos foot = head.south();
        var bed = Blocks.BED.white().defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        for (var support : List.of(head.below(), foot.below(), head.west().below(), head.east().below(), head.north().below())) {
            level.setBlock(support, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        level.setBlock(foot, bed.setValue(BedBlock.PART, BedPart.FOOT), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        level.setBlock(head, bed.setValue(BedBlock.PART, BedPart.HEAD), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        var previous = yard.ruler().position();
        yard.ruler().snapTo(Vec3.atBottomCenterOf(head.east()));
        yard.session().settlements.designateHome(yard.ruler(), villager, head);
        yard.ruler().snapTo(previous);
        return villager;
    }

    private static Villager registerBuilder(GameTestHelper test, Estate yard, BlockPos relative) {
        var villager = test.spawn(EntityTypes.VILLAGER, relative);
        villager.setAge(0);
        yard.session().kingdoms.recruit(yard.owner(), villager.getUUID());
        yard.session().roster.register(villager.getUUID(), null, true);
        yard.session().roster.assign(villager.getUUID(), Role.BUILDER);
        yard.session().territories.appoint(yard.owner(), yard.owner(), villager.getUUID(), Rank.COPPER);
        yard.session().loadBadge(villager);
        test.runBeforeTestEnd(villager::discard);
        return villager;
    }

    @GameTest(structure = ARENA, environment = DAY)
    public void basementMayExtendBelowTheTerritory(GameTestHelper test) {
        Blueprint plan = requiredPlan(test, RESIDENCE).rotated(Rotation.CLOCKWISE_180);
        BlockPos origin = test.absolutePos(new BlockPos(26, 12, 33));
        var level = test.getLevel();
        var designCells = new HashSet<>(plan.clearance());
        plan.blocks().forEach(cell -> designCells.add(cell.position()));
        for (var cell : plan.blocks()) {
            var local = cell.position();
            if (local.getY() <= 0 && !designCells.contains(local.below())
                    && cell.state().isCollisionShapeFullBlock(level, origin.offset(local))) {
                level.setBlockAndUpdate(origin.offset(local).below(), Blocks.STONE.defaultBlockState());
            }
        }
        Estate yard = estate(test, origin, origin.offset(-19, 0, -19), origin.offset(0, 26, 22), true);
        var copper = test.makeMockServerPlayerInLevel();
        copper.snapTo(yard.ruler().position());
        test.runBeforeTestEnd(() -> test.getLevel().getServer().getPlayerList().remove(copper));
        yard.session().territories.appoint(yard.owner(), yard.owner(), copper.getUUID(), Rank.COPPER);
        test.assertTrue(!yard.session().territories.mayRealm(copper.getUUID(), yard.owner(), Permission.BUILD),
                "The Copper member has no inherited or assigned BUILD capability");
        var quote = yard.session().blueprints.quote(yard.session(), copper, yard.owner(),
                fullId(RESIDENCE), "plains", origin, Rotation.CLOCKWISE_180, true);
        test.assertTrue(quote.valid(), "The cellar can extend below a vertical claim: " + quote.reasonKey());
        quote.required().forEach((item, quantity) -> addStock(test, yard, item, quantity));
        addStock(test, yard, Items.BREAD, 32);
        builder(test, yard, new BlockPos(11, 12, 42));
        UUID project = yard.session().blueprints.start(yard.session(), copper, yard.owner(),
                fullId(RESIDENCE), "plains", origin, Rotation.CLOCKWISE_180, true);
        test.assertValueEqual(view(yard.session().blueprints, yard.owner(), project).stock(), quote.required(),
                "Construction outside a claim reserves the same exact material bill");
        test.succeed();
    }

    @GameTest(structure = ARENA)
    public void previewDoesNotLoadDistantProjectChunks(GameTestHelper test) {
        var level = test.getLevel();
        var chunks = level.getChunkSource();
        BlockPos start = test.absolutePos(new BlockPos(19, 12, 19));
        int distantStart = (start.getX() >> 4) + 128;
        int chunkX = distantStart;
        int chunkZ = start.getZ() >> 4;
        while (chunkX < distantStart + 64 && chunks.hasChunk(chunkX, chunkZ)) chunkX++;
        test.assertTrue(!chunks.hasChunk(chunkX, chunkZ), "The test target chunk is absent before preview");
        BlockPos origin = new BlockPos((chunkX << 4) + 5, start.getY(), start.getZ());
        Estate yard = estate(test, origin, origin.offset(-14, -7, -15), origin.offset(14, 16, 14), false);
        var quote = yard.session().blueprints.quote(yard.session(), yard.ruler(), yard.owner(),
                fullId(WORKSHOP), "plains", origin, Rotation.NONE, false);
        test.assertTrue(!quote.valid() && quote.reasonKey().endsWith(".unloaded"),
                "The quote rejects a site before loading its chunks: " + quote.reasonKey());
        test.assertTrue(!chunks.hasChunk(chunkX, chunkZ), "The rejected preview does not load the target chunk");
        test.succeed();
    }

    private static Blueprint requiredPlan(GameTestHelper test, String path) {
        Blueprint blueprint = BlueprintCatalog.get(Identifier.parse(fullId(path)), "plains");
        if (blueprint == null) throw test.assertionException("Missing catalog plan " + path);
        return blueprint;
    }

    private static String fullId(String path) {
        return "kingdomsofmc:" + path;
    }

    private static void foundation(GameTestHelper test, BlockPos origin, BoundingBox footprint) {
        var level = test.getLevel();
        int y = origin.getY() + footprint.minY() - 1;
        for (int x = footprint.minX() - 4; x <= footprint.maxX() + 4; x++) {
            for (int z = footprint.minZ() - 4; z <= footprint.maxZ() + 4; z++) {
                level.setBlockAndUpdate(new BlockPos(origin.getX() + x, y, origin.getZ() + z), Blocks.STONE.defaultBlockState());
            }
        }
    }

    private record Estate(Session session, ServerPlayer ruler, UUID owner) { }

    private static Estate estate(GameTestHelper test, BlockPos origin, BlockPos cornerA,
                                 BlockPos cornerB, boolean limitHeight) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var ruler = test.makeMockServerPlayerInLevel();
        var owner = ruler.getUUID();
        ruler.snapTo(Vec3.atBottomCenterOf(origin.south(5)));
        session.territories.found(level, owner, "Plan" + owner.toString().substring(0, 7), "Blueprint Test Yard",
                TerritoryBounds.between(level.dimension().identifier(), cornerA, cornerB, limitHeight), RealmStyle.DEFAULT);
        test.runBeforeTestEnd(() -> {
            session.territories.removeRealm(owner);
            session.kingdoms.disband(owner);
            level.getServer().getPlayerList().remove(ruler);
        });
        return new Estate(session, ruler, owner);
    }

    private static BoundingBox expectedBounds(BoundingBox original, Rotation rotation) {
        BlockPos first = rotate(new BlockPos(original.minX(), original.minY(), original.minZ()), rotation);
        BlockPos second = rotate(new BlockPos(original.maxX(), original.maxY(), original.maxZ()), rotation);
        return BoundingBox.fromCorners(first, second);
    }

    private static BlockPos rotate(BlockPos position, Rotation rotation) {
        int x = position.getX();
        int y = position.getY();
        int z = position.getZ();
        return switch (rotation) {
            case NONE -> position;
            case CLOCKWISE_90 -> new BlockPos(-z, y, x);
            case CLOCKWISE_180 -> new BlockPos(-x, y, -z);
            case COUNTERCLOCKWISE_90 -> new BlockPos(z, y, -x);
        };
    }
}
