package dev.kingdomsofmc.fabric.client.chain;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.kingdomsofmc.fabric.IronChains;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Metal links are drawn from positions already interpolated by the client. */
public final class IronChainRender {
    private static final int SEGMENTS = 8;
    private static final int MAX_LINKS = 128;
    private static final RenderStateDataKey<Span> SPAN =
            RenderStateDataKey.create(() -> "kingdomsofmc:iron_chain");
    private static final double[] COSINE = new double[SEGMENTS];
    private static final double[] SINE = new double[SEGMENTS];

    static {
        for (int i = 0; i < SEGMENTS; i++) {
            double angle = i * Math.TAU / SEGMENTS;
            COSINE[i] = Math.cos(angle);
            SINE[i] = Math.sin(angle);
        }
    }

    private IronChainRender() {}

    public static void extract(Entity entity, EntityRenderState state, float frame) {
        if (!(entity instanceof Villager villager) || !(entity.level() instanceof ClientLevel level)) return;
        var renderState = (FabricRenderState) state;
        int id = IronChains.holderEntityId(villager);
        if (id < 0 || !(level.getEntity(id) instanceof Player holder) || !holder.isAlive()) {
            renderState.setData(SPAN, null);
            return;
        }
        Vec3 origin = new Vec3(state.x, state.y, state.z);
        Vec3 end = holder.getRopeHoldPosition(frame).subtract(origin);
        Vec3 start = new Vec3(0, villager.getBbHeight() * 0.73, 0);
        renderState.setData(SPAN, new Span(start, end));
    }

    public static void submit(EntityRenderState state, PoseStack poses, SubmitNodeCollector collector) {
        var span = ((FabricRenderState) state).getData(SPAN);
        if (span != null) collector.submitCustomGeometry(poses, RenderTypes.debugQuads(), span);
    }

    private record Span(Vec3 start, Vec3 end) implements SubmitNodeCollector.CustomGeometryRenderer {
        @Override
        public void render(PoseStack.Pose pose, VertexConsumer vertices) {
            Vec3 delta = end.subtract(start);
            double distance = delta.length();
            if (distance < 0.12) return;
            int links = Math.clamp((int) Math.ceil(distance / 0.29), 1, MAX_LINKS);
            double sag = Math.min(0.8, distance * 0.12);
            for (int index = 0; index < links; index++) {
                double t = (index + 0.5) / links;
                Vec3 center = start.add(delta.scale(t)).add(0, -4 * sag * t * (1 - t), 0);
                Vec3 tangent = delta.add(0, -4 * sag * (1 - 2 * t), 0).normalize();
                Vec3 side = tangent.cross(Math.abs(tangent.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
                if ((index & 1) != 0) side = tangent.cross(side);
                drawLink(pose, vertices, center, tangent, side, distance / links);
            }
        }
    }

    private static void drawLink(PoseStack.Pose pose, VertexConsumer out, Vec3 center, Vec3 tangent, Vec3 side, double step) {
        double length = step * 0.66;
        double bar = Math.min(0.028, length * 0.32);
        Vec3 normal = tangent.cross(side).scale(bar * 0.5);
        var transform = new Link(center, tangent, side, normal, length, bar);
        for (int i = 0; i < SEGMENTS; i++) {
            int next = (i + 1) % SEGMENTS;
            int outer = i < SEGMENTS / 2 ? 0xff8e969e : 0xff444b53;
            transform.vertex(pose, out, 0xffaeb7bf, i, false, 1);
            transform.vertex(pose, out, 0xffaeb7bf, next, false, 1);
            transform.vertex(pose, out, 0xffaeb7bf, next, true, 1);
            transform.vertex(pose, out, 0xffaeb7bf, i, true, 1);

            transform.vertex(pose, out, 0xff69727b, next, false, -1);
            transform.vertex(pose, out, 0xff69727b, i, false, -1);
            transform.vertex(pose, out, 0xff69727b, i, true, -1);
            transform.vertex(pose, out, 0xff69727b, next, true, -1);

            transform.vertex(pose, out, outer, next, false, 1);
            transform.vertex(pose, out, outer, i, false, 1);
            transform.vertex(pose, out, outer, i, false, -1);
            transform.vertex(pose, out, outer, next, false, -1);

            transform.vertex(pose, out, 0xff363e47, i, true, 1);
            transform.vertex(pose, out, 0xff363e47, next, true, 1);
            transform.vertex(pose, out, 0xff363e47, next, true, -1);
            transform.vertex(pose, out, 0xff363e47, i, true, -1);
        }
    }

    private record Link(Vec3 center, Vec3 tangent, Vec3 side, Vec3 normal, double length, double bar) {
        void vertex(PoseStack.Pose pose, VertexConsumer out, int color, int index, boolean inner, int face) {
            double major = (length - (inner ? bar : 0)) * COSINE[index];
            double minor = (0.069 - (inner ? bar : 0)) * SINE[index];
            out.addVertex(pose, (float) (center.x + tangent.x * major + side.x * minor + normal.x * face),
                    (float) (center.y + tangent.y * major + side.y * minor + normal.y * face),
                    (float) (center.z + tangent.z * major + side.z * minor + normal.z * face)).setColor(color);
        }
    }
}
