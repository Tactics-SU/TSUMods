package su.tactics.tsubiters;

public enum SpitterTier {
    SMALL("small_spitter", 0.50F, 0x9b6735, 0xc98d55),
    MEDIUM("medium_spitter", 0.70F, 0x773c46, 0xc88f75),
    BIG("spitter", 1.00F, 0x38556e, 0xb39751),
    BEHEMOTH("behemoth_spitter", 1.20F, 0x465b36, 0xaaa164);

    private final String path;
    private final float scale;
    private final int shell, marking;

    SpitterTier(String path, float scale, int shell, int marking) {
        this.path = path;
        this.scale = scale;
        this.shell = shell;
        this.marking = marking;
    }

    public String path() { return path; }
    public String eggPath() { return path + "_spawn_egg"; }
    public float scale() { return scale; }
    public float width() { return 1.48F * scale; }
    public float height() { return 1.10F * scale; }
    public float eyeHeight() { return 0.72F * scale; }
    public int shellColor() { return shell; }
    public int markingColor() { return marking; }
}
