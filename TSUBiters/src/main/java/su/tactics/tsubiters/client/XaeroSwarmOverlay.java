package su.tactics.tsubiters.client;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.client.renderer.RenderType;
import su.tactics.tsubiters.waves.SwarmMap.Dot;
import su.tactics.tsubiters.waves.SwarmMap.Mode;
import xaero.map.WorldMap;
import xaero.map.element.render.ElementReader;
import xaero.map.element.render.ElementRenderInfo;
import xaero.map.element.render.ElementRenderLocation;
import xaero.map.element.render.ElementRenderProvider;
import xaero.map.element.render.ElementRenderer;
import xaero.map.graphics.renderer.multitexture.MultiTextureRenderTypeRendererProvider;

/** All static Xaero API references live here. Built against World Map 1.47.0. */
final class XaeroSwarmOverlay extends ElementRenderer<Dot, XaeroSwarmOverlay.View, XaeroSwarmOverlay> {
    XaeroSwarmOverlay() { super(new View(), new Provider(), new Reader()); }

    /** Called at most once by SwarmClientEvents. The Xaero handler lives across screen opens and worlds. */
    static boolean install() throws ReflectiveOperationException {
        // Resolve deferred render contracts before registering anything with Xaero.
        if (ElementRenderInfo.class.getField("mapDimension").getType() != net.minecraft.resources.ResourceKey.class
                || ElementRenderInfo.class.getField("location").getType() != ElementRenderLocation.class)
            throw new NoSuchFieldException("incompatible Xaero render context");
        for (Class<?> impl : List.of(XaeroSwarmOverlay.class, Reader.class, Provider.class)) {
            for (var method : impl.getMethods()) {
                if (java.lang.reflect.Modifier.isAbstract(method.getModifiers()))
                    throw new NoSuchMethodException(method.toString());
            }
        }
        var handler = WorldMap.mapElementRenderHandler;
        if (handler == null) return false;
        handler.add(new XaeroSwarmOverlay());
        return true;
    }

    @Override public boolean shouldRender(ElementRenderLocation location, boolean shadow) {
        return location == ElementRenderLocation.WORLD_MAP && !shadow;
    }

    @Override public boolean shouldBeDimScaled() { return false; } // Already in the selected world's coordinates.

    @Override
    public void preRender(ElementRenderInfo info, BufferSource buffers,
                          MultiTextureRenderTypeRendererProvider textures, boolean shadow) {
        var frame = shouldRender(info.location, shadow) && info.mapDimension != null
                ? SwarmClientEvents.visible(info.mapDimension.location().toString()) : null;
        context.mode = frame != null ? frame.mode() : Mode.OFF;
        context.dots = frame != null ? frame.frame().dots() : List.of();
    }

    @Override
    public void postRender(ElementRenderInfo info, BufferSource buffers,
                           MultiTextureRenderTypeRendererProvider textures, boolean shadow) {
        if (!context.dots.isEmpty()) buffers.endBatch();
        context.dots = List.of(); // Do not retain a second frame between Xaero passes.
        context.mode = Mode.OFF;
    }

    @Override
    public void renderElementShadow(Dot dot, boolean hovered, float pixels, double fractionX, double fractionZ,
                                    ElementRenderInfo info, GuiGraphics graphics, BufferSource buffers,
                                    MultiTextureRenderTypeRendererProvider textures) {}

    @Override
    public boolean renderElement(Dot dot, boolean hovered, double depth, float pixels,
                                 double fractionX, double fractionZ, ElementRenderInfo info, GuiGraphics graphics,
                                 BufferSource buffers, MultiTextureRenderTypeRendererProvider textures) {
        if (context.mode == Mode.OFF || !shouldRender(info.location, false)) return false;
        // Xaero places the rounded anchor on the pose; restore the fractional remainder. Map zoom
        // and Xaero's inverse zoom cancel for the local circle, so its screen size does not vary.
        SwarmOverlayGeometry.paint(buffers.getBuffer(RenderType.gui()), graphics.pose().last().pose(),
                (float) depth, (float) fractionX, (float) fractionZ, pixels);
        return true;
    }

    static final class View {
        Mode mode = Mode.OFF;
        List<Dot> dots = List.of();
        int index;
    }

    private static final class Provider extends ElementRenderProvider<Dot, View> {
        @Override public void begin(ElementRenderLocation location, View view) { view.index = 0; }
        @Override public boolean hasNext(ElementRenderLocation location, View view) { return view.index < view.dots.size(); }
        @Override public Dot getNext(ElementRenderLocation location, View view) { return view.dots.get(view.index++); }
        @Override public void end(ElementRenderLocation location, View view) {}
    }

    private static final class Reader extends ElementReader<Dot, View, XaeroSwarmOverlay> {
        // RELEASE centers are already reduced to chunk centers by the server, not by this reader.
        @Override public double getRenderX(Dot dot, View view, float tick) { return dot.center().x(); }
        @Override public double getRenderZ(Dot dot, View view, float tick) { return dot.center().z(); }
        @Override public boolean isHidden(Dot dot, View view) { return view.mode == Mode.OFF; }
        @Override public boolean isInteractable(ElementRenderLocation location, Dot dot) { return false; }
        @Override public boolean isRightClickValid(Dot dot) { return false; }

        @Override public int getInteractionBoxLeft(Dot dot, View view, float tick) { return 0; }
        @Override public int getInteractionBoxRight(Dot dot, View view, float tick) { return 0; }
        @Override public int getInteractionBoxTop(Dot dot, View view, float tick) { return 0; }
        @Override public int getInteractionBoxBottom(Dot dot, View view, float tick) { return 0; }
        @Override public int getRenderBoxLeft(Dot dot, View view, float tick) { return -SwarmOverlayGeometry.OUTER_RADIUS; }
        @Override public int getRenderBoxRight(Dot dot, View view, float tick) { return SwarmOverlayGeometry.OUTER_RADIUS; }
        @Override public int getRenderBoxTop(Dot dot, View view, float tick) { return -SwarmOverlayGeometry.OUTER_RADIUS; }
        @Override public int getRenderBoxBottom(Dot dot, View view, float tick) { return SwarmOverlayGeometry.OUTER_RADIUS; }
        @Override public boolean shouldScaleBoxWithOptionalScale() { return true; }
        @Override public int getLeftSideLength(Dot dot, Minecraft mc) { return 0; }
        @Override public String getMenuName(Dot dot) { return ""; }
        @Override public String getFilterName(Dot dot) { return ""; }
        @Override public int getMenuTextFillLeftPadding(Dot dot) { return 0; }
        @Override public int getRightClickTitleBackgroundColor(Dot dot) { return 0; }
    }
}
