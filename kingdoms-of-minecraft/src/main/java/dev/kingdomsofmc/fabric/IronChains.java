package dev.kingdomsofmc.fabric;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Territory;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.pathfinder.Path;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** One consumed chain is held by each villager attachment until that link is released. */
public final class IronChains {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("kingdomsofmc", "iron_chain");
    private static final ResourceKey<Item> ITEM_KEY = ResourceKey.create(Registries.ITEM, ID);
    public static final Item ITEM = Registry.register(BuiltInRegistries.ITEM, ITEM_KEY,
            new Item(new Item.Properties().setId(ITEM_KEY)));

    private static final Codec<ItemStack> PAYMENT = ItemStack.CODEC.validate(stack -> stack.is(ITEM) && stack.getCount() == 1
            ? DataResult.success(stack) : DataResult.error(() -> "An Iron Chain link can retain one Iron Chain item"));
    private record Binding(UUID holder, Optional<ItemStack> payment) {
        private static final Codec<Binding> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("holder").forGetter(Binding::holder),
                PAYMENT.optionalFieldOf("payment").forGetter(Binding::payment)
        ).apply(instance, Binding::new));
    }

    private static final AttachmentType<Binding> LINK = AttachmentRegistry.createPersistent(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "iron_chain_link"), Binding.CODEC);
    private static final AttachmentType<Integer> ANCHOR = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "iron_chain_anchor"),
            builder -> builder.syncWith(ByteBufCodecs.VAR_INT, AttachmentSyncPredicate.all()));
    private static final ScopedValue<Mob> NAVIGATION_OWNER = ScopedValue.newInstance();
    private static final Map<MinecraftServer, Followers> LOADED = new ConcurrentHashMap<>();
    private static final double STOP_DISTANCE_SQUARED = 2.5D * 2.5D;
    private static final int MAX_UPDATES_PER_TICK = 24;

    private static final class Followers {
        final Map<UUID, Follow> loaded = new LinkedHashMap<>();
        final PriorityQueue<Follow> pending = new PriorityQueue<>(
                Comparator.comparingLong((Follow follower) -> follower.nextUpdate)
                        .thenComparing(follower -> follower.villager.getUUID()));
    }

    private static final class Follow {
        final Villager villager;
        final int phase;
        BlockPos goal;
        long nextUpdate;

        Follow(Villager villager, long now) {
            this.villager = villager;
            phase = Math.floorMod(villager.getUUID().hashCode(), 6);
            nextUpdate = now + phase;
        }
    }

    private IronChains() {}

    public static void initialize() {
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (player.isSpectator()) return InteractionResult.PASS;
            if (player instanceof ServerPlayer serverPlayer) return interact(serverPlayer, hand, entity);
            var stack = player.getItemInHand(hand);
            boolean sendsChainUse = stack.is(ITEM) && entity instanceof LivingEntity;
            boolean sendsRelease = player.isShiftKeyDown() && stack.isEmpty() && holderEntityId(entity) == player.getId();
            boolean sendsLeadUse = stack.is(Items.LEAD) && holderEntityId(entity) >= 0;
            return sendsChainUse || sendsRelease || sendsLeadUse ? InteractionResult.SUCCESS : InteractionResult.PASS;
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            for (var level : server.getAllLevels()) {
                for (var entity : level.getAllEntities()) track(entity, level);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(LOADED::remove);
        ServerEntityEvents.ENTITY_LOAD.register(IronChains::track);
        ServerEntityEvents.ENTITY_UNLOAD.register(IronChains::untrack);
        ServerTickEvents.END_SERVER_TICK.register(IronChains::tick);
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damage) -> {
            if (!(entity instanceof Villager villager) || !(entity.level() instanceof ServerLevel level)) return;
            Binding link = clear(villager, level);
            if (link != null && level.getGameRules().get(GameRules.MOB_DROPS)) {
                link.payment().ifPresent(stack -> entity.spawnAtLocation(level, stack));
            }
        });
    }

    /** Server-side systems yield movement while a persistent link exists, even without an online holder. */
    public static boolean isLinked(Entity entity) {
        return entity instanceof Villager && ((AttachmentTarget) entity).hasAttached(LINK);
    }

    /** Runtime ID for the rendering endpoint, or -1 while the holder is unavailable in this dimension. */
    public static int holderEntityId(Entity entity) {
        return entity instanceof Villager ? ((AttachmentTarget) entity).getAttachedOrElse(ANCHOR, -1) : -1;
    }

    public static boolean permitsNavigation(Mob actor) {
        return !isLinked(actor) || NAVIGATION_OWNER.isBound() && NAVIGATION_OWNER.get() == actor;
    }

    /** Preserves the vanilla navigator's own recomputation and collision-based progress checks. */
    public static void navigationTick(Mob actor, Runnable task) {
        ScopedValue.where(NAVIGATION_OWNER, actor).run(task);
    }

    static InteractionResult interact(ServerPlayer player, InteractionHand hand, Entity target) {
        if (player.isSpectator()) return InteractionResult.PASS;
        var held = player.getItemInHand(hand);
        boolean chain = held.is(ITEM);
        if (!(target instanceof Villager villager)) {
            return chain && target instanceof LivingEntity
                    ? message(player, "ineligible") : InteractionResult.PASS;
        }
        var attachments = (AttachmentTarget) villager;
        Binding binding = attachments.getAttached(LINK);
        boolean releases = binding != null && player.isShiftKeyDown() && (held.isEmpty() || chain);
        if (!chain && !releases && !(held.is(Items.LEAD) && binding != null)) return InteractionResult.PASS;
        var level = player.level();
        if (!player.isAlive() || !villager.isAlive() || villager.level() != level
                || !player.isWithinEntityInteractionRange(villager, 0)
                || !player.hasLineOfSight(villager)) return InteractionResult.FAIL;
        if (binding != null) {
            if (!binding.holder().equals(player.getUUID())) {
                return chain || held.is(Items.LEAD) ? message(player, "other_holder") : InteractionResult.PASS;
            }
            if (!releases) return message(player, "already_linked");
            Binding released = clear(villager, level);
            if (released != null) released.payment().ifPresent(stack ->
                    player.getInventory().placeItemBackInInventory(stack, Prediction.SERVER_ONLY));
            return message(player, "released");
        }
        if (!chain || player.isShiftKeyDown()) return InteractionResult.PASS;
        if (villager.isBaby() || villager.isLeashed() || villager.isPassenger()) return message(player, "ineligible");
        if (!mayLead(level, player, villager)) return message(player, "protected");
        Optional<ItemStack> payment = player.isCreative() ? Optional.empty() : Optional.of(held.copyWithCount(1));
        attachments.setAttached(LINK, new Binding(player.getUUID(), payment));
        held.consume(1, player);
        player.getInventory().setChanged();
        if (villager.isSleeping()) villager.stopSleeping();
        navigationTick(villager, () -> stopFollowing(villager));
        setAnchor(villager, player.getId());
        track(villager, level);
        return message(player, "bound");
    }

    private static InteractionResult message(ServerPlayer player, String action) {
        player.sendSystemMessage(Component.translatable("kingdomsofmc.iron_chain." + action), true);
        return InteractionResult.SUCCESS;
    }

    private static boolean mayLead(ServerLevel level, ServerPlayer player, Villager villager) {
        var session = KingdomsMod.active(level.getServer());
        if (session == null) return false;
        var territories = session.territories;
        UUID realm = territories.combatRealm(villager);
        Territory land = territories.at(level, villager.blockPosition()).orElse(null);
        Permission permission = VillageDefense.militaryRole(villager) == null ? Permission.RECRUIT : Permission.COMMAND_ARMY;
        UUID actor = player.getUUID();
        if (realm != null && !territories.mayRealm(actor, realm, permission, villager.getUUID())
                && (land == null || !realm.equals(land.realmId()) || !territories.may(actor, land, permission))) return false;
        return land == null || land.realmId().equals(realm) || territories.may(actor, land, permission);
    }

    private static void track(Entity entity, ServerLevel level) {
        if (entity instanceof Villager villager && isLinked(villager)) {
            var server = level.getServer();
            var followers = LOADED.computeIfAbsent(server, ignored -> new Followers());
            var prior = followers.loaded.get(villager.getUUID());
            if (prior == null || prior.villager != villager) {
                var follow = new Follow(villager, server.overworld().getGameTime());
                followers.loaded.put(villager.getUUID(), follow);
                followers.pending.add(follow);
            }
        }
    }

    private static void untrack(Entity entity, ServerLevel level) {
        if (!(entity instanceof Villager villager)) return;
        var followers = LOADED.get(level.getServer());
        if (followers == null) return;
        followers.loaded.computeIfPresent(villager.getUUID(), (id, follower) -> follower.villager == villager ? null : follower);
    }

    private static Binding clear(Villager villager, ServerLevel level) {
        var attachments = (AttachmentTarget) villager;
        Binding binding = attachments.removeAttached(LINK);
        if (binding != null) {
            setAnchor(villager, -1);
            untrack(villager, level);
            stopFollowing(villager);
        }
        return binding;
    }

    private static void setAnchor(Villager villager, int id) {
        if (holderEntityId(villager) == id) return;
        var attachments = (AttachmentTarget) villager;
        if (id < 0) attachments.removeAttached(ANCHOR);
        else attachments.setAttached(ANCHOR, id);
    }

    private static void tick(MinecraftServer server) {
        var followers = LOADED.get(server);
        if (followers == null) return;
        long now = server.overworld().getGameTime();
        int updated = 0;
        for (int inspected = 0; inspected < MAX_UPDATES_PER_TICK * 2 && updated < MAX_UPDATES_PER_TICK; inspected++) {
            Follow follow = followers.pending.peek();
            if (follow == null || now < follow.nextUpdate) break;
            followers.pending.poll();
            var villager = follow.villager;
            UUID uuid = villager.getUUID();
            if (followers.loaded.get(uuid) != follow) continue;
            if (villager.isRemoved() || !isLinked(villager) || !(villager.level() instanceof ServerLevel level)) {
                followers.loaded.remove(uuid, follow);
                continue;
            }
            updated++;
            var binding = ((AttachmentTarget) villager).getAttachedOrThrow(LINK);
            follow.nextUpdate = now + 6 + follow.phase;
            var holder = server.getPlayerList().getPlayer(binding.holder());
            boolean together = holder != null && holder.isAlive() && !holder.isSpectator() && holder.level() == level;
            setAnchor(villager, together ? holder.getId() : -1);
            if (!together || villager.isPassenger() || !mayLead(level, holder, villager)) {
                follow.goal = null;
                navigationTick(villager, () -> stopFollowing(villager));
            } else {
                navigationTick(villager, () -> follow(follow, holder, now));
            }
            if (followers.loaded.get(uuid) == follow) followers.pending.add(follow);
        }
    }

    private static void stopFollowing(Villager villager) {
        if (villager.getNavigation().isInProgress()) villager.getNavigation().stop();
        var brain = villager.getBrain();
        if (brain.hasMemoryValue(MemoryModuleType.WALK_TARGET)) brain.eraseMemory(MemoryModuleType.WALK_TARGET);
        if (brain.hasMemoryValue(MemoryModuleType.PATH)) brain.eraseMemory(MemoryModuleType.PATH);
    }

    private static void follow(Follow follow, ServerPlayer holder, long now) {
        var villager = follow.villager;
        var navigation = villager.getNavigation();
        var brain = villager.getBrain();
        if (brain.hasMemoryValue(MemoryModuleType.WALK_TARGET)) brain.eraseMemory(MemoryModuleType.WALK_TARGET);
        Path path = navigation.isInProgress() ? navigation.getPath() : null;
        if (brain.getMemory(MemoryModuleType.PATH).orElse(null) != path) {
            brain.setMemory(MemoryModuleType.PATH, Optional.ofNullable(path));
        }
        if (villager.isSleeping()) villager.stopSleeping();
        if (villager.distanceToSqr(holder) <= STOP_DISTANCE_SQUARED && villager.hasLineOfSight(holder)) {
            follow.goal = null;
            stopFollowing(villager);
            return;
        }
        BlockPos target = holder.blockPosition();
        boolean moving = navigation.isInProgress() && !navigation.isStuck();
        if (moving && follow.goal != null && follow.goal.distSqr(target) < 4) return;
        Path route = navigation.createPath(target, 1);
        if (route == null || route.getNodeCount() < 2 || !route.canReach()
                && route.getEndNode().asBlockPos().distSqr(target) >= villager.blockPosition().distSqr(target)) {
            follow.nextUpdate = now + 12 + follow.phase;
            return;
        }
        if (navigation.moveTo(route, 1.0)) {
            follow.goal = target;
            brain.setMemory(MemoryModuleType.PATH, route);
        }
    }
}
