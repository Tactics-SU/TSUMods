package su.tactics.tsubiters.client;

import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import su.tactics.tsubiters.Biter;
import su.tactics.tsubiters.BiterTier;

final class SculptedBiterModel extends HierarchicalModel<Biter> {
    private final ModelPart mesh;
    private final ModelPart hull;
    private final ModelPart head;
    private final ModelPart[] jaws = new ModelPart[2];
    private final Leg[] legs = new Leg[6];
    private final Vector3f hullOrigin;
    private final Quaternionf attitude = new Quaternionf();
    private final Quaternionf rotation = new Quaternionf();
    private final Vector3f hip = new Vector3f(), knee = new Vector3f(), toe = new Vector3f();
    private final Vector3f end = new Vector3f(), direction = new Vector3f(), euler = new Vector3f();

    private record Bone(ModelPart part, Vector3f at, Quaternionf rest, Vector3f axis, float length) {
        Bone(ModelPart part, Vector3f to) {
            this(part, origin(part), rotationOf(part), rotationOf(part).transform(new Vector3f(0, 1, 0)),
                    origin(part).distance(to));
        }
    }

    private record Leg(Bone upper, Bone lower, ModelPart foot, Vector3f planted, Vector3f ankleOffset) {}

    SculptedBiterModel(ModelPart mesh, BiterTier tier) {
        this.mesh = mesh;
        ModelPart root = mesh.getChild("root");
        hull = root.getChild("hull");
        hullOrigin = origin(hull);
        head = hull.getChild("head");
        profile(hull, tier);
        for (int i = 0; i < jaws.length; i++) jaws[i] = head.getChild("jaw" + i);
        for (int i = 0; i < legs.length; i++) {
            ModelPart upper = root.getChild("upper" + i), lower = root.getChild("lower" + i);
            ModelPart foot = root.getChild("foot" + i);
            Vector3f planted = origin(foot);
            // Use the baked shin axis. End it inside the claw rather than through its flat sole.
            Vector3f axis = rotationOf(lower).transform(new Vector3f(0, 1, 0));
            Vector3f ankle = origin(lower);
            ankle.fma((planted.y - 0.92F - ankle.y) / axis.y, axis);
            legs[i] = new Leg(new Bone(upper, origin(lower)), new Bone(lower, ankle), foot, planted,
                    ankle.sub(planted));
        }
    }

    private static void profile(ModelPart hull, BiterTier tier) {
        switch (tier) {
            case SMALL -> hull.getChild("plate_shield").yScale = 0.95F;
            case MEDIUM -> {
                hull.getChild("plate_brow").yScale = 1.14F;
                hull.getChild("plate_collar").yScale = 1.23F;
            }
            case BEHEMOTH -> {
                ModelPart shield = hull.getChild("plate_shield");
                // Grow matched facets along their own normal, without detaching the skirts.
                for (String strip : new String[]{"facet_1_3", "facet_1_5", "facet_2_3", "facet_2_5"}) {
                    boolean found = false;
                    for (int i = 0; i < 21; i++) {
                        String key = (i < 10 ? "bb_0" : "bb_") + i + "_" + strip;
                        if (shield.hasChild(key)) {
                            shield.getChild(key).yScale = 1.58F;
                            found = true;
                            break;
                        }
                    }
                    if (!found) throw new IllegalStateException("Missing shield facet " + strip);
                }
            }
            case BIG -> { /* immutable approved form */ }
        }
    }

    private static Vector3f origin(ModelPart part) {
        PartPose p = part.getInitialPose();
        return new Vector3f(p.x, p.y, p.z);
    }

    private static Quaternionf rotationOf(ModelPart part) {
        PartPose p = part.getInitialPose();
        return new Quaternionf().rotationZYX(p.zRot, p.yRot, p.xRot);
    }

    @Override public ModelPart root() { return mesh; }

    @Override
    public void setupAnim(Biter biter, float stride, float speed, float age, float yaw, float pitch) {
        float biteTicks = 0;
        if (biter.biteAnimation.isStarted()) {
            biter.biteAnimation.updateTime(age, 1.0F);
            biteTicks = biter.biteAnimation.getAccumulatedTime() / 50.0F;
        }
        pose(stride, speed, yaw, pitch, biteTicks);
    }

