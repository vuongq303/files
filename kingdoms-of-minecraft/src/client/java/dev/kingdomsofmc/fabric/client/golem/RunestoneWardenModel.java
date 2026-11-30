package dev.kingdomsofmc.fabric.client.golem;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.model.animal.golem.IronGolemModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.entity.state.IronGolemRenderState;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Native model parts with the supplied Blockbench geometry and local bone tracks. */
final class RunestoneWardenModel extends IronGolemModel {
    private static final Identifier MODEL = Identifier.fromNamespaceAndPath("kingdomsofmc", "models/entity/runestone_warden.json");
    private static final int POSITION = 0;
    private static final int ROTATION = 3;
    private static final int SCALE = 6;
    private static final float ATTACK_SECONDS = 0.95F;
    private static final float SKILL_SECONDS = 2.0F;

    private final Bone[] bones;
    private final Clip idle;
    private final Clip walk;
    private final Clip attackOne;
    private final Clip attackTwo;
    private final Clip skill;
    private final Clip death;
    private final float[] pose = new float[9];
    private final float[] other = new float[9];

    private RunestoneWardenModel(ModelPart root, Bone[] bones, JsonObject clips) {
        super(root);
        this.bones = bones;
        idle = Clip.read(clips, "idle", bones.length);
        walk = Clip.read(clips, "walk", bones.length);
        attackOne = Clip.read(clips, "attack_1", bones.length);
        attackTwo = Clip.read(clips, "attack_2", bones.length);
        skill = Clip.read(clips, "special", bones.length);
        death = Clip.read(clips, "death", bones.length);
    }

    static RunestoneWardenModel load(ResourceManager resources) throws IOException {
        try (var reader = resources.openAsReader(MODEL)) {
            JsonObject model = JsonParser.parseReader(reader).getAsJsonObject();
            if (model.get("format").getAsInt() != 1) throw new IOException("Unsupported Runestone Warden model format");
            JsonArray source = model.getAsJsonArray("bones");
            if (source.isEmpty()) throw new IOException("Runestone Warden model has no bones");
            var bones = new Bone[source.size()];
            var roots = new LinkedHashMap<String, ModelPart>();
            var children = new ArrayList<Map<String, ModelPart>>(bones.length);
            for (int i = 0; i < bones.length; i++) children.add(new LinkedHashMap<>());
            for (int i = 0; i < bones.length; i++) {
                JsonObject item = source.get(i).getAsJsonObject();
                String name = item.get("name").getAsString();
                int parent = item.get("parent").getAsInt();
                if (parent < -1 || parent >= i) throw new IOException("Invalid Runestone Warden bone parent");
                ModelPart part = new ModelPart(bake(item.getAsJsonArray("quads")), children.get(i));
                bones[i] = new Bone(name, part, numbers(item.getAsJsonArray("pivot")), numbers(item.getAsJsonArray("rotation")));
                (parent == -1 ? roots : children.get(parent)).put(name, part);
            }
            // IronGolemModel expects these five child names for its built-in vanilla animations.
            for (String name : List.of("head", "right_arm", "left_arm", "right_leg", "left_leg")) {
                roots.putIfAbsent(name, new ModelPart(List.of(), Map.of()));
            }
            var root = new ModelPart(List.of(), roots);
            root.setInitialPose(PartPose.offset(0, 24.016F, 0));
            root.resetPose();
            return new RunestoneWardenModel(root, bones, model.getAsJsonObject("animations"));
        }
    }

    private static List<ModelPart.Cube> bake(JsonArray quads) throws IOException {
        var cubes = new ArrayList<ModelPart.Cube>((quads.size() + 5) / 6);
        for (int start = 0; start < quads.size(); start += 6) {
            int count = Math.min(6, quads.size() - start);
            var faces = EnumSet.noneOf(Direction.class);
            for (int side = 0; side < count; side++) faces.add(Direction.values()[side]);
            var cube = new ModelPart.Cube(0, 0, 0, 0, 0, 1, 1, 1, 0, 0, 0, false, 256, 256, faces);
            for (int side = 0; side < count; side++) {
                float[] quad = numbers(quads.get(start + side).getAsJsonArray());
                if (quad.length != 23) throw new IOException("Invalid Runestone Warden quad");
                var vertices = new ModelPart.Vertex[4];
                for (int vertex = 0; vertex < vertices.length; vertex++) {
                    int at = 3 + vertex * 5;
                    vertices[vertex] = new ModelPart.Vertex(-quad[at], -quad[at + 1], quad[at + 2], quad[at + 3], quad[at + 4]);
                }
                cube.polygons[side] = new ModelPart.Polygon(vertices, new Vector3f(-quad[0], -quad[1], quad[2]));
            }
            cubes.add(cube);
        }
        return cubes;
    }

    @Override
    public void setupAnim(IronGolemRenderState basicState) {
        var state = (RunestoneWardenRenderer.State) basicState;
        float time = state.ageInTicks / 20.0F;
        float movement = smooth(Mth.clamp(state.walkAnimationSpeed / 0.32F, 0, 1));
        float idleTime = idle.time(time);
        float walkTime = walk.time(time);
        Clip action = null;
        float actionTime = 0;
        float actionWeight = 0;
        if (state.deathTime > 0) {
            action = death;
            actionTime = death.time(state.deathTime / 20.0F);
            actionWeight = 1;
        } else if (state.animation != null) {
            action = switch (state.animation) {
                case ATTACK_1 -> attackOne;
                case ATTACK_2 -> attackTwo;
                case SPECIAL -> skill;
            };
            float duration = action == skill ? SKILL_SECONDS : ATTACK_SECONDS;
            float progress = Mth.clamp(state.actionSeconds / duration, 0, 1);
            actionTime = action.time(progress * action.duration);
            actionWeight = smooth(Math.min(1, Math.min(state.actionSeconds / 0.10F, (duration - state.actionSeconds) / 0.16F)));
        }
        for (int index = 0; index < bones.length; index++) {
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
            bones[index].pose(pose, state, actionWeight);
        }
    }

    private void blend(float weight) {
        for (int i = 0; i < pose.length; i++) {
            pose[i] = i >= ROTATION && i < SCALE
                    ? Mth.rotLerp(weight, pose[i], other[i]) : Mth.lerp(weight, pose[i], other[i]);
        }
    }

    private static float smooth(float x) {
        x = Mth.clamp(x, 0, 1);
        return x * x * (3 - 2 * x);
    }

    private record Bone(String name, ModelPart part, float[] pivot, float[] rotation) {
        void pose(float[] values, RunestoneWardenRenderer.State state, float scripted) {
            // Blockbench is Y-up with its front at −Z. The vanilla entity model is X/Y inverted.
            part.setPos(-(pivot[0] + values[0]), -(pivot[1] + values[1]), pivot[2] + values[2]);
            part.setRotation(-(rotation[0] + values[3]) * Mth.DEG_TO_RAD,
                    -(rotation[1] + values[4]) * Mth.DEG_TO_RAD, (rotation[2] + values[5]) * Mth.DEG_TO_RAD);
            part.xScale = values[6];
            part.yScale = values[7];
            part.zScale = values[8];
            if (name.equals("head")) {
                part.xRot += Mth.clamp(state.xRot, -25, 25) * Mth.DEG_TO_RAD * (1 - scripted);
                part.yRot += Mth.clamp(state.yRot, -40, 40) * Mth.DEG_TO_RAD * (1 - scripted);
                part.zRot -= state.recoil * 0.07F;
            } else if (name.equals("chest")) {
                part.xRot += state.recoil * 0.08F;
            }
        }
    }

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
