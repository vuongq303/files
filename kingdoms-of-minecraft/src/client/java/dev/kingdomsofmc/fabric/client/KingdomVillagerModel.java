package dev.kingdomsofmc.fabric.client;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemUseAnimation;

final class KingdomVillagerModel extends HumanoidModel<KingdomVillagerRenderer.State> {
    KingdomVillagerModel(ModelPart root) {
        super(root);
    }

    static KingdomVillagerModel create(boolean child) {
        var mesh = HumanoidModel.createMesh(CubeDeformation.NONE, 0);
        mesh.getRoot().getChild("head").addOrReplaceChild("nose",
                CubeListBuilder.create().texOffs(0, 0).addBox(-1, -3, -5.5F, 2, 2, 2),
                PartPose.ZERO);
        var layer = LayerDefinition.create(mesh, 64, 32);
        if (child) {
            layer = layer.apply(BABY_TRANSFORMER);
        }
        return new KingdomVillagerModel(layer.bakeRoot());
    }

    @Override
    public void setupAnim(KingdomVillagerRenderer.State state) {
        super.setupAnim(state);
        if (state.unhappy) {
            head.zRot += 0.15F * Mth.sin(state.ageInTicks * 0.45F);
        }
        if (state.isUsingItem) {
            HumanoidArm arm = state.useItemHand.asArm(state.mainArm);
            ItemUseAnimation animation = state.getUseItemStackForArm(arm).getUseAnimation();
            if (animation == ItemUseAnimation.EAT || animation == ItemUseAnimation.DRINK) {
                ModelPart hand = getArm(arm);
                hand.xRot = -1.55F + head.xRot * 0.45F + 0.12F * Mth.sin(state.ageInTicks * 0.9F);
                hand.yRot = arm == HumanoidArm.RIGHT ? -0.37F : 0.37F;
            }
        }
    }
}