    // Also called with zero inputs by the baked geometry QA; no entity or world required.
    void pose(float stride, float speed, float yaw, float pitch, float biteTicks) {
        hull.resetPose();
        head.resetPose();
        for (ModelPart jaw : jaws) jaw.resetPose();
        float phase = stride * 1.75F;
        // The client start event is pose tick 0. The server independently tests contact on tick 5.
        float draw = ramp(biteTicks, 0, 3.65F);
        float strike = ramp(biteTicks, 3.65F, 5);
        float open = draw * (1 - strike);
        float snap = strike * (1 - ramp(biteTicks, 5, 11));
        // Separate envelope: no gait pulse between draw and snap, and no restart of the stride clock.
        float brace = ramp(biteTicks, 0, 2.5F) * (1 - ramp(biteTicks, 6, 11));
        float gait = Mth.clamp(speed * 2.3F, 0, 1) * (1 - brace);
        hull.y -= Math.abs(Mth.sin(phase)) * gait * 0.48F;
        hull.zRot += Mth.cos(phase) * gait * 0.027F;
        hull.xRot += Mth.sin(phase * 2) * gait * 0.020F;
        hull.xRot += -0.060F * open + 0.071F * snap;
        hull.z += 0.39F * open - 0.64F * snap;

        float turn = Mth.clamp(yaw / 35, -1, 1);
        float tilt = Mth.clamp(pitch / 30, -1, 1);
        float up = Math.max(0, -tilt);
        head.yRot += turn * (35 * Mth.DEG_TO_RAD * 0.44F);
        head.xRot += tilt * (30 * Mth.DEG_TO_RAD * 0.36F) + 0.055F * open + 0.075F * snap;
        // The short neck can slide beneath the brow when the near cheek or nose swings up.
        float turned = turn * turn;
        // At the combined up/side limit, the raised rear edge still has to meet the neck socket.
        head.y += (1.72F - 0.58F * up * turned) * open + 1.14F * snap + 0.84F * turned + 1.65F * up;
        head.z += -0.47F * open - 1.55F * snap - 0.58F * turned - 0.20F * up;
        jaws[0].yRot += -0.49F * open + 0.17F * snap;
        jaws[1].yRot += 0.49F * open - 0.17F * snap;
        attitude.rotationZYX(hull.zRot, hull.yRot, hull.xRot);
        for (int i = 0; i < legs.length; i++) poseLeg(i, phase, gait, open, snap);
    }

    private void poseLeg(int i, float phase, float gait, float open, float snap) {
        Leg leg = legs[i];
        if (gait == 0 && open == 0 && snap == 0) {
            // Exact authored neutral, also after pooled renderer reuse and in a spawner.
            leg.upper.part.resetPose();
            leg.lower.part.resetPose();
            leg.foot.resetPose();
            return;
        }
        float step = phase + (((i % 3 + i / 3) & 1) == 0 ? 0 : Mth.PI);
        float lift = Math.max(0, Mth.sin(step)) * gait;
        float sweep = Mth.cos(step) * gait;
        onHull(hip.set(leg.upper.at));
        knee.set(leg.lower.at).add(0, -0.95F * lift, 1.45F * sweep);
        // Toes are root-space targets, not children of the pitching hull. Four stay planted at
        // full brace; only the baked front pair (0 and 3, at negative Z) rake into the bite.
        toe.set(leg.planted).add(0, -2.95F * lift, 2.85F * sweep);
        float footYaw = 0;
        if (i == 0 || i == 3) {
            float side = Math.signum(leg.planted.x);
            knee.add(side * (0.95F * open - 1.15F * snap), -1.10F * open - 0.52F * snap,
                    1.45F * open - 3.30F * snap);
            toe.add(side * (1.80F * open - 3.90F * snap), -4.10F * open - 2.45F * snap,
                    1.85F * open - 5.35F * snap);
            footYaw = side * (-0.15F * open + 0.38F * snap);
        }
        onHull(knee);
        leg.foot.resetPose();
        leg.foot.setPos(toe.x, toe.y, toe.z);
        leg.foot.yRot += footYaw;
        aim(leg.upper, hip, knee);
        // The ankle socket follows the claw's yaw or the shin can slide out of the side of it.
        aim(leg.lower, knee, end.set(leg.ankleOffset).rotateY(footYaw).add(toe));
    }

    private void onHull(Vector3f point) {
        point.sub(hullOrigin).rotate(attitude).add(hull.x, hull.y, hull.z);
    }

    private void aim(Bone bone, Vector3f from, Vector3f to) {
        float length = direction.set(to).sub(from).length();
        direction.div(length);
        rotation.rotationTo(bone.axis, direction).mul(bone.rest).getEulerAnglesZYX(euler);
        ModelPart part = bone.part;
        part.setPos(from.x, from.y, from.z);
        part.setRotation(euler.x, euler.y, euler.z);
        part.yScale = length / bone.length;
    }

    private static float ramp(float value, float start, float end) {
        float t = Mth.clamp((value - start) / (end - start), 0, 1);
        return t * t * (3 - 2 * t);
    }
}
