package dev.kingdomsofmc.fabric.client.management;

import com.mojang.blaze3d.platform.NativeImage;
import dev.kingdomsofmc.fabric.management.net.BlueprintVisuals;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/** A small isometric picture generated from the actual surveyed model. */
final class BlueprintPicture {
    private static final int SIZE = 120;
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("kingdomsofmc", "active_blueprint_picture");
    private static Identifier design;
    private static long revision;
    private static boolean ready;

    private BlueprintPicture() {}

    static Identifier design() { return design; }

    static void set(Minecraft client, BlueprintVisuals visual) {
        if (visual.design().equals(design) && visual.mode() == BlueprintVisuals.Mode.PLACEMENT) return;
        clear(client);
        design = visual.design();
        long request = revision;
        CompletableFuture.supplyAsync(() -> image(visual.blocks())).thenAccept(picture -> client.execute(() -> {
            if (revision != request || picture == null) return;
            var pixels = new NativeImage(SIZE, SIZE, true);
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) pixels.setPixel(x, y, picture.getRGB(x, y));
            }
            client.getTextureManager().register(TEXTURE, new DynamicTexture(() -> "Kingdom blueprint", pixels));
            ready = true;
        }));
    }

    static void clear(Minecraft client) {
        revision++;
        design = null;
        if (ready) client.getTextureManager().release(TEXTURE);
        ready = false;
    }

    static void draw(GuiGraphicsExtractor graphics, int x, int y, int size) {
        if (ready) graphics.blit(TEXTURE, x, y, x + size, y + size, 0, 1, 0, 1);
    }

    private static BufferedImage image(Map<BlockPos, BlockState> blocks) {
        var visible = new ArrayList<Map.Entry<BlockPos, BlockState>>();
        int minU = Integer.MAX_VALUE;
        int maxU = Integer.MIN_VALUE;
        int minV = Integer.MAX_VALUE;
        int maxV = Integer.MIN_VALUE;
        for (var entry : blocks.entrySet()) {
            BlockPos p = entry.getKey();
            if (blocks.containsKey(p.above()) && blocks.containsKey(p.east()) && blocks.containsKey(p.south())) continue;
            visible.add(entry);
            int u = u(p);
            int v = v(p);
            minU = Math.min(minU, u - 2);
            maxU = Math.max(maxU, u + 2);
            minV = Math.min(minV, v - 2);
            maxV = Math.max(maxV, v + 3);
        }
        if (visible.isEmpty()) return null;
        visible.sort(Comparator.comparingInt(entry -> depth(entry.getKey())));
        double zoom = Math.min((SIZE - 8.0) / (maxU - minU), (SIZE - 8.0) / (maxV - minV));
        double shiftU = (SIZE - (minU + maxU) * zoom) / 2;
        double shiftV = (SIZE - (minV + maxV) * zoom) / 2;
        var picture = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D brush = picture.createGraphics();
        try {
            for (var entry : visible) {
                BlockPos p = entry.getKey();
                int color = entry.getValue().getMapColor(EmptyBlockGetter.INSTANCE, p).col;
                if (color == 0) color = 0xc6baa0;
                double x = shiftU + u(p) * zoom;
                double y = shiftV + v(p) * zoom;
                int left = (int) Math.round(x - 2 * zoom);
                int middle = (int) Math.round(x);
                int right = (int) Math.round(x + 2 * zoom);
                int top = (int) Math.round(y - zoom);
                int center = (int) Math.round(y);
                int base = (int) Math.round(y + zoom);
                int sideBottom = (int) Math.round(y + 2 * zoom);
                int bottom = (int) Math.round(y + 3 * zoom);
                if (!blocks.containsKey(p.south())) face(brush, color, 0.68,
                        new int[]{left, middle, middle, left}, new int[]{center, base, bottom, sideBottom});
                if (!blocks.containsKey(p.east())) face(brush, color, 0.82,
                        new int[]{middle, right, right, middle}, new int[]{base, center, sideBottom, bottom});
                if (!blocks.containsKey(p.above())) face(brush, color, 1.0,
                        new int[]{middle, right, middle, left}, new int[]{top, center, base, center});
            }
        } finally {
            brush.dispose();
        }
        return picture;
    }

    private static void face(Graphics2D brush, int color, double shade, int[] x, int[] y) {
        brush.setColor(new Color((int) ((color >> 16 & 255) * shade), (int) ((color >> 8 & 255) * shade),
                (int) ((color & 255) * shade)));
        brush.fillPolygon(x, y, 4);
    }

    private static int u(BlockPos p) { return (p.getX() - p.getZ()) * 2; }
    private static int v(BlockPos p) { return p.getX() + p.getZ() - p.getY() * 2; }
    private static int depth(BlockPos p) { return p.getX() + p.getY() + p.getZ(); }
}
