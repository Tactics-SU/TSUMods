package dk.blueprint;

/** Одна ось сетки. Границы клеток, указатель и мини-карта используют одно округление. */
record LayerAxis(float origin, float step, int count, int first, int last) {
    static float clampPan(float pan, int count, float step) {
        float limit = (count - 1) * step / 2;
        return Math.clamp(pan, -limit, limit);
    }

    static LayerAxis project(int start, int end, int count, float step, float pan) {
        float origin = (start + end) / 2f + pan - count * step / 2;
        int first = Math.max(0, (int) Math.floor((start - origin) / step));
        int last = Math.min(count - 1, (int) Math.floor((end - origin) / step));
        return new LayerAxis(origin, step, count, first, last);
    }

    int edge(int index) {
        return Math.round(origin + index * step);
    }

    int center(int index) {
        return Math.round(origin + (index + .5f) * step);
    }

    int start() { return edge(first); }
    int end() { return edge(last + 1); }
    boolean clipped() { return first > 0 || last < count - 1; }

    // На дробном масштабе простое деление даёт смещение в один пиксель у границ.
    int cellAt(int pixel) {
        if (pixel < start() || pixel >= end()) return -1;
        int lo = first, hi = last;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (pixel < edge(mid + 1)) hi = mid;
            else lo = mid + 1;
        }
        return lo;
    }
}
