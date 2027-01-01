package su.tactics.tsupollution.observe.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;
import su.tactics.tsupollution.observe.Cloud.Cell;
import xaero.map.element.render.ElementReader;
import xaero.map.element.render.ElementRenderInfo;
import xaero.map.element.render.ElementRenderLocation;
import xaero.map.element.render.ElementRenderProvider;
import xaero.map.element.render.ElementRenderer;
import xaero.map.graphics.renderer.multitexture.MultiTextureRenderTypeRendererProvider;

/** One non-interactive element anchored at the camera. Draw the whole field in a single batch. */
final class MapLayer extends ElementRenderer<MapFrame,MapLayer.View,MapLayer> {
    private final Supplier<MapFrame> source;
    MapFrame shown;
    Cell hovered;
    int mode,mx,mz;
    su.tactics.tsupollution.observe.LandFrame land;
    private boolean painted;
    MapLayer(Supplier<MapFrame> source) { super(new View(),new Provider(),new Reader()); this.source=source; }
    @Override public boolean shouldRender(ElementRenderLocation where,boolean shadow) {
        return where==ElementRenderLocation.WORLD_MAP && !shadow;
    }
    @Override public boolean shouldBeDimScaled() {return false;}
    @Override public void preRender(ElementRenderInfo info,BufferSource buffers,
                                    MultiTextureRenderTypeRendererProvider textures,boolean shadow) {
        shown=null; hovered=null; painted=false;
        MapFrame frame=source.get();
        if(frame!=null && info.mapDimension!=null && frame.dimension().equals(info.mapDimension.location().toString()))shown=frame;
        context.frame=shown;
        context.x=info.renderPos.x;
        context.z=info.renderPos.z;
    }
    @Override public void postRender(ElementRenderInfo info,BufferSource buffers,
                                     MultiTextureRenderTypeRendererProvider textures,boolean shadow) {
        if(painted)buffers.endBatch();
        context.frame=null;
    }
    @Override public void renderElementShadow(MapFrame f,boolean hover,float pixels,double fx,double fz,
            ElementRenderInfo info,GuiGraphics graphics,BufferSource buffers,MultiTextureRenderTypeRendererProvider textures) {}
    @Override public boolean renderElement(MapFrame f,boolean hover,double depth,float pixels,double fx,double fz,
            ElementRenderInfo info,GuiGraphics graphics,BufferSource buffers,MultiTextureRenderTypeRendererProvider textures) {
        mx=(int)Math.floor(info.mouseX/16); mz=(int)Math.floor(info.mouseZ/16);
        if(mode!=0){
            if(land==null||!land.dimension().equals(f.dimension()))return false;
            var pose=graphics.pose().last().pose();var out=buffers.getBuffer(RenderType.gui());
            for(int j=land.z();j<land.z()+land.SIDE;j++)for(int i=land.x();i<land.x()+land.SIDE;i++){
                float left=(float)((i*16.-context.x)*info.scale+fx),top=(float)((j*16.-context.z)*info.scale+fz);
                float size=(float)(16*info.scale);
                quad(out,pose,(float)depth,left,top,left+size,top+size,LandColors.color(mode,land.get(i,j)));
            }
            painted=true;return true;
        }
        if(f.tiles().isEmpty())return false;
        painted=true;
        Matrix4f pose=graphics.pose().last().pose();
        VertexConsumer vertices=buffers.getBuffer(RenderType.gui());
        for(Cell tile:f.tiles()) {
            // Xaero's inverse zoom cancels the map transform. Reapply zoom to world-sized edges, not to the HUD.
            float left=(float)((tile.x()*16.-context.x)*info.scale+fx);
            float top=(float)((tile.z()*16.-context.z)*info.scale+fz);
            float right=(float)((tile.x()*16.+16-context.x)*info.scale+fx);
            float bottom=(float)((tile.z()*16.+16-context.z)*info.scale+fz);
            if(tile.value()>0)quad(vertices,pose,(float)depth,left,top,right,bottom,MapFrame.color(tile.value()));
            if(tile.x()==mx && tile.z()==mz)hovered=tile;
        }
        return true;
    }
    private static void quad(VertexConsumer out,Matrix4f pose,float z,float x1,float y1,float x2,float y2,int color) {
        out.addVertex(pose,x1,y1,z).setColor(color);
        out.addVertex(pose,x1,y2,z).setColor(color);
        out.addVertex(pose,x2,y2,z).setColor(color);
        out.addVertex(pose,x2,y1,z).setColor(color);
    }
    static final class View { double x,z; MapFrame frame; boolean ready; }
    private static final class Provider extends ElementRenderProvider<MapFrame,View> {
        @Override public void begin(ElementRenderLocation location,View v){v.ready=v.frame!=null;}
        @Override public boolean hasNext(ElementRenderLocation location,View v){return v.ready;}
        @Override public MapFrame getNext(ElementRenderLocation location,View v){v.ready=false;return v.frame;}
        @Override public void end(ElementRenderLocation location,View v){}
    }
    private static final class Reader extends ElementReader<MapFrame,View,MapLayer> {
        @Override public double getRenderX(MapFrame f,View v,float tick){return v.x;}
        @Override public double getRenderZ(MapFrame f,View v,float tick){return v.z;}
        @Override public boolean isHidden(MapFrame f,View v){return false;}
        @Override public boolean isInteractable(ElementRenderLocation where,MapFrame f){return false;}
        @Override public boolean isRightClickValid(MapFrame f){return false;}
        @Override public int getInteractionBoxLeft(MapFrame f,View v,float tick){return 0;}
        @Override public int getInteractionBoxRight(MapFrame f,View v,float tick){return 0;}
        @Override public int getInteractionBoxTop(MapFrame f,View v,float tick){return 0;}
        @Override public int getInteractionBoxBottom(MapFrame f,View v,float tick){return 0;}
        @Override public int getRenderBoxLeft(MapFrame f,View v,float tick){return -1;}
        @Override public int getRenderBoxRight(MapFrame f,View v,float tick){return 1;}
        @Override public int getRenderBoxTop(MapFrame f,View v,float tick){return -1;}
        @Override public int getRenderBoxBottom(MapFrame f,View v,float tick){return 1;}
        @Override public boolean shouldScaleBoxWithOptionalScale(){return false;}
        @Override public int getLeftSideLength(MapFrame f,Minecraft mc){return 0;}
        @Override public String getMenuName(MapFrame f){return "";}
        @Override public String getFilterName(MapFrame f){return "";}
        @Override public int getMenuTextFillLeftPadding(MapFrame f){return 0;}
        @Override public int getRightClickTitleBackgroundColor(MapFrame f){return 0;}
    }
}
