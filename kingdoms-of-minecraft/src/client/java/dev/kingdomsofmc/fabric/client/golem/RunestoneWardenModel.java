package dev.kingdomsofmc.fabric.client.golem;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.kingdomsofmc.fabric.medieval.golem.WardenGolem;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** The authored Blockbench mesh and bone tracks in a right-handed, Y-up entity space. */
final class RunestoneWardenModel {
    private static final Identifier MODEL = Identifier.fromNamespaceAndPath("kingdomsofmc", "models/entity/runestone_warden.json");
    private static final float MODEL_UNIT = 1.0F / 16.0F;
    private static final int QUAD_LENGTH = 23;
    private static final int POSITION = 0;
    private static final int ROTATION = 3;
    private static final int SCALE = 6;
    private static final float ATTACK_SECONDS = 0.95F;
    private static final float SKILL_SECONDS = 2.0F;
    private static final float WALK_POSITION_PER_SECOND = 16.0F;

    private final List<Bone> roots;
    private final Clip idle;
    private final Clip walk;
    private final Clip attackOne;
    private final Clip attackTwo;
    private final Clip skill;
    private final Clip death;

    private RunestoneWardenModel(List<Bone> roots, int boneCount, JsonObject clips) {
        this.roots = List.copyOf(roots);
        idle = Clip.read(clips, "idle", boneCount);
        walk = Clip.read(clips, "walk", boneCount);
        attackOne = Clip.read(clips, "attack_1", boneCount);
        attackTwo = Clip.read(clips, "attack_2", boneCount);
        skill = Clip.read(clips, "special", boneCount);
        death = Clip.read(clips, "death", boneCount);
    }

    static RunestoneWardenModel load(ResourceManager resources) throws IOException {
        try (var reader = resources.openAsReader(MODEL)) {
            JsonObject model = JsonParser.parseReader(reader).getAsJsonObject();
            if (model.get("format").getAsInt() != 1) throw new IOException("Unsupported Runestone Warden model format");
            JsonArray source = model.getAsJsonArray("bones");
            if (source.isEmpty()) throw new IOException("Runestone Warden model has no bones");
            var bones = new Bone[source.size()];
            var roots = new ArrayList<Bone>();
            int quadCount = 0;
            for (int i = 0; i < bones.length; i++) {
                JsonObject item = source.get(i).getAsJsonObject();
                String name = item.get("name").getAsString();
                int parent = item.get("parent").getAsInt();
                if (parent < -1 || parent >= i) throw new IOException("Invalid Runestone Warden bone parent");
                JsonArray quads = item.getAsJsonArray("quads");
                quadCount += quads.size();
                float[] pivot = numbers(item.getAsJsonArray("pivot"));
                float[] rotation = numbers(item.getAsJsonArray("rotation"));
                if (pivot.length != 3 || rotation.length != 3) throw new IOException("Invalid Runestone Warden bone pose");
                bones[i] = new Bone(i, name, pivot, rotation, bake(quads), new ArrayList<>());
                (parent == -1 ? roots : bones[parent].children()).add(bones[i]);
            }
            if (quadCount == 0) throw new IOException("Runestone Warden model has no geometry");
            return new RunestoneWardenModel(roots, bones.length, model.getAsJsonObject("animations"));
        }
    }

    private static float[] bake(JsonArray quads) throws IOException {
        var vertices = new float[quads.size() * QUAD_LENGTH];
        for (int index = 0; index < quads.size(); index++) {
            float[] quad = numbers(quads.get(index).getAsJsonArray());
            if (quad.length != QUAD_LENGTH) throw new IOException("Invalid Runestone Warden quad");
            for (int at = 3; at < QUAD_LENGTH; at += 5) {
                quad[at] *= MODEL_UNIT;
                quad[at + 1] *= MODEL_UNIT;
                quad[at + 2] *= MODEL_UNIT;
            }
            System.arraycopy(quad, 0, vertices, index * QUAD_LENGTH, QUAD_LENGTH);
        }
        return vertices;
    }

    SubmitNodeCollector.CustomGeometryRenderer draw(Motion motion, int light, int overlay, int color) {
        return (pose, vertices) -> {
            var stack = new PoseStack();
            stack.last().set(pose);
            var frame = new Frame(stack, vertices, light, overlay, color, motion);
            for (Bone root : roots) render(root, frame);
        };
    }

    private void render(Bone bone, Frame frame) {
        var stack = frame.stack;
        stack.pushPose();
        frame.pose(bone);
        frame.vertices(bone.vertices());
        for (Bone child : bone.children()) render(child, frame);
        stack.popPose();
    }

    record Motion(float age, float walkPosition, float speed, float deathTime, WardenGolem.Animation animation,
                  float actionSeconds, float pitch, float yaw, float recoil) {}

    private final class Frame {
        final PoseStack stack;
        final VertexConsumer output;
        final int light;
        final int overlay;
        final int color;
        final Motion motion;
        final float[] pose = new float[9];
        final float[] other = new float[9];
        final Quaternionf rotation = new Quaternionf();
        final Vector3f normal = new Vector3f();
        final Vector3f position = new Vector3f();
        final float movement;
        final float idleTime;
        final float walkTime;
        final Clip action;
        final float actionTime;
        final float actionWeight;

