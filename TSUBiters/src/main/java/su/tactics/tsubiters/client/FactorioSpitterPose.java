package su.tactics.tsubiters.client;

import net.minecraft.client.model.geom.ModelPart;

/**
 * Optional pose helper for FactorioSpitterGeometry, Minecraft 1.21.1.
 * The caller supplies spitAmount in [0,1] from its own attack state/timeline.
 * This helper resets the whole model. Apply any additional movement afterwards.
 * It does not create projectiles, choose targets, or implement a walking solver.
 */
public final class FactorioSpitterPose {
    private static final float DEG = (float) (Math.PI / 180.0);
    private static final float[] BEND = {0, 5, 10, 8, 5, 3, 0};
    private final ModelPart meshRoot;
    private final ModelPart[] segments = new ModelPart[7];
    private final ModelPart jawLeft, jawRight, jawTop, jawBottom;

    public FactorioSpitterPose(ModelPart bakedRoot) {
        meshRoot = bakedRoot;
        ModelPart parent = bakedRoot.getChild("root").getChild("body");
        for (int i = 6; i >= 0; i--) {
            parent = parent.getChild("segment_" + i);
            segments[i] = parent;
        }
        ModelPart head = segments[0].getChild("head");
        jawLeft = head.getChild("jaw_left");
        jawRight = head.getChild("jaw_right");
        jawTop = head.getChild("jaw_top");
        jawBottom = head.getChild("jaw_bottom");
    }

    public void setPose(float spitAmount) {
        meshRoot.getAllParts().forEach(ModelPart::resetPose);
        float p = Math.max(0.0F, Math.min(1.0F, spitAmount));
        // These are Java angles; BB X/Y angles have opposite signs.
        for (int i = 0; i < segments.length; i++) {
            segments[i].xRot -= BEND[i] * DEG * p;
        }
        float opening = 35.0F * DEG * p;
        jawLeft.yRot -= opening;
        jawRight.yRot += opening;
        jawTop.xRot -= opening;
        jawBottom.xRot += opening;
    }
}
