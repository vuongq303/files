package dev.kingdomsofmc.fabric.client.management;

import static dev.kingdomsofmc.fabric.client.management.ManagementTheme.*;

import dev.kingdomsofmc.fabric.management.net.ManagementPayloads;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.MapPoint;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Block-coordinate map of the records supplied by the server. The canvas never reads world chunks. */
final class ManagementMap {
    private List<MapPoint> points = List.of();
    private List<MapPoint> visiblePoints = List.of();
    private List<String> dimensions = List.of();
    private String dimension = "";
    private double centerX;
    private double centerZ;
    private double radiusX;
    private double radiusZ;
    private double zoom = 1;

    ManagementMap(List<MapPoint> points) {
        replace(points);
    }

    void replace(List<MapPoint> incoming) {
        if (points.equals(incoming)) {
            return;
        }
        points = incoming;
        dimensions = points.stream().map(MapPoint::dimension).distinct().sorted().toList();
        if (!dimensions.contains(dimension)) {
            enter(dimensions.isEmpty() ? "" : dimensions.getFirst());
        } else {
            visiblePoints = inDimension();
        }
    }

    void ensureDimension() {
        if (dimension.isBlank() && !dimensions.isEmpty()) {
            enter(dimensions.getFirst());
        }
    }

    String dimension() {
        return dimension;
    }

    boolean hasOtherDimensions() {
        return dimensions.size() > 1;
    }

    void nextDimension() {
        if (hasOtherDimensions()) {
            enter(dimensions.get((dimensions.indexOf(dimension) + 1) % dimensions.size()));
        }
    }

    AbstractWidget canvas(Font font, int x, int y, int width, int height, Consumer<String> select) {
        return new Canvas(font, x, y, width, height, select);
    }

    private void enter(String next) {
        dimension = next;
        visiblePoints = inDimension();
        double minX = visiblePoints.stream().mapToInt(MapPoint::x).min().orElse(0);
        double minZ = visiblePoints.stream().mapToInt(MapPoint::z).min().orElse(0);
        double maxX = visiblePoints.stream().mapToInt(MapPoint::maxX).max().orElse(0) + 1.0;
        double maxZ = visiblePoints.stream().mapToInt(MapPoint::maxZ).max().orElse(0) + 1.0;
        centerX = (minX + maxX) / 2;
        centerZ = (minZ + maxZ) / 2;
        radiusX = Math.max(24, maxX - minX);
        radiusZ = Math.max(24, maxZ - minZ);
        zoom = 1;
    }

    private List<MapPoint> inDimension() {
        return points.stream().filter(point -> point.dimension().equals(dimension))
                .sorted(Comparator.comparingDouble(ManagementMap::area).reversed()).toList();
    }

    private static double area(MapPoint point) {
        return ((double) point.maxX() - point.x() + 1) * ((double) point.maxZ() - point.z() + 1);
    }

    private final class Canvas extends AbstractWidget {
        private final Font font;
        private final Consumer<String> select;
        private boolean dragged;

        private Canvas(Font font, int x, int y, int width, int height, Consumer<String> select) {
            super(x, y, width, height, ManagementPayloads.text("page.map"));
            this.font = font;
            this.select = select;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
                                                float delta) {
            int x = getX();
            int y = getY();
            graphics.fill(x, y, x + getWidth(), y + getHeight(), 0xFF1D2B2A);
            graphics.enableScissor(x + 1, y + 1, x + getWidth() - 1, y + getHeight() - 1);
            drawGrid(graphics);
            for (MapPoint point : visiblePoints) {
                drawPoint(graphics, point, mouseX, mouseY);
            }
            graphics.text(font, tr("north"), x + 5, y + 5, TEXT, false);
            if (isMouseOver(mouseX, mouseY)) {
                String coordinates = "X " + (int) Math.floor(worldX(mouseX)) + "   Z " + (int) Math.floor(worldZ(mouseY));
                graphics.fill(x + 3, y + getHeight() - 15, x + font.width(coordinates) + 9,
                        y + getHeight() - 3, INK);
                graphics.text(font, coordinates, x + 6, y + getHeight() - 13, TEXT, false);
            }
            graphics.disableScissor();
            graphics.outline(x, y, getWidth(), getHeight(), LINE);
            MapPoint under = under(mouseX, mouseY);
            if (isMouseOver(mouseX, mouseY) && under != null) {
                graphics.setTooltipForNextFrame(tooltip(under), mouseX, mouseY);
            }
        }

