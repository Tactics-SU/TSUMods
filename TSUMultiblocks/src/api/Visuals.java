package su.tactics.multiblocks.api.client;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.*;
import net.minecraft.client.multiplayer.ClientLevel;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;

/** Client only. Called for the active complete preview; pose is relative to the anchor. */
public final class Visuals {
    private Visuals() {}
    @FunctionalInterface public interface Explanation {
        net.minecraft.network.chat.Component explain(su.tactics.multiblocks.api.Inspection.Detail detail, Direction front);
    }
    private static final Map<ResourceLocation,Explanation> explanations=new HashMap<>();
    public static void onError(ResourceLocation id, Explanation handler){
        if(explanations.putIfAbsent(id,Objects.requireNonNull(handler))!=null) throw new IllegalArgumentException(id.toString());
    }
    public static net.minecraft.network.chat.Component explain(ResourceLocation id,
            su.tactics.multiblocks.api.Inspection.Detail detail,Direction front){
        var handler=explanations.get(id);
        return handler==null?null:handler.explain(detail,front);
    }
    @FunctionalInterface public interface Diagram {
        void draw(net.minecraft.client.gui.GuiGraphics graphics,ResourceLocation id);
    }
    private static final Map<ResourceLocation,Diagram> diagrams=new HashMap<>();
    public static void registerDiagram(ResourceLocation id,Diagram renderer){
        if(diagrams.putIfAbsent(id,Objects.requireNonNull(renderer))!=null) throw new IllegalArgumentException(id.toString());
    }
    public static Diagram diagram(ResourceLocation id){return diagrams.get(id);}
    @FunctionalInterface public interface Renderer {
        void draw(ClientLevel level, BlockPos anchor, Direction front, PoseStack pose, MultiBufferSource buffers, float partial);
    }
    private static final Map<ResourceLocation,Renderer> hooks=new HashMap<>();
    public static void register(ResourceLocation id, Renderer hook) {
        if(hooks.putIfAbsent(id,Objects.requireNonNull(hook))!=null) throw new IllegalArgumentException(id.toString());
    }
    public static Renderer get(ResourceLocation id){return hooks.get(id);}
}
