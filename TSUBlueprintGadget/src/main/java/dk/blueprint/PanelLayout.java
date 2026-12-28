package dk.blueprint;

/** Размеры в единицах GUI. Скрытые панели имеют нулевую ширину и не принимают ввод. */
record PanelLayout(int library, int model, int materials, boolean compact, boolean tabs) {
    enum Page { LIBRARY, MODEL, MATERIALS }

    static PanelLayout calculate(int width, Page page, boolean hideMaterials,
            double customLeft, double customRight) {
        boolean compact = width < 520;
        boolean tabs = width < 390;
        if (compact && page == Page.LIBRARY)
            return new PanelLayout(width, 0, 0, true, tabs);
        if (tabs && page == Page.MATERIALS)
            return new PanelLayout(0, 0, width, true, true);

        boolean browsing = page == Page.LIBRARY;
        int left = browsing ? preferred(width, customLeft, .235, 220) : 0;
        int right = tabs || hideMaterials ? 0
                : preferred(width, customRight, browsing ? .32 : .34, 255);
        // Пользовательские пропорции могут остаться от большего разрешения.
        right = Math.min(right, width - left - 194);
        return new PanelLayout(left, width - left - right, right, compact, tabs);
    }

    private static int preferred(int width, double custom, double ratio, int limit) {
        if (custom == 0) return Math.min(limit, (int) Math.round(width * ratio));
        return Math.clamp((int) Math.round(width * custom), 124, (int) (width * .38));
    }
}
