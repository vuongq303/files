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
import net.minecraft.tags.StructureTags;
import net.minecraft.util.Prediction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.golem.IronGolem;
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

/** Each persistent NPC link holds one consumed Chain Rope until it is released. */
public final class IronChains {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("kingdomsofmc", "chain_rope");
    private static final ResourceKey<Item> ITEM_KEY = ResourceKey.create(Registries.ITEM, ID);
    public static final Item ITEM = Registry.register(BuiltInRegistries.ITEM, ITEM_KEY,
            new Item(new Item.Properties().setId(ITEM_KEY).stacksTo(64)));

    private static final Codec<ItemStack> PAYMENT = ItemStack.CODEC.validate(stack -> stack.is(ITEM) && stack.getCount() == 1
            ? DataResult.success(stack) : DataResult.error(() -> "A Chain Rope link can retain one Chain Rope item"));
    private record Binding(UUID holder, Optional<ItemStack> payment, boolean villageOrigin) {
        private static final Codec<Binding> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("holder").forGetter(Binding::holder),
                PAYMENT.optionalFieldOf("payment").forGetter(Binding::payment),
                Codec.BOOL.optionalFieldOf("village_origin", false).forGetter(Binding::villageOrigin)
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
                        .thenComparing(follower -> follower.actor.getUUID()));
    }

    private static final class Follow {
        final Mob actor;
        final int phase;
        BlockPos goal;
        long nextUpdate;

        Follow(Mob actor, long now) {
            this.actor = actor;
            phase = Math.floorMod(actor.getUUID().hashCode(), 6);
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
            boolean sendsRelease = player.isShiftKeyDown() && holderEntityId(entity) == player.getId();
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
            if (!(entity instanceof Mob actor) || !isLinked(actor) || !(entity.level() instanceof ServerLevel level)) return;
            Binding link = clear(actor, level);
            if (link != null && level.getGameRules().get(GameRules.MOB_DROPS)) {
                link.payment().ifPresent(stack -> entity.spawnAtLocation(level, stack));
            }
        });
    }

    /** Server-side systems yield movement while a persistent link exists, even without an online holder. */
    public static boolean isLinked(Entity entity) {
        return supports(entity) && ((AttachmentTarget) entity).hasAttached(LINK);
    }

    public static boolean isVillageTransport(ServerPlayer player, Villager villager) {
        Binding link = villager.getAttached(LINK);
        return link != null && link.villageOrigin() && link.holder().equals(player.getUUID());
    }

    public static void finishVillageTransport(ServerPlayer player, Villager villager) {
        if (isVillageTransport(player, villager)) refund(player, clear(villager, player.level()));
    }

    private static void refund(ServerPlayer player, Binding binding) {
        if (binding != null) {
            binding.payment().ifPresent(stack -> player.getInventory().placeItemBackInInventory(stack, Prediction.SERVER_ONLY));
        }
    }

    /** Runtime ID for the rendering endpoint, or -1 while the holder is unavailable in this dimension. */
    public static int holderEntityId(Entity entity) {
        return supports(entity) ? ((AttachmentTarget) entity).getAttachedOrElse(ANCHOR, -1) : -1;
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
        if (!(target instanceof Mob actor) || !supports(actor)) {
            return chain && target instanceof LivingEntity
                    ? message(player, "ineligible") : InteractionResult.PASS;
        }
        var attachments = (AttachmentTarget) actor;
        Binding binding = attachments.getAttached(LINK);
        boolean releases = binding != null && player.isShiftKeyDown() && binding.holder().equals(player.getUUID());
        if (!chain && !releases && !(held.is(Items.LEAD) && binding != null)) return InteractionResult.PASS;
        var level = player.level();
        if (!player.isAlive() || !actor.isAlive() || actor.level() != level
                || !player.isWithinEntityInteractionRange(actor, 0)
                || !player.hasLineOfSight(actor)) return InteractionResult.FAIL;
        if (binding != null) {
            if (!binding.holder().equals(player.getUUID())) {
                return chain || held.is(Items.LEAD) ? message(player, "other_holder") : InteractionResult.PASS;
            }
            if (!releases) return message(player, "already_linked");
            refund(player, clear(actor, level));
            return message(player, "released");
        }
        if (!chain || player.isShiftKeyDown()) return InteractionResult.PASS;
        if (actor.isBaby() || actor.isLeashed() || actor.isPassenger() || actor.isVehicle()) return message(player, "ineligible");
        if (!mayLead(level, player, actor)) return message(player, "protected");
        Optional<ItemStack> payment = player.isCreative() ? Optional.empty() : Optional.of(held.copyWithCount(1));
        boolean fromVillage = actor instanceof Villager villager && atVillage(level, villager);
        attachments.setAttached(LINK, new Binding(player.getUUID(), payment, fromVillage));
        held.consume(1, player);
        player.getInventory().setChanged();
        actor.setTarget(null);
        if (actor.isSleeping()) actor.stopSleeping();
        navigationTick(actor, () -> stopFollowing(actor));
        setAnchor(actor, player.getId());
        track(actor, level);
        return message(player, "bound");
    }

    private static InteractionResult message(ServerPlayer player, String action) {
        player.sendSystemMessage(Component.translatable("kingdomsofmc.chain_rope." + action), true);
        return InteractionResult.SUCCESS;
    }

    private static boolean supports(Entity entity) {
        return entity instanceof Villager || entity instanceof IronGolem;
    }

    private static boolean atVillage(ServerLevel level, Villager villager) {
        var villages = level.registryAccess().lookupOrThrow(Registries.STRUCTURE).get(StructureTags.VILLAGE).orElse(null);
        if (villages == null) return false;
        BlockPos current = villager.blockPosition();
        if (level.structureManager().getStructureAt(current, villages).isValid()) return true;
        var brain = villager.getBrain();
        return brain.getMemory(MemoryModuleType.HOME).or(() -> brain.getMemory(MemoryModuleType.MEETING_POINT))
                .filter(site -> level.dimension().equals(site.dimension()) && current.distSqr(site.pos()) <= 48 * 48
                        && level.hasChunkAt(site.pos()))
                .map(site -> level.structureManager().getStructureAt(site.pos(), villages).isValid()).orElse(false);
    }

    private static boolean mayLead(ServerLevel level, ServerPlayer player, Mob captive) {
        var session = KingdomsMod.active(level.getServer());
        if (session == null) return false;
        var territories = session.territories;
        UUID realm = territories.combatRealm(captive);
        Territory land = territories.at(level, captive.blockPosition()).orElse(null);
        Permission permission;
        if (captive instanceof Villager villager) {
            permission = VillageDefense.militaryRole(villager) == null ? Permission.RECRUIT : Permission.COMMAND_ARMY;
        } else {
            if (realm == null) return false;
            permission = Permission.MANAGE_ANIMALS;
        }
        UUID actor = player.getUUID();
        if (realm != null && !territories.mayRealm(actor, realm, permission, captive.getUUID())
                && (land == null || !realm.equals(land.realmId()) || !territories.may(actor, land, permission))) return false;
        return land == null || land.realmId().equals(realm) || territories.may(actor, land, permission);
    }

    private static void track(Entity entity, ServerLevel level) {
        if (entity instanceof Mob actor && isLinked(actor)) {
            var server = level.getServer();
            var followers = LOADED.computeIfAbsent(server, ignored -> new Followers());
            var prior = followers.loaded.get(actor.getUUID());
            if (prior == null || prior.actor != actor) {
                var follow = new Follow(actor, server.overworld().getGameTime());
                followers.loaded.put(actor.getUUID(), follow);
                followers.pending.add(follow);
            }
        }
    }

    private static void untrack(Entity entity, ServerLevel level) {
        if (!supports(entity)) return;
        var followers = LOADED.get(level.getServer());
        if (followers == null) return;
        followers.loaded.computeIfPresent(entity.getUUID(), (id, follower) -> follower.actor == entity ? null : follower);
    }

    private static Binding clear(Mob actor, ServerLevel level) {
        var attachments = (AttachmentTarget) actor;
        Binding binding = attachments.removeAttached(LINK);
        if (binding != null) {
            setAnchor(actor, -1);
            untrack(actor, level);
            stopFollowing(actor);
        }
        return binding;
    }

    private static void setAnchor(Mob actor, int id) {
        if (holderEntityId(actor) == id) return;
        var attachments = (AttachmentTarget) actor;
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
            var actor = follow.actor;
            UUID uuid = actor.getUUID();
            if (followers.loaded.get(uuid) != follow) continue;
            if (actor.isRemoved() || !isLinked(actor) || !(actor.level() instanceof ServerLevel level)) {
                followers.loaded.remove(uuid, follow);
                continue;
            }
            updated++;
            var binding = ((AttachmentTarget) actor).getAttachedOrThrow(LINK);
            follow.nextUpdate = now + 6 + follow.phase;
            var holder = server.getPlayerList().getPlayer(binding.holder());
            boolean together = holder != null && holder.isAlive() && !holder.isSpectator() && holder.level() == level;
            setAnchor(actor, together ? holder.getId() : -1);
            if (!together || actor.isPassenger() || !mayLead(level, holder, actor)) {
                follow.goal = null;
                navigationTick(actor, () -> stopFollowing(actor));
            } else {
                navigationTick(actor, () -> follow(follow, holder, now));
            }
            if (followers.loaded.get(uuid) == follow) followers.pending.add(follow);
        }
    }

    private static void stopFollowing(Mob actor) {
        if (actor.getNavigation().isInProgress()) actor.getNavigation().stop();
        if (actor instanceof Villager villager) {
            var brain = villager.getBrain();
            if (brain.hasMemoryValue(MemoryModuleType.WALK_TARGET)) brain.eraseMemory(MemoryModuleType.WALK_TARGET);
            if (brain.hasMemoryValue(MemoryModuleType.PATH)) brain.eraseMemory(MemoryModuleType.PATH);
        }
    }

    private static void follow(Follow follow, ServerPlayer holder, long now) {
        var actor = follow.actor;
        var navigation = actor.getNavigation();
        Path path = navigation.isInProgress() ? navigation.getPath() : null;
        if (actor instanceof Villager villager) {
            var brain = villager.getBrain();
            if (brain.hasMemoryValue(MemoryModuleType.WALK_TARGET)) brain.eraseMemory(MemoryModuleType.WALK_TARGET);
            if (brain.getMemory(MemoryModuleType.PATH).orElse(null) != path) {
                brain.setMemory(MemoryModuleType.PATH, Optional.ofNullable(path));
            }
        }
        if (actor.isSleeping()) actor.stopSleeping();
        if (actor.distanceToSqr(holder) <= STOP_DISTANCE_SQUARED && actor.hasLineOfSight(holder)) {
            follow.goal = null;
            stopFollowing(actor);
            return;
        }
        BlockPos target = holder.blockPosition();
        boolean moving = navigation.isInProgress() && !navigation.isStuck();
        if (moving && follow.goal != null && follow.goal.distSqr(target) < 4) return;
        Path route = navigation.createPath(target, 1);
        if (route == null || route.getNodeCount() < 2 || !route.canReach()
                && route.getEndNode().asBlockPos().distSqr(target) >= actor.blockPosition().distSqr(target)) {
            follow.nextUpdate = now + 12 + follow.phase;
            return;
        }
        if (navigation.moveTo(route, 1.0)) {
            follow.goal = target;
            if (actor instanceof Villager villager) villager.getBrain().setMemory(MemoryModuleType.PATH, route);
        }
    }
}
