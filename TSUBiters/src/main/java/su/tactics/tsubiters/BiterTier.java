package su.tactics.tsubiters;

public enum BiterTier {
    SMALL("small_biter", 0.5F, 0x68411F, 0xD4A755),
    MEDIUM("medium_biter", 0.7F, 0x46202B, 0xA74458),
    BIG("biter", 1.0F, 0x273949, 0x728EA6),
    BEHEMOTH("behemoth_biter", 1.2F, 0x30442A, 0x83A553);

    private static final float BIG_WIDTH = 2.0F;
    private static final float BIG_HEIGHT = 2.0625F; // 33 model pixels at rest
    private static final float BIG_EYE_HEIGHT = 0.75F;

    private final String path;
    private final float scale;
    private final int shellColor;
    private final int markingColor;

    BiterTier(String path, float scale, int shellColor, int markingColor) {
        this.path = path;
        this.scale = scale;
        this.shellColor = shellColor;
        this.markingColor = markingColor;
    }

    public String path() { return path; }
    public String eggPath() { return path + "_spawn_egg"; }
    public float scale() { return scale; }
    public float width() { return BIG_WIDTH * scale; }
    public float height() { return BIG_HEIGHT * scale; }
    public float eyeHeight() { return BIG_EYE_HEIGHT * scale; }
    public int shellColor() { return shellColor; }
    public int markingColor() { return markingColor; }
}
