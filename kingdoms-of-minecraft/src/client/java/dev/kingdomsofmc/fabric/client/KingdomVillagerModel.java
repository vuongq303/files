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
        if (state.armMotion != null) state.armMotion.apply(state, rightArm, leftArm);
    }

    /** Eases the switch between item poses. Entity movement, aim and swings still use vanilla tracking. */
    static final class ArmMotion {
        private static final float BLEND_TICKS = 2.5F;

        private final ArmRotation right = new ArmRotation();
        private final ArmRotation left = new ArmRotation();
        private ArmPose previousRight;
        private ArmPose previousLeft;
        private float lastFrame = Float.NEGATIVE_INFINITY;
        private float blendStarted = Float.NEGATIVE_INFINITY;

        void apply(KingdomVillagerRenderer.State state, ModelPart rightArm, ModelPart leftArm) {
            float now = state.ageInTicks;
            boolean continuous = now >= lastFrame && now - lastFrame <= 5F;
            if (!continuous || state.swingAnimation > 0F) {
                blendStarted = Float.NEGATIVE_INFINITY;
            } else if (previousRight != state.rightArmPose || previousLeft != state.leftArmPose) {
                blendStarted = now;
                right.beginBlend();
                left.beginBlend();
            }
            float blend = Math.clamp((now - blendStarted) / BLEND_TICKS, 0F, 1F);
            float fraction = blend * blend * (3F - 2F * blend);
            right.apply(rightArm, fraction);
            left.apply(leftArm, fraction);
            lastFrame = now;
            previousRight = state.rightArmPose;
            previousLeft = state.leftArmPose;
        }

        private static final class ArmRotation {
            private float x;
            private float y;
            private float z;
            private float startX;
            private float startY;
            private float startZ;

            void beginBlend() {
                startX = x;
                startY = y;
                startZ = z;
            }

            void apply(ModelPart arm, float fraction) {
                if (fraction < 1F) {
                    arm.xRot = Mth.rotLerpRad(fraction, startX, arm.xRot);
                    arm.yRot = Mth.rotLerpRad(fraction, startY, arm.yRot);
                    arm.zRot = Mth.rotLerpRad(fraction, startZ, arm.zRot);
                }
                x = arm.xRot;
                y = arm.yRot;
                z = arm.zRot;
            }
        }
    }
}
