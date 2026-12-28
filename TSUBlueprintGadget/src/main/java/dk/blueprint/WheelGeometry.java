package dk.blueprint;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Координаты относительно центра. Кэш клиентского потока хранит только текущий радиус. */
final class WheelGeometry {
    record Run(int x, int end, int y, int sector, boolean border) {}
    record Line(int x, int y, int endX, int endY, int color) {}
    record Point(int x, int y) {}

    private static final Map<Integer, WheelGeometry> BY_COUNT = new HashMap<>();
    private static int cachedRadius;
    private final int radius, count;
    private final double step;
    final int iconSize;
    final List<Run> runs;
    final List<Line> hub;
    final List<Point> icons;

    static WheelGeometry get(int radius, int count) {
        if (cachedRadius != radius) {
            cachedRadius = radius;
            BY_COUNT.clear();
        }
        return BY_COUNT.computeIfAbsent(count, n -> new WheelGeometry(radius, n));
    }

    private WheelGeometry(int radius, int count) {
        this.radius = radius;
        this.count = count;
        step = Math.PI * 2 / count;
        iconSize = Math.min(24, radius / 3);
        var points = new ArrayList<Point>();
        for (int i = 0; i < count; i++)
            points.add(new Point((int) Math.round(Math.sin(step * i) * radius * .72),
                    -(int) Math.round(Math.cos(step * i) * radius * .72)));
        icons = List.copyOf(points);
        hub = grid((int) (radius * .45));
        runs = rasterize();
    }

    int sector(double x, double y) {
        double d = x * x + y * y;
        if (d > radius * radius || d < radius * radius * .20) return -1;
        return Math.floorMod((int) Math.floor(Math.atan2(x, -y) / step + .5), count);
    }

    private List<Run> rasterize() {
        // Рамка определяется по четырём соседям. Внешняя полоса служит ограничителем.
        int stride = radius * 2 + 3;
        int[] pixels = new int[stride * stride];
        java.util.Arrays.fill(pixels, -1);
        for (int y = -radius; y <= radius; y++)
            for (int x = -radius; x <= radius; x++)
                pixels[(y + radius + 1) * stride + x + radius + 1] = sector(x, y);

        var rows = new ArrayList<Run>();
        for (int y = -radius; y <= radius; y++) {
            int start = -radius, last = -1;
            int p = (y + radius + 1) * stride + 1;
            for (int x = -radius; x <= radius + 1; x++, p++) {
                int cell = pixels[p];
                if (cell >= 0 && (pixels[p - 1] != cell || pixels[p + 1] != cell
                        || pixels[p - stride] != cell || pixels[p + stride] != cell))
                    cell += count;
                if (cell == last) continue;
                if (last >= 0) rows.add(new Run(start, x, y, last % count, last >= count));
                start = x;
                last = cell;
            }
        }
        return List.copyOf(rows);
    }

    private static List<Line> grid(int inner) {
        var lines = new ArrayList<Line>();
        for (int y = -inner; y <= inner; y++) {
            int dx = (int) Math.sqrt(inner * inner - y * y);
            lines.add(new Line(-dx, y, dx + 1, y + 1, y % 9 == 0 ? 0xff182938 : 0xff101923));
        }
        for (int x = -inner + 1; x < inner; x++) {
            if (x % 9 != 0) continue;
            int dy = (int) Math.sqrt(inner * inner - x * x);
            lines.add(new Line(x, -dy, x + 1, dy + 1, 0xff182938));
        }
        return List.copyOf(lines);
    }
}
