package dev.kingdomsofmc.fabric.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;
import dev.kingdomsofmc.fabric.villager.ProfessionActions.WorkCue;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation.Outfit;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation.ProfessionLook;
import net.minecraft.client.model.HumanoidModel.ArmPose;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ArmorModelSet;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.WeakHashMap;

final class KingdomVillagerRenderer
        extends HumanoidMobRenderer<Villager, KingdomVillagerRenderer.State, KingdomVillagerModel> {
    private static final float ADULT_MODEL_HEIGHT = 32 / 16.0F;
    private static final float CHILD_MODEL_HEIGHT = 18 / 16.0F;

    private final VillagerClientOptions options;
    private final ItemModelResolver itemModels;
    private final Map<Villager, VillagerMotion> motionByVillager = new WeakHashMap<>();

    KingdomVillagerRenderer(EntityRendererProvider.Context context, VillagerClientOptions options) {
        super(context, KingdomVillagerModel.create(false), KingdomVillagerModel.create(true), 0.5F);
        this.options = options;
        this.itemModels = context.getItemModelResolver();
        var adultArmor = ArmorModelSet.bake(ModelLayers.PLAYER_ARMOR, context.getModelSet(), KingdomVillagerModel::new);
        var childArmor = ArmorModelSet.bake(ModelLayers.ZOMBIE_BABY_ARMOR, context.getModelSet(), KingdomVillagerModel::new);
        addLayer(new ProfessionLayer(this));
        addLayer(new ProfessionHeadwearLayer(this));
        addLayer(new RoyalRegaliaLayer(this));
        addLayer(new HumanoidArmorLayer<>(this, adultArmor, childArmor, context.getEquipmentRenderer()));
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(Villager villager, State state, float partialTick) {
        super.extractRenderState(villager, state, partialTick);
        var data = villager.getVillagerData();
        var biome = VillagerAppearance.biome(data, options.biomeAppearance());
        state.skin = VillagerAppearance.skin(villager.getUUID(), biome, state.isBaby, options.enableGender());
        Outfit outfit = VillagerPresentation.outfit(villager);
        ProfessionLook job = state.isBaby ? null : VillagerPresentation.professionLook(villager);
        state.royal = !state.isBaby && outfit == Outfit.KING;
        boolean military = outfit.military() || job != null && job.military();
        boolean sleeping = state.hasPose(Pose.SLEEPING);
        state.workAction = null;
        if (options.enableProfessionVariants() && !state.isBaby && villager.isAlive() && !military
                && !state.royal && !state.isUsingItem && !sleeping) {
            var cue = ProfessionActions.cue(villager);
            if (cue != null) {
                state.workElapsed = (villager.level().getGameTime() - cue.startedAt()) + partialTick;
                state.workDuration = cue.expiresAt() - cue.startedAt();
                if (state.workElapsed >= 0F && state.workElapsed < state.workDuration) {
                    state.workAction = cue.action();
                    if (job == null) {
                        job = VillagerAppearance.workLook(data, state.workAction);
                    }
                }
            }
            if (state.workAction != null && state.workAction.construction()) {
                renderConstructionProp(villager, state, cue);
            } else if (job != null) {
                renderProfessionTool(villager, state, job);
            }
        }
        state.outfit = state.isBaby ? null : VillagerAppearance.outfit(villager, data, biome, options, outfit, job);
        state.workJob = job;
        state.headwear = job != null && options.enableProfessionVariants() && !military && !state.royal
                && villager.getItemBySlot(EquipmentSlot.HEAD).isEmpty() ? job : null;
        VillagerMotion motion = motionByVillager.computeIfAbsent(villager, ignored -> new VillagerMotion());
        state.poseMemory = motion.pose;
        state.poseGeneration = ++motion.pose.generation;
        state.armPoseSampled = false;
        state.armBlendOrigin = null;
        if ((military || job == ProfessionLook.BUILDER) && !sleeping) {
            if (motion.arms == null) {
                motion.arms = new KingdomVillagerModel.ArmMotion();
            }
        } else {
            motion.arms = null;
        }
        state.armMotion = motion.arms;
        state.unhappy = villager.getUnhappyCounter() > 0;
        state.standingHeight = villager.getDimensions(Pose.STANDING).height();
    }

    private void renderConstructionProp(Villager villager, State state, WorkCue cue) {
        ItemStack prop = ProfessionStyle.constructionProp(cue);
        if (!prop.isEmpty()) {
            itemModels.updateForLiving(state.rightHandItemState, prop, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, villager);
            state.rightArmPose = ArmPose.ITEM;
        }
    }

    private void renderProfessionTool(Villager villager, State state, ProfessionLook job) {
        ItemStack prop = ProfessionStyle.forJob(job).tool(state.workAction, state.workElapsed);
        if (prop.isEmpty()) {
            return;
        }
        if (state.mainArm == HumanoidArm.RIGHT) {
            itemModels.updateForLiving(state.rightHandItemState, prop, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, villager);
            state.rightArmPose = ArmPose.ITEM;
        } else {
            itemModels.updateForLiving(state.leftHandItemState, prop, ItemDisplayContext.THIRD_PERSON_LEFT_HAND, villager);
            state.leftArmPose = ArmPose.ITEM;
        }
    }

    @Override
    public Identifier getTextureLocation(State state) {
        return state.skin;
    }

    @Override
    protected void scale(State state, PoseStack poses) {
        float modelHeight = state.isBaby ? CHILD_MODEL_HEIGHT : ADULT_MODEL_HEIGHT;
        // Vanilla has already multiplied the pose stack by the synced entity scale.
        float fit = state.standingHeight / (state.scale * modelHeight);
        poses.scale(fit, fit, fit);
    }

    @Override
    protected float getShadowRadius(State state) {
        return super.getShadowRadius(state) * (state.isBaby ? 0.5F : 1.0F);
    }

    @Override
    protected ArmPose getArmPose(Villager villager, HumanoidArm arm) {
        ItemStack stack = villager.getItemHeldByArm(arm);
        if (stack.isEmpty()) {
            return ArmPose.EMPTY;
        }
        if (villager.isUsingItem() && villager.getUsedItemHand().asArm(villager.getMainArm()) == arm) {
            return switch (stack.getUseAnimation()) {
                case BLOCK -> ArmPose.BLOCK;
                case BOW -> ArmPose.BOW_AND_ARROW;
                case TRIDENT -> ArmPose.THROW_TRIDENT;
                case CROSSBOW -> ArmPose.CROSSBOW_CHARGE;
                case SPYGLASS -> ArmPose.SPYGLASS;
                case TOOT_HORN -> ArmPose.TOOT_HORN;
                case BRUSH -> ArmPose.BRUSH;
                case SPEAR -> ArmPose.SPEAR;
                default -> ArmPose.ITEM;
            };
        }
        if (CrossbowItem.isCharged(stack)) {
            return ArmPose.CROSSBOW_HOLD;
        }
        return usesSpearPose(stack, arm, villager) ? ArmPose.SPEAR : ArmPose.ITEM;
    }

    static final class State extends HumanoidRenderState {
        Identifier skin;
        Identifier outfit;
        boolean unhappy;
        boolean royal;
        float standingHeight;
        Action workAction;
        ProfessionLook workJob;
        ProfessionLook headwear;
        float workElapsed;
        float workDuration;
        KingdomVillagerModel.PoseMemory poseMemory;
        long poseGeneration;
        KingdomVillagerModel.ArmMotion armMotion;
        KingdomVillagerModel.ArmMotion.BlendOrigin armBlendOrigin;
        float armBlendFraction;
        boolean armPoseSampled;
    }

    private static final class VillagerMotion {
        private final KingdomVillagerModel.PoseMemory pose = new KingdomVillagerModel.PoseMemory();
        private KingdomVillagerModel.ArmMotion arms;
    }

    private static final class ProfessionLayer extends RenderLayer<State, KingdomVillagerModel> {
        ProfessionLayer(KingdomVillagerRenderer renderer) {
            super(renderer);
        }

        @Override
        public void submit(PoseStack poses, SubmitNodeCollector output, int light, State state, float yaw, float pitch) {
            if (state.outfit != null) {
                coloredCutoutModelCopyLayerRender(getParentModel(), state.outfit, poses, output, light, state, -1, 1);
            }
        }
    }

    private static final class ProfessionHeadwearLayer extends RenderLayer<State, KingdomVillagerModel> {
        private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("kingdomsofmc",
                "textures/entity/villager/profession/headwear.png");
        private final ModelPart strawHat;
        private final ModelPart headband;
        private final ModelPart librarianCap;

        ProfessionHeadwearLayer(KingdomVillagerRenderer renderer) {
            super(renderer);
            var mesh = new MeshDefinition();
            mesh.getRoot().addOrReplaceChild("farmer", CubeListBuilder.create()
                    .texOffs(0, 0).addBox(-6F, -7.4F, -6F, 12, 1, 12)
                    .texOffs(0, 14).addBox(-4F, -10F, -4F, 8, 3, 8)
                    .texOffs(32, 14).addBox(-4.1F, -8F, -4.1F, 8, 1, 8), PartPose.ZERO);
            mesh.getRoot().addOrReplaceChild("butcher", CubeListBuilder.create()
                    .texOffs(0, 28).addBox(-4.2F, -6.5F, -4.2F, 8.4F, 1.3F, 8.4F)
                    .texOffs(36, 28).addBox(1.5F, -6.5F, 4F, 2, 3, 1), PartPose.ZERO);
            mesh.getRoot().addOrReplaceChild("librarian", CubeListBuilder.create()
                    .texOffs(0, 41).addBox(-4.5F, -9F, -4.5F, 9, 2.7F, 9)
                    .texOffs(40, 43).addBox(-3F, -4.5F, -4.4F, 2, 1, 0.5F)
                    .texOffs(40, 43).addBox(1F, -4.5F, -4.4F, 2, 1, 0.5F)
                    .texOffs(49, 43).addBox(-1F, -4.1F, -4.5F, 2, 0.3F, 0.5F), PartPose.ZERO);
            var root = LayerDefinition.create(mesh, 64, 64).bakeRoot();
            strawHat = root.getChild("farmer");
            headband = root.getChild("butcher");
            librarianCap = root.getChild("librarian");
        }

        @Override
        public void submit(PoseStack poses, SubmitNodeCollector output, int light, State state, float yaw, float pitch) {
            if (state.headwear == null || state.isInvisible) return;
            ModelPart part = switch (state.headwear) {
                case FARMER -> strawHat;
                case BUTCHER -> headband;
                case LIBRARIAN -> librarianCap;
                default -> null;
            };
            if (part == null) return;
            poses.pushPose();
            getParentModel().getHead().translateAndRotate(poses);
            output.submitModelPart(part, poses, RenderTypes.entityCutout(TEXTURE), light, getOverlayCoords(state, 0), null);
            poses.popPose();
        }
    }

    private static final class RoyalRegaliaLayer extends RenderLayer<State, KingdomVillagerModel> {
        private static final Identifier TEXTURE =
                Identifier.fromNamespaceAndPath("kingdomsofmc", "textures/entity/villager/royal/regalia.png");

        private final ModelPart crown;
        private final ModelPart cape;

        RoyalRegaliaLayer(KingdomVillagerRenderer renderer) {
            super(renderer);
            var mesh = new MeshDefinition();
            var crownMesh = CubeListBuilder.create()
                    .texOffs(0, 0).addBox(-4.5F, -9, -4.5F, 9, 2, 9)
                    .texOffs(0, 11).addBox(-4.5F, -11, -4.5F, 2, 2, 2)
                    .texOffs(0, 11).addBox(2.5F, -11, -4.5F, 2, 2, 2)
                    .texOffs(8, 11).addBox(-1, -11.5F, -4.7F, 2, 3, 2)
                    .texOffs(0, 11).addBox(-4.5F, -11, 2.5F, 2, 2, 2)
                    .texOffs(0, 11).addBox(2.5F, -11, 2.5F, 2, 2, 2);
            mesh.getRoot().addOrReplaceChild("crown", crownMesh, PartPose.ZERO);
            mesh.getRoot().addOrReplaceChild("cape", CubeListBuilder.create()
                    .texOffs(36, 0).addBox(-5, 0, 0, 10, 18, 1), PartPose.offset(0, 0, 2.35F));
            var parts = LayerDefinition.create(mesh, 64, 32).bakeRoot();
            crown = parts.getChild("crown");
            cape = parts.getChild("cape");
        }

        @Override
        public void submit(PoseStack poses, SubmitNodeCollector output, int light, State state, float yaw, float pitch) {
            if (!state.royal || state.isInvisible) {
                return;
            }
            var renderType = RenderTypes.entityCutout(TEXTURE);
            int overlay = getOverlayCoords(state, 0);
            poses.pushPose();
            getParentModel().getHead().translateAndRotate(poses);
            output.submitModelPart(crown, poses, renderType, light, overlay, null);
            poses.popPose();

            if (state.pose != Pose.SLEEPING) {
                cape.xRot = 0.12F + state.walkAnimationSpeed * 0.45F
                        + Mth.sin(state.ageInTicks * 0.11F) * 0.03F;
                poses.pushPose();
                getParentModel().body.translateAndRotate(poses);
                output.submitModelPart(cape, poses, renderType, light, overlay, null);
                poses.popPose();
            }
        }
    }
}
