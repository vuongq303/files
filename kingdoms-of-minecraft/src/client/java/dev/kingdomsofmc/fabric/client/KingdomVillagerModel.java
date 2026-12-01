package dev.kingdomsofmc.fabric.client;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemUseAnimation;

final class KingdomVillagerModel extends HumanoidModel<KingdomVillagerRenderer.State> {
    private final ModelPart[] poseParts;

    KingdomVillagerModel(ModelPart root) {
        this(root, false);
    }

    private KingdomVillagerModel(ModelPart root, boolean sharePose) {
        super(root);
        poseParts = sharePose ? allParts().toArray(ModelPart[]::new) : null;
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
        return new KingdomVillagerModel(layer.bakeRoot(), true);
    }

    @Override
    public void setupAnim(KingdomVillagerRenderer.State state) {
        if (state.hasPose(Pose.SLEEPING)) {
            // The vanilla renderer has already oriented the whole model to the bed.
            resetPose();
            return;
        }
        PoseMemory pose = state.poseMemory;
        boolean sharePose = poseParts != null && pose != null && pose.generation == state.poseGeneration;
        if (sharePose && pose.sampledGeneration == state.poseGeneration) {
            pose.apply(poseParts);
            return;
        }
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
        if (state.armMotion != null) {
            state.armMotion.apply(state, rightArm, leftArm);
        }
        ProfessionWorkPose.apply(state, rightArm, leftArm, head, body);
        if (sharePose) {
            pose.capture(poseParts);
        }
    }

    /** The body and clothing submissions reuse a pose computed for the same extracted frame. */
    static final class PoseMemory {
        private static final int TRANSFORMS_PER_PART = 9;

        private float[] transforms;
        long generation;
        private long sampledGeneration = Long.MIN_VALUE;

        void capture(ModelPart[] parts) {
            int count = parts.length * TRANSFORMS_PER_PART;
            if (transforms == null || transforms.length != count) {
                transforms = new float[count];
            }
            int offset = 0;
            for (ModelPart part : parts) {
                transforms[offset++] = part.x;
                transforms[offset++] = part.y;
                transforms[offset++] = part.z;
                transforms[offset++] = part.xRot;
                transforms[offset++] = part.yRot;
                transforms[offset++] = part.zRot;
                transforms[offset++] = part.xScale;
                transforms[offset++] = part.yScale;
                transforms[offset++] = part.zScale;
            }
            sampledGeneration = generation;
        }

        void apply(ModelPart[] parts) {
            int offset = 0;
            for (ModelPart part : parts) {
                part.x = transforms[offset++];
                part.y = transforms[offset++];
                part.z = transforms[offset++];
                part.xRot = transforms[offset++];
                part.yRot = transforms[offset++];
                part.zRot = transforms[offset++];
                part.xScale = transforms[offset++];
                part.yScale = transforms[offset++];
                part.zScale = transforms[offset++];
            }
        }
    }

    /** Eases the switch between item poses. Entity movement, aim and swings still use vanilla tracking. */
    static final class ArmMotion {
        private static final float BLEND_TICKS = 2.5F;

        private final ArmRotation right = new ArmRotation();
        private final ArmRotation left = new ArmRotation();
        private ArmPose previousRight;
        private ArmPose previousLeft;
        private float lastFrame = Float.NEGATIVE_INFINITY;
        private float blendStarted;
        private BlendOrigin origin;

        void apply(KingdomVillagerRenderer.State state, ModelPart rightArm, ModelPart leftArm) {
            boolean firstPass = !state.armPoseSampled;
            if (firstPass) {
                sample(state);
            }
            if (state.armBlendOrigin != null) {
                state.armBlendOrigin.apply(rightArm, leftArm, state.armBlendFraction);
            }
            // Model and equipment passes share this frame's sample. The primary model owns the history.
            if (firstPass) {
                right.capture(rightArm);
                left.capture(leftArm);
            }
        }

        private void sample(KingdomVillagerRenderer.State state) {
            state.armPoseSampled = true;
            float now = state.ageInTicks;
            boolean continuous = now >= lastFrame && now - lastFrame <= 5F;
            if (!continuous || state.swingAnimation > 0F) {
                origin = null;
            } else if (previousRight != state.rightArmPose || previousLeft != state.leftArmPose) {
                blendStarted = now;
                origin = new BlendOrigin(right.x, right.y, right.z, left.x, left.y, left.z);
            }
            if (origin != null) {
                float progress = (now - blendStarted) / BLEND_TICKS;
                if (progress < 1F) {
                    state.armBlendOrigin = origin;
                    state.armBlendFraction = progress * progress * (3F - 2F * progress);
                } else {
                    origin = null;
                }
            }
            lastFrame = now;
            previousRight = state.rightArmPose;
            previousLeft = state.leftArmPose;
        }

        record BlendOrigin(float rightX, float rightY, float rightZ, float leftX, float leftY, float leftZ) {
            void apply(ModelPart right, ModelPart left, float fraction) {
                right.xRot = Mth.rotLerpRad(fraction, rightX, right.xRot);
                right.yRot = Mth.rotLerpRad(fraction, rightY, right.yRot);
                right.zRot = Mth.rotLerpRad(fraction, rightZ, right.zRot);
                left.xRot = Mth.rotLerpRad(fraction, leftX, left.xRot);
                left.yRot = Mth.rotLerpRad(fraction, leftY, left.yRot);
                left.zRot = Mth.rotLerpRad(fraction, leftZ, left.zRot);
            }
        }

        private static final class ArmRotation {
            private float x;
            private float y;
            private float z;

            void capture(ModelPart arm) {
                x = arm.xRot;
                y = arm.yRot;
                z = arm.zRot;
            }
        }
    }
}
