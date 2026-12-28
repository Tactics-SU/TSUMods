package su.tactics.tsubiters.client;

import net.minecraft.client.model.geom.ModelPart;

/** Dome breathing and staggered local sac pulses; the peripheral roots stay still. */
public final class FactorioSpawnerPose {
    private static final String[] SAC_NAMES = {
            "sac_crown", "sac_front_left", "sac_front_right", "sac_left", "sac_right",
            "sac_rear_left", "sac_rear_right"
    };
    private final ModelPart livingDome;
    private final ModelPart[] sacs = new ModelPart[SAC_NAMES.length];

    public FactorioSpawnerPose(ModelPart bakedRoot) {
        livingDome = bakedRoot.getChild("root").getChild("living_dome");
        for (int i = 0; i < SAC_NAMES.length; i++) {
            String name = SAC_NAMES[i];
            if (livingDome.hasChild(name)) sacs[i] = livingDome.getChild(name);
        }
    }

    public void setBreathing(double ageTicks, float intensity) {
        float strength = Math.max(0.0F, Math.min(1.0F, intensity));
        float breath = (float) Math.sin(ageTicks * 0.075) * 0.012F * strength;
        livingDome.xScale = 1.0F + breath * 0.35F;
        livingDome.yScale = 1.0F + breath;
        livingDome.zScale = 1.0F + breath * 0.35F;
        for (int i = 0; i < sacs.length; i++) {
            ModelPart sac = sacs[i];
            if (sac == null) continue;
            float pulse = (float) Math.sin(ageTicks * 0.19 + i * 1.11) * 0.045F * strength;
            sac.xScale = 1.0F + pulse;
            sac.yScale = 1.0F + pulse * 0.65F;
            sac.zScale = 1.0F + pulse;
        }
    }
}