        Frame(PoseStack stack, VertexConsumer output, int light, int overlay, int color, Motion motion) {
            this.stack = stack;
            this.output = output;
            this.light = light;
            this.overlay = overlay;
            this.color = color;
            this.motion = motion;
            float time = motion.age() / 20.0F;
            movement = smooth(motion.speed() / 0.32F);
            idleTime = idle.time(time);
            walkTime = walk.time(motion.walkPosition() / WALK_POSITION_PER_SECOND);
            if (motion.deathTime() > 0) {
                action = death;
                actionTime = death.time(motion.deathTime() / 20.0F);
                actionWeight = 1;
            } else if (motion.animation() != null) {
                action = switch (motion.animation()) {
                    case ATTACK_1 -> attackOne;
                    case ATTACK_2 -> attackTwo;
                    case SPECIAL -> skill;
                };
                float duration = action == skill ? SKILL_SECONDS : ATTACK_SECONDS;
                float progress = Mth.clamp(motion.actionSeconds() / duration, 0, 1);
                actionTime = action.time(progress * action.duration);
                actionWeight = smooth(Math.min(motion.actionSeconds() / 0.10F, (duration - motion.actionSeconds()) / 0.16F));
            } else {
                action = null;
                actionTime = actionWeight = 0;
            }
        }

        void pose(Bone bone) {
            int index = bone.index();
            if (action != null && actionWeight >= 1) {
                action.sample(index, actionTime, pose);
            } else {
                idle.sample(index, idleTime, pose);
                if (movement > 0) {
                    walk.sample(index, walkTime, other);
                    blend(movement);
                }
                if (action != null && actionWeight > 0) {
                    action.sample(index, actionTime, other);
                    blend(actionWeight);
                }
            }
            float[] pivot = bone.pivot();
            float[] angles = bone.rotation();
            stack.translate((pivot[0] + pose[0]) * MODEL_UNIT, (pivot[1] + pose[1]) * MODEL_UNIT,
                    (pivot[2] + pose[2]) * MODEL_UNIT);
            float x = (angles[0] + pose[3]) * Mth.DEG_TO_RAD;
            float y = (angles[1] + pose[4]) * Mth.DEG_TO_RAD;
            float z = (angles[2] + pose[5]) * Mth.DEG_TO_RAD;
            if (bone.name().equals("head")) {
                x -= Mth.clamp(motion.pitch(), -25, 25) * Mth.DEG_TO_RAD * (1 - actionWeight);
                y -= Mth.clamp(motion.yaw(), -40, 40) * Mth.DEG_TO_RAD * (1 - actionWeight);
                z -= motion.recoil() * 0.07F;
            } else if (bone.name().equals("chest")) {
                x -= motion.recoil() * 0.08F;
            }
            stack.rotate(rotation.rotationZYX(z, y, x));
            stack.scale(pose[6], pose[7], pose[8]);
        }

        void vertices(float[] vertices) {
            var current = stack.last();
            var transform = current.pose();
            for (int start = 0; start < vertices.length; start += QUAD_LENGTH) {
                normal.set(vertices[start], vertices[start + 1], vertices[start + 2]);
                current.transformNormal(normal, normal);
                for (int at = start + 3; at < start + QUAD_LENGTH; at += 5) {
                    transform.transformPosition(vertices[at], vertices[at + 1], vertices[at + 2], position);
                    output.addVertex(position.x, position.y, position.z, color, vertices[at + 3], vertices[at + 4],
                            overlay, light, normal.x, normal.y, normal.z);
                }
            }
        }

        private void blend(float weight) {
            for (int i = 0; i < pose.length; i++) {
                pose[i] = i >= ROTATION && i < SCALE
                        ? Mth.rotLerp(weight, pose[i], other[i]) : Mth.lerp(weight, pose[i], other[i]);
            }
        }
    }

    private static float smooth(float x) {
        x = Mth.clamp(x, 0, 1);
        return x * x * (3 - 2 * x);
    }

    private record Bone(int index, String name, float[] pivot, float[] rotation, float[] vertices, List<Bone> children) {}

    private record Clip(float duration, boolean loop, float[][][] tracks) {
        static Clip read(JsonObject clips, String name, int count) {
            var clip = clips.getAsJsonObject(name);
            var tracks = new float[count][3][];
            for (var raw : clip.getAsJsonArray("tracks")) {
                JsonArray track = raw.getAsJsonArray();
                int bone = track.get(0).getAsInt();
                for (int i = 0; i < 3; i++) tracks[bone][i] = numbers(track.get(i + 1).getAsJsonArray());
            }
            return new Clip(clip.get("duration").getAsFloat(), clip.get("loop").getAsBoolean(), tracks);
        }

        float time(float ticks) {
            return loop ? ticks % duration : Math.min(ticks, duration);
        }

        void sample(int bone, float seconds, float[] result) {
            sample(tracks[bone][0], seconds, result, POSITION, 0);
            sample(tracks[bone][1], seconds, result, ROTATION, 0);
            sample(tracks[bone][2], seconds, result, SCALE, 1);
        }

        private static void sample(float[] channel, float time, float[] result, int offset, float fallback) {
            if (channel == null || channel.length == 0) {
                result[offset] = result[offset + 1] = result[offset + 2] = fallback;
                return;
            }
            int lower = 0;
            int upper = channel.length / 4 - 1;
            while (upper - lower > 1) {
                int middle = (lower + upper) >>> 1;
                if (channel[middle * 4] <= time) lower = middle;
                else upper = middle;
            }
            int first = lower * 4;
            int next = upper * 4;
            float fraction = first == next ? 0 : Mth.clamp((time - channel[first]) / (channel[next] - channel[first]), 0, 1);
            for (int axis = 0; axis < 3; axis++) {
                result[offset + axis] = Mth.lerp(fraction, channel[first + axis + 1], channel[next + axis + 1]);
            }
        }
    }

    private static float[] numbers(JsonArray array) {
        var values = new float[array.size()];
        for (int i = 0; i < values.length; i++) values[i] = array.get(i).getAsFloat();
        return values;
    }
}
