package dev.kingdomsofmc.fabric.client;

import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation.ProfessionLook;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;

/** Blends a synchronized task into the vanilla humanoid pose. */
final class ProfessionWorkPose {
    private static final float BUILD_STROKE_TICKS = 20F;

    private ProfessionWorkPose() {}

    static void apply(KingdomVillagerRenderer.State state, ModelPart right, ModelPart left,
                      ModelPart head, ModelPart body) {
        Action action = state.workAction;
        if (action == null) {
            return;
        }
        float elapsed = state.workElapsed;
        float duration = state.workDuration;
        float phase = elapsed / duration;
        float fade = Math.min(3F, duration * 0.24F);
        float weight = ease(0F, fade, elapsed);
        if (action != Action.AIM_BOW && action != Action.CAST_ROD) {
            weight *= 1F - ease(duration - fade, duration, elapsed);
        }
        boolean rightHanded = state.mainArm == HumanoidArm.RIGHT;
        ModelPart main = rightHanded ? right : left;
        ModelPart other = rightHanded ? left : right;
        float side = rightHanded ? -1F : 1F;
        switch (action) {
            case BUILD -> {
                float strokePhase = (elapsed % BUILD_STROKE_TICKS) / BUILD_STROKE_TICKS;
                arm(main, weight, stroke(strokePhase, -0.49F, -2.00F, -0.74F), -side * 0.17F, -side * 0.15F);
                arm(other, weight, -0.58F, side * 0.22F, -side * 0.12F);
            }
            case BUILD_CLEAR, BUILD_PLACE -> builder(main, other, head, body, weight, side, elapsed, duration,
                    action == Action.BUILD_CLEAR);
            case CHOP -> {
                float across = stroke(phase, 0.2F, 0.62F, -0.37F);
                arm(main, weight, stroke(phase, -0.60F, -1.85F, -0.96F), side * across, side * 0.25F);
                arm(other, weight, -0.75F, side * 0.12F, -side * 0.14F);
            }
            case MINE -> {
                arm(main, weight, stroke(phase, -0.70F, -2.42F, -1.12F), side * 0.06F, side * 0.15F);
                arm(other, weight, -0.53F, side * 0.12F, -side * 0.18F);
            }
            case PLANT_TREE, SOW -> {
                float reach = ease(0F, 0.37F, phase) * (1F - ease(0.65F, 1F, phase));
                body.xRot += weight * reach * 0.14F;
                arm(main, weight, -0.56F - reach * 0.26F, side * -0.17F, side * 0.07F);
                arm(other, weight, -0.35F - reach * 0.23F, side * 0.12F, -side * 0.10F);
            }
            case HARVEST -> {
                body.xRot += weight * 0.12F;
                arm(main, weight, stroke(phase, -0.60F, -1.46F, -0.68F), side * -0.30F, side * 0.14F);
                arm(other, weight, -0.50F, side * 0.29F, -side * 0.15F);
            }
            case SMITH -> {
                body.xRot += weight * 0.07F;
                arm(main, weight, stroke(phase, -0.76F, -2.28F, -0.78F), side * 0.04F, side * 0.23F);
                arm(other, weight, -0.94F, side * 0.34F, -side * 0.07F);
            }
            case CAST_ROD -> {
                float lift = ease(0F, 5F, elapsed);
                float cast = ease(5F, 11F, elapsed);
                float pitch = -0.64F - 1.59F * lift + 1.07F * cast;
                arm(main, weight, pitch, side * 0.13F, side * 0.19F);
            }
            case REEL_ROD -> {
                float pull = Mth.sin(phase * Mth.PI);
                arm(main, weight, -1.16F - pull * 0.42F, side * 0.13F, side * 0.19F);
                arm(other, weight, -0.74F - pull * 0.49F, side * 0.49F, -side * 0.11F);
            }
            case AIM_BOW -> {
                float draw = ease(0F, 11F, elapsed);
                bow(main, other, head, side, weight, draw, 0F);
            }
            case FIRE_BOW -> {
                float release = ease(0F, 0.5F, phase);
                bow(main, other, head, side, 1F - ease(0.14F, 0.95F, phase), 1F, release);
            }
            case WORK -> workstation(state.workJob, main, other, head, body, weight, phase, side);
        }
    }

    private static void builder(ModelPart main, ModelPart other, ModelPart head, ModelPart body, float weight,
                                float side, float elapsed, float duration, boolean clearing) {
        float impact = duration - ProfessionActions.BUILDER_RECOVERY_TICKS;
        float backswing = impact * (clearing ? 0.62F : 0.54F);
        float raise = ease(0F, backswing, elapsed);
        float strike = ease(backswing, impact, elapsed);
        float recover = ease(impact, duration, elapsed);
        float windup = raise * (1F - strike);
        float followThrough = strike * (1F - recover);
        float ready = -0.47F;
        float raised = clearing ? -2.26F : -1.89F;
        float contact = clearing ? -0.59F : -0.78F;
        float pitch = ready + (raised - ready) * raise + (contact - raised) * strike + (ready - contact) * recover;
        // The larger head stays outside the shoulder through the wind-up on either hand.
        arm(main, weight, pitch, -side * (0.15F + 0.16F * windup), -side * (0.14F + 0.04F * windup - 0.06F * followThrough));
        arm(other, weight, -0.42F - 0.29F * followThrough, side * 0.21F, -side * 0.10F);
        body.xRot += weight * (followThrough * 0.10F - windup * 0.04F);
        head.xRot += weight * followThrough * 0.08F;
    }