        private void drawGrid(GuiGraphicsExtractor graphics) {
            int x = getX();
            int z = getY();
            double stride = Math.max(1, Math.pow(2, Math.ceil(Math.log(14 / scale()) / Math.log(2))));
            for (double wx = Math.floor(worldX(x) / stride) * stride; wx < worldX(x + getWidth()); wx += stride) {
                graphics.verticalLine(screenX(wx), z, z + getHeight(), 0xFF30463E);
            }
            for (double wz = Math.floor(worldZ(z) / stride) * stride; wz < worldZ(z + getHeight()); wz += stride) {
                graphics.horizontalLine(x, x + getWidth(), screenZ(wz), 0xFF30463E);
            }
        }

        private void drawPoint(GuiGraphicsExtractor graphics, MapPoint point, int mouseX, int mouseY) {
            Box box = box(point);
            int color = point.color() & 0xFFFFFF;
            int accent = color == 0 ? GOLD : 0xFF000000 | color;
            boolean marker = area(point) == 1;
            if (marker) {
                graphics.fill(box.left(), box.top(), box.right(), box.bottom(), accent);
            } else {
                graphics.fill(box.left(), box.top(), box.right(), box.bottom(), accent & 0x64FFFFFF);
            }
            graphics.outline(box.left(), box.top(), box.right() - box.left(), box.bottom() - box.top(),
                    box.contains(mouseX, mouseY) ? TEXT : accent);
        }

        private Component tooltip(MapPoint point) {
            String span = "X " + point.x() + "   Z " + point.z();
            if (area(point) > 1) {
                span += "  →  X " + point.maxX() + "   Z " + point.maxZ();
            }
            return point.label().copy().append("\n" + span);
        }

        private MapPoint under(double x, double y) {
            for (int i = visiblePoints.size() - 1; i >= 0; i--) {
                MapPoint point = visiblePoints.get(i);
                if (box(point).contains(x, y)) {
                    return point;
                }
            }
            return null;
        }

        private Box box(MapPoint point) {
            int x = screenX(point.x());
            int z = screenZ(point.z());
            if (area(point) == 1) {
                return new Box(x - 3, z - 3, x + 4, z + 4);
            }
            return new Box(x, z, Math.max(x + 2, screenX(point.maxX() + 1.0)),
                    Math.max(z + 2, screenZ(point.maxZ() + 1.0)));
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            dragged = false;
        }

        @Override
        public void onRelease(MouseButtonEvent event) {
            if (!dragged && isMouseOver(event.x(), event.y())) {
                MapPoint point = under(event.x(), event.y());
                if (point != null) {
                    select.accept(point.id());
                }
            }
        }

        @Override
        protected void onDrag(MouseButtonEvent event, double dx, double dy) {
            dragged = true;
            centerX -= dx / scale();
            centerZ -= dy / scale();
        }

        @Override
        public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
            if (!isMouseOver(x, y) || vertical == 0) {
                return false;
            }
            double anchoredX = worldX(x);
            double anchoredZ = worldZ(y);
            zoom = Math.clamp(zoom * Math.pow(1.35, vertical), .11, 80);
            centerX += anchoredX - worldX(x);
            centerZ += anchoredZ - worldZ(y);
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }

        private double scale() {
            return Math.min(Math.max(1, getWidth() - 20) / radiusX, Math.max(1, getHeight() - 20) / radiusZ) * zoom;
        }

        private double worldX(double x) {
            return (x - getX() - getWidth() / 2.0) / scale() + centerX;
        }

        private double worldZ(double z) {
            return (z - getY() - getHeight() / 2.0) / scale() + centerZ;
        }

        private int screenX(double x) {
            return getX() + getWidth() / 2 + (int) Math.round((x - centerX) * scale());
        }

        private int screenZ(double z) {
            return getY() + getHeight() / 2 + (int) Math.round((z - centerZ) * scale());
        }
    }

    private record Box(int left, int top, int right, int bottom) {
        private boolean contains(double x, double y) {
            return x >= left && x < right && y >= top && y < bottom;
        }
    }
}
