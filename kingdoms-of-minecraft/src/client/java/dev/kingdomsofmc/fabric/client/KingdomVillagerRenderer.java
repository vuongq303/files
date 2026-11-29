package dev.kingdomsofmc.fabric.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel.ArmPose;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ArmorModelSet;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;

final class KingdomVillagerRenderer
        extends HumanoidMobRenderer<Villager, KingdomVillagerRenderer.State, KingdomVillagerModel> {
    private final VillagerClientOptions options;

    KingdomVillagerRenderer(EntityRendererProvider.Context context, VillagerClientOptions options) {
        super(context, KingdomVillagerModel.create(false), KingdomVillagerModel.create(true), 0.5F);
        this.options = options;
        var adultArmor = ArmorModelSet.bake(ModelLayers.PLAYER_ARMOR, context.getModelSet(), KingdomVillagerModel::new);
        var childArmor = ArmorModelSet.bake(ModelLayers.ZOMBIE_BABY_ARMOR, context.getModelSet(), KingdomVillagerModel::new);
        addLayer(new ProfessionLayer(this));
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
        state.skin = VillagerAppearance.skin(villager.getUUID(), data, state.isBaby, options);
        state.outfit = state.isBaby ? null : VillagerAppearance.outfit(villager, data, options);
        state.unhappy = villager.getUnhappyCounter() > 0;
    }

    @Override
    public Identifier getTextureLocation(State state) {
        return state.skin;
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
        ArmPose spearPose = super.getArmPose(villager, arm);
        return spearPose == ArmPose.SPEAR ? spearPose : ArmPose.ITEM;
    }

    static final class State extends HumanoidRenderState {
        Identifier skin;
        Identifier outfit;
        boolean unhappy;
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
}
