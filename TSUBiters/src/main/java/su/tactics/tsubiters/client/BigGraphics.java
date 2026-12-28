package su.tactics.tsubiters.client;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.WeakHashMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import su.tactics.tsubiters.TSUBiters;

@Mod(value = TSUBiters.ID, dist = Dist.CLIENT)
public final class BigGraphics {
    static final BigLod LOD = new BigLod();
    private static final WeakHashMap<Entity, BigLod.Quality> HISTORY = new WeakHashMap<>();

    /** Apparent size relative to the BIG biter, using the active projection (including zoom). */
    static BigLod.Quality select(Entity entity, double distanceSquared, double size) {
        var quality = LOD.choose(distanceSquared / (size * size), RenderSystem.getProjectionMatrix().m11(), HISTORY.get(entity));
        HISTORY.put(entity, quality);
        return quality;
    }

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    private static final ModConfigSpec.EnumValue<BigLod.Quality> QUALITY = BUILDER.defineEnum("graphics.quality", BigLod.Quality.MEDIUM);
    private static final ModConfigSpec.BooleanValue DYNAMIC = BUILDER.define("graphics.dynamic", true);
    private static final ModConfigSpec.IntValue RANGE = BUILDER.defineInRange("graphics.rangePercent", 100, 50, 200);
    private static final ModConfigSpec.BooleanValue ADAPTIVE = BUILDER.define("graphics.adaptive", true);
    private static final ModConfigSpec.IntValue FPS = BUILDER.defineInRange("graphics.targetFps", 60, 30, 240);
    private static final ModConfigSpec SPEC = BUILDER.build();

    public BigGraphics(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, SPEC);
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> new Settings(parent));
        NeoForge.EVENT_BUS.addListener(BigGraphics::frame);
    }

    private static void frame(RenderFrameEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) HISTORY.clear();
        if (mc.level == null || mc.screen != null || !mc.isWindowActive() || !SPEC.isLoaded()) {
            LOD.reset();
            return;
        }
        LOD.frame(System.nanoTime(), new BigLod.Options(QUALITY.get(), DYNAMIC.get(), RANGE.get(), ADAPTIVE.get(), FPS.get()));
    }

    private static final class Settings extends Screen {
        private final Screen parent;
        private BigLod.Quality quality = QUALITY.get();
        private boolean dynamic = DYNAMIC.get(), adaptive = ADAPTIVE.get();
        private int range = RANGE.get(), fps = FPS.get();
        private Button qualityButton, dynamicButton, rangeButton, adaptiveButton, fpsButton;

        Settings(Screen parent) {
            super(Component.translatable("tsubiters.big.title"));
            this.parent = parent;
        }

        private Button row(int i, Runnable change) {
            return addRenderableWidget(Button.builder(Component.empty(), button -> {
                change.run();
                refresh();
            }).bounds(width / 2 - 125, height / 2 - 64 + i * 23, 250, 20).build());
        }

        @Override protected void init() {
            qualityButton = row(0, () -> quality = switch (quality) {
                case LOW -> BigLod.Quality.MEDIUM;
                case MEDIUM -> BigLod.Quality.HIGH;
                case HIGH -> BigLod.Quality.LOW;
            });
            dynamicButton = row(1, () -> dynamic = !dynamic);
            rangeButton = row(2, () -> range = range >= 200 ? 50 : Math.min(range + 25, 200));
            adaptiveButton = row(3, () -> adaptive = !adaptive);
            fpsButton = row(4, () -> fps = fps < 45 ? 45 : fps < 60 ? 60 : fps < 90 ? 90 : fps < 120 ? 120
                    : fps < 144 ? 144 : fps < 165 ? 165 : fps < 240 ? 240 : 30);
            refresh();
            addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> {
                QUALITY.set(quality); DYNAMIC.set(dynamic); RANGE.set(range); ADAPTIVE.set(adaptive); FPS.set(fps);
                SPEC.save();
                onClose();
            }).bounds(width / 2 - 125, height / 2 + 60, 122, 20).build());
            addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
                    .bounds(width / 2 + 3, height / 2 + 60, 122, 20).build());
        }

        private void refresh() {
            qualityButton.setMessage(Component.translatable("tsubiters.big.quality", quality.name()));
            dynamicButton.setMessage(Component.translatable("tsubiters.big.dynamic", CommonComponents.optionStatus(dynamic)));
            rangeButton.setMessage(Component.translatable("tsubiters.big.range", range));
            adaptiveButton.setMessage(Component.translatable("tsubiters.big.adaptive", CommonComponents.optionStatus(adaptive)));
            fpsButton.setMessage(Component.translatable("tsubiters.big.fps", fps));
            dynamicButton.active = quality != BigLod.Quality.LOW;
            rangeButton.active = adaptiveButton.active = dynamic && dynamicButton.active;
            fpsButton.active = adaptive && adaptiveButton.active;
        }

        @Override public void onClose() { minecraft.setScreen(parent); }

        @Override public void render(GuiGraphics graphics, int x, int y, float tick) {
            super.render(graphics, x, y, tick);
            graphics.drawCenteredString(font, title, width / 2, height / 2 - 84, 0xffffff);
        }
    }
}