    private static void workstation(ProfessionLook job, ModelPart main, ModelPart other, ModelPart head,
                                    ModelPart body, float weight, float phase, float side) {
        float reach = Mth.sin(phase * Mth.PI);
        float turn = Mth.sin(phase * 2F * Mth.PI);
        switch (job) {
            case CARTOGRAPHER -> {
                head.xRot += weight * 0.32F;
                head.yRot += weight * turn * 0.15F;
                arm(main, weight, -1.11F - reach * 0.19F, -side * 0.36F, side * 0.08F);
                arm(other, weight, -1.17F, side * 0.33F, -side * 0.08F);
            }
            case LIBRARIAN -> {
                head.xRot += weight * 0.25F;
                arm(main, weight, -1.43F, -side * 0.22F, side * 0.16F);
                arm(other, weight, -1.19F + turn * 0.13F, side * (0.35F + reach * 0.28F), -side * 0.13F);
            }
            case CLERIC -> {
                arm(main, weight, -1.23F - reach * 0.53F, -side * 0.16F, side * (0.24F + turn * 0.19F));
                arm(other, weight, -0.74F - reach * 0.42F, side * 0.20F, -side * 0.13F);
            }
            case HEALER -> {
                arm(main, weight, -0.77F - reach * 0.54F, side * turn * 0.13F, side * 0.23F);
                arm(other, weight, -0.87F - reach * 0.53F, side * 0.24F, -side * 0.13F);
            }
            case PORTER -> {
                arm(main, weight, -0.91F - reach * 0.46F, -side * 0.22F, side * 0.10F);
                arm(other, weight, -0.96F - reach * 0.44F, side * 0.24F, -side * 0.10F);
            }
            case STOREKEEPER -> {
                body.xRot += weight * reach * 0.15F;
                arm(main, weight, -0.89F + reach * 0.51F, -side * 0.19F, side * 0.17F);
                arm(other, weight, -0.95F + reach * 0.49F, side * 0.21F, -side * 0.17F);
            }
            case SHEPHERD -> {
                body.xRot += weight * 0.09F;
                arm(main, weight, -0.92F + turn * 0.14F, side * (0.18F - reach * 0.57F), side * 0.12F);
                arm(other, weight, -0.87F, -side * 0.10F, -side * 0.09F);
            }
            case LEATHERWORKER -> {
                arm(main, weight, -0.99F - reach * 0.18F, -side * 0.29F, side * 0.11F);
                arm(other, weight, -1.11F, side * (0.38F + turn * 0.24F), -side * 0.12F);
            }
            case COOK -> {
                arm(main, weight, -1.07F, -side * 0.17F, side * 0.09F);
                arm(other, weight, -1.10F + turn * 0.24F, side * (0.31F + reach * 0.23F), -side * 0.20F);
            }
            case RANCHER -> {
                arm(main, weight, -0.64F - reach * 0.48F, -side * (0.13F + turn * 0.23F), side * 0.12F);
                arm(other, weight, -0.24F - reach * 0.31F, side * 0.09F, -side * 0.23F);
            }
            case BUTCHER -> {
                arm(main, weight, stroke(phase, -0.96F, -1.71F, -0.72F), -side * 0.22F, side * 0.33F);
                arm(other, weight, -0.99F, side * 0.26F, -side * 0.12F);
            }
            case MASON -> {
                body.xRot += weight * 0.12F * reach;
                arm(main, weight, -0.98F + reach * 0.43F, -side * 0.17F, side * 0.14F);
                arm(other, weight, -0.72F - reach * 0.13F, side * 0.15F, -side * 0.10F);
            }
            case CARPENTER -> {
                arm(main, weight, -1.19F + turn * 0.40F, -side * (0.27F + reach * 0.17F), side * 0.24F);
                arm(other, weight, -0.96F, side * 0.35F, -side * 0.14F);
            }
            case FLETCHER -> {
                head.xRot += weight * 0.11F;
                arm(main, weight, -1.75F - reach * 0.20F, -side * 0.23F, side * (0.12F + turn * 0.16F));
                arm(other, weight, -1.24F - reach * 0.19F, side * 0.38F, -side * 0.11F);
            }
            case TRADER -> {
                arm(main, weight, -0.72F - reach * 0.56F, side * 0.08F, side * 0.10F);
                arm(other, weight, -0.39F - reach * 0.38F, -side * 0.28F, -side * 0.18F);
            }
            case null, default -> {
                arm(main, weight, stroke(phase, -0.55F, -1.05F, -0.68F), -side * 0.07F, side * 0.10F);
                arm(other, weight, -0.43F, side * 0.12F, -side * 0.12F);
            }
        }
    }

    private static void bow(ModelPart main, ModelPart off, ModelPart head, float side, float weight,
                            float draw, float release) {
        float pitch = head.xRot - Mth.PI / 2F;
        arm(main, weight, pitch + (1F - draw) * 0.44F, head.yRot + side * 0.10F, side * 0.06F);
        arm(off, weight, pitch + (1F - draw) * 0.51F - release * 0.32F,
                head.yRot - side * (0.13F + draw * 0.34F + release * 0.29F), -side * 0.05F);
    }

    private static float stroke(float phase, float ready, float raised, float contact) {
        return ready + (raised - ready) * ease(0F, 0.34F, phase)
                + (contact - raised) * ease(0.34F, 0.58F, phase)
                + (ready - contact) * ease(0.58F, 1F, phase);
    }

    private static void arm(ModelPart arm, float weight, float pitch, float yaw, float roll) {
        arm.xRot = Mth.rotLerpRad(weight, arm.xRot, pitch);
        arm.yRot = Mth.rotLerpRad(weight, arm.yRot, yaw);
        arm.zRot = Mth.rotLerpRad(weight, arm.zRot, roll);
    }

    private static float ease(float start, float end, float value) {
        float part = Mth.clamp((value - start) / (end - start), 0F, 1F);
        return part * part * (3F - 2F * part);
    }
}
