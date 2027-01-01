package su.tactics.multiblocks.client;

import java.util.*;
import java.util.function.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import su.tactics.multiblocks.api.*;
import su.tactics.multiblocks.api.Blueprint.*;
import su.tactics.multiblocks.api.Inspection.*;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.*;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.*;

import java.lang.ref.WeakReference;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import dev.emi.emi.screen.RecipeScreen;
import dev.emi.emi.api.*;
import dev.emi.emi.api.recipe.*;
import dev.emi.emi.api.stack.*;
import dev.emi.emi.api.widget.*;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;

@EmiEntrypoint
public final class EmiPluginImpl implements EmiPlugin {
    public void register(EmiRegistry registry){
        for(var e:Multiblocks.entries()){
            var icon=EmiStack.of(e.icon());
            var id=e.plan().id();
            var category=new EmiRecipeCategory(id.withPrefix("multiblocks/"),icon){
                public Component getName(){return Features.of(e.plan()).name().equals("tsumultiblocks.default")?e.icon().getName():Projection.name(e);}
            };
            registry.addCategory(category);
            registry.addWorkstation(category,icon);
            registry.addRecipe(new Diagram(category,e));
        }
    }
    static BlockState modelOf(Option o){return o.model().apply(Direction.SOUTH);}
    static final class Diagram extends BasicEmiRecipe {
        final Blueprint plan;
        Diagram(EmiRecipeCategory category,Multiblocks.Entry e){
            super(category,e.plan().id().withPrefix("/multiblocks/"),166,Cuboids.of(e.plan())==null?122:138);
            plan=e.plan();
            var blocks=new LinkedHashSet<Block>();
            for(var c:plan.cells()) for(var o:c.choices()) if(!o.isAir()) blocks.add(modelOf(o).getBlock());
            for(var b:blocks) inputs.add(EmiStack.of(b));
            outputs.add(EmiStack.of(e.icon()));
        }
        public boolean supportsRecipeTree(){return false;}
        public void addWidgets(WidgetHolder w){ w.add(new Preview(plan)); }
    }
    static final class Preview extends Widget implements ExactBlueprint.Source {
        @Override public ExactBlueprint snapshot(){
            return ExactBlueprint.capture(plan.id(),shape,chosen);
        }
        Blueprint plan;
        List<Cell> parts;
        List<Integer> layers;
        final Cuboids.Family family;
        Cuboids.Shape shape;
        final Map<Cell,Option> chosen=new LinkedHashMap<>();
        final List<List<Cell>> groups=new ArrayList<>();
        final List<OptionalParts.Group> slots=new ArrayList<>();
        int layer,group,page;
        final PreviewCamera camera=new PreviewCamera();

        // EMI 1.1.24 doesn't dispatch scrolling to Widget. One diagram per category.
        // Install once, only when EMI creates a preview (not on every recipe reload).
        private static WeakReference<Preview> displayed=new WeakReference<>(null);
        static { NeoForge.EVENT_BUS.addListener(Preview::scroll); }

        private static void scroll(ScreenEvent.MouseScrolled.Pre event){
            var preview=displayed.get();
            if(preview==null || !(event.getScreen() instanceof RecipeScreen screen)) return;
            var group=screen.getGroup(preview); // null after a page change, even before the next render
            if(group!=null && preview.camera.scroll(event.getMouseX()-group.x(),event.getMouseY()-group.y(),
                    event.getScrollDeltaY())) event.setCanceled(true);
        }
        boolean drag,pan,cumulative,formed;
        final su.tactics.multiblocks.api.client.Visuals.Diagram finished;
        private Block pick(List<Cell> visible,Vec3 center,float size,int x,int y){
            if(x<0||y<0||x>=124||y>=84||formed||drag||pan||y<12&&(x<42||x>=108&&finished!=null)) return null;
            var near=camera.ray(x,y,300,size,center);
            var far=camera.ray(x,y,-300,size,center);
            double best=Double.MAX_VALUE;
            Block hit=null;
            for(var c:visible){
                if(chosen.get(c).isAir()) continue;
                var p=new AABB(c.at()).clip(near,far);
                if(p.isPresent() && near.distanceToSqr(p.get())<best){
                    best=near.distanceToSqr(p.get());hit=modelOf(chosen.get(c)).getBlock();
                }
            }
            return hit;
        }
        int lastX,lastY;
        Preview(Blueprint b){
            family=Cuboids.of(b);
            if(family!=null)shape=family.defaultShape();
            finished=su.tactics.multiblocks.api.client.Visuals.diagram(b.id());
            rebuild(b);
        }
        void rebuild(Blueprint b){
            plan=b;chosen.clear();groups.clear();slots.clear();
            slots.addAll(OptionalParts.groups(b));
            for(var slot:slots) groups.add(slot.cells());
            layer=group=page=0;formed=drag=pan=false;
            parts=b.cells().stream().filter(c->c.kind()==Kind.PART).toList();
            layers=parts.stream().map(c->c.at().getY()).distinct().toList();
            var byRole=new LinkedHashMap<List<String>,List<Cell>>();
            for(var c:parts){
                chosen.put(c,c.choices().getFirst());
                if(c.airOption()==null && c.choices().size()>1) byRole.computeIfAbsent(c.choices().stream().map(Option::role).toList(),
                    k->new ArrayList<>()).add(c);
            }
            groups.addAll(byRole.values());
        }
        public Bounds getBounds(){return new Bounds(0,0,166,family==null?122:138);}
        boolean valid(){
            if(!Features.of(plan).rules().isEmpty()){
                var roles=new LinkedHashMap<String,String>();
                chosen.forEach((c,o)->roles.put(c.key(),o.role()));
                return Features.valid(plan,roles);
            }
            for(var l:plan.limits()){
                long n=chosen.values().stream().filter(o->o.role().equals(l.role())).count();
                if(n<l.min()||n>l.max()) return false;
            }
            return true;
        }
        List<Cell> occupied(OptionalParts.Group slot){
            return slot.cells().stream().filter(c->!chosen.get(c).isAir()).toList();
        }
        void changeSlots(boolean amount,int delta){
            var slot=slots.get(group);
            var active=occupied(slot);
            int n=active.size();
            int type=active.isEmpty()?0:slot.roles().indexOf(chosen.get(active.getFirst()).role());
            if(amount) n=slot.min()+Math.floorMod(n-slot.min()+delta,slot.max()-slot.min()+1);
            else if(n==0) n=Math.min(1,slot.max());
            else type=Math.floorMod(type+delta,slot.roles().size());
            var old=new LinkedHashMap<>(chosen);
            var order=new LinkedHashSet<>(active);
            order.addAll(slot.cells());
            for(var c:order) chosen.put(c,n-->0?c.option(slot.roles().get(type)):c.airOption());
            if(!valid()) chosen.putAll(old);
        }
        void change(){
            var cells=groups.get(group);
            var first=cells.getFirst();
            int index=first.choices().indexOf(chosen.get(first));
            var old=new LinkedHashMap<>(chosen);
            for(int i=1;i<first.choices().size();i++){
                int next=(index+i)%first.choices().size();
                for(var c:cells) chosen.put(c,c.choices().get(next));
                if(valid()) return;
                chosen.putAll(old);
                for(var c:cells){
                    chosen.put(c,c.choices().get(next));
                    if(valid()) return;
                    if(!Features.of(plan).rules().isEmpty()){
                        var pref=new LinkedHashMap<String,String>();
                        old.forEach((cell,opt)->pref.put(cell.key(),opt.role()));
                        var solution=Features.complete(plan,Map.of(c.key(),chosen.get(c).role()),pref);
                        if(solution.isPresent()){
                            chosen.replaceAll((cell,opt)->cell.option(solution.get().get(cell.key())));
                            return;
                        }
                    }
                    chosen.put(c,old.get(c));
                }
            }
        }
        public boolean mouseClicked(int x,int y,int button){
            if(family!=null && y>=122){
                if(button!=0 && button!=1)return false;
                int delta=button==0?1:-1;
                int w=shape.width(),h=shape.height(),d=shape.depth();
                if(x<55)w=family.width.cycle(w,delta);
                else if(x<110)h=family.height.cycle(h,delta);
                else d=family.depth.cycle(d,delta);
                shape=family.example(w,h,d);
                rebuild(family.plan(shape));
            }
            else if(x>=125) page++;
            else if(y>=104){
                if(button==1) cumulative=!cumulative;
                else layer=Math.floorMod(layer+(x<62?-1:1),layers.size()+1);
                formed=false;
            }
            else if(y>=86){
                if(!groups.isEmpty()){
                    if(group<slots.size()&&x<105) changeSlots(x>=72,button==1?-1:1);
                    else if(button==1||x>=105) group=(group+1)%groups.size();
                    else change();
                }
            } else if(button==1){drag=pan=false;camera.reset();}
            else if(button==0 && y<12 && x<42){
                camera.preset(x/14);
            } else if(button==0 && y<12 && x>=108 && finished!=null) formed=!formed;
            else if(button==0||button==2){drag=button==0;pan=!drag;lastX=x;lastY=y;}
            return true;
        }
        public void render(GuiGraphics g,int x,int y,float dt){
            var mc=Minecraft.getInstance();
            if(drag && GLFW.glfwGetMouseButton(mc.getWindow().getWindow(),0)!=GLFW.GLFW_PRESS) drag=false;
            if(pan && GLFW.glfwGetMouseButton(mc.getWindow().getWindow(),2)!=GLFW.GLFW_PRESS) pan=false;
            if(pan){camera.panX+=x-lastX;camera.panY+=y-lastY;lastX=x;lastY=y;}
            if(drag){camera.rotate(x-lastX,y-lastY);lastX=x;lastY=y;}
            var font=mc.font;
            g.fill(0,0,PreviewCamera.WIDTH,PreviewCamera.HEIGHT,0xff142638);
            g.fill(0,86,124,102,0xff234156);
            g.fill(0,104,124,121,0xff234156);
            if(!groups.isEmpty()){
                if(group<slots.size()){
                    var slot=slots.get(group);
                    var filled=occupied(slot);
                    String name=filled.isEmpty()?"—":modelOf(chosen.get(filled.getFirst())).getBlock().getName().getString();
                    g.drawString(font,font.plainSubstrByWidth(name,67),3,90,0xff83ffe0);
                    g.drawCenteredString(font,filled.size()+" ±",88,90,0xffffcd68);
                } else {
                    var name=modelOf(chosen.get(groups.get(group).getFirst())).getBlock().getName();
                    g.drawString(font,font.plainSubstrByWidth(name.getString(),98),3,90,0xff83ffe0);
                }
                g.drawString(font,"↻",108,90,0xff83ffe0);
            }
            var label=Component.translatable("tsumultiblocks.layers",layer==0?"*":layer,layers.size());
            g.drawCenteredString(font,cumulative?Component.literal("+ ").append(label):label,62,108,0xffffcd68);
            var counts=new LinkedHashMap<Block,Integer>();
            for(var o:chosen.values()) if(!o.isAir()) counts.merge(modelOf(o).getBlock(),1,Integer::sum);
            var visible=parts.stream().filter(c->layer==0||(cumulative?c.at().getY()<=layers.get(layer-1):
                c.at().getY()==layers.get(layer-1))).toList();
            var bounds=new AABB(visible.getFirst().at());
            for(var c:visible) bounds=bounds.minmax(new AABB(c.at()));
            var center=bounds.getCenter();
            float size=(float)(camera.zoom*77/bounds.getMaxPosition().distanceTo(bounds.getMinPosition()));
            var selected=pick(visible,center,size,x,y);
            if(selected!=null) page=new ArrayList<>(counts.keySet()).indexOf(selected)/12;
            int pages=(counts.size()+11)/12;
            page%=pages;
            int k=0;
            Block hover=selected;
            for(var pair:counts.entrySet()){
                int i=k++-page*12;
                if(i<0||i>=12) continue;
                int a=127+i%2*20,b=1+i/2*18;
                var stack=new ItemStack(pair.getKey(),pair.getValue());
                g.renderItem(stack,a,b);g.renderItemDecorations(font,stack,a,b);
                if(x>=a&&x<a+16&&y>=b&&y<b+16) hover=pair.getKey();
                if(hover==pair.getKey()) g.renderOutline(a-1,b-1,18,18,0xffffff00);
                g.fill(a,b,a+4,b+2,Materials.held(pair.getKey())>=pair.getValue()?0xff46eb86:0xffff6744);
            }
            if(family!=null){
                int[] dimensions={shape.width(),shape.height(),shape.depth()};
                for(int i=0;i<3;i++){
                    g.fill(i*55,123,i*55+54,138,0xff234156);
                    g.drawCenteredString(font,"XYZ".charAt(i)+" "+dimensions[i]+" ±",i*55+27,126,0xff83ffe0);
                }
            }
            if(pages>1) g.drawCenteredString(font,(page+1)+"/"+pages,145,111,0xffffffff);
            g.flush();

            var pose=g.pose();
            // In 1.21.1 GuiGraphics scissors use absolute GUI coordinates, not the pose.
            var matrix=pose.last().pose();
            int left=Math.round(matrix.m30()), top=Math.round(matrix.m31());
            g.enableScissor(left,top,left+PreviewCamera.WIDTH,top+PreviewCamera.HEIGHT);
            pose.pushPose();
            try {
                pose.translate(62+camera.panX,42+camera.panY,200);
                pose.scale(size,-size,size);
                pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(camera.pitch));
                pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(camera.yaw));
                if(formed) finished.draw(g,plan.id());
                else for(var c:visible){
                    if(chosen.get(c).isAir()) continue;
                    var p=c.at();
                    pose.pushPose();
                    try {
                        pose.translate(p.getX()-center.x,p.getY()-center.y,center.z-p.getZ()-1);
                        var state=modelOf(chosen.get(c));
                        if(hover==null||state.is(hover)) Projection.model(pose,g.bufferSource(),state);
                        else mc.getBlockRenderer().renderSingleBlock(state,pose,g.bufferSource(),0,
                            net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
                    } finally { pose.popPose(); }
                }
                g.flush();
            } finally {
                pose.popPose();
                g.disableScissor();
            }
            if(mc.screen instanceof RecipeScreen screen && screen.getGroup(this)!=null && displayed.get()!=this)
                displayed=new WeakReference<>(this);
            pose.pushPose();pose.translate(0,0,390);
            for(int i=0;i<3;i++){
                g.fill(i*14,0,i*14+13,12,0xcc234156);
                g.drawCenteredString(font,Projection.tr("view"+i),6+i*14,2,0xffffff);
            }
            if(finished!=null) g.drawString(font,formed?"▦":"✓",110,2,0xffffff);
            pose.popPose();
            if(hover!=null){
                var tooltip=new ArrayList<Component>();
                tooltip.add(hover.getName());
                tooltip.add(Projection.tr("stock",Materials.held(hover),counts.get(hover)));
                for(var port:Features.of(plan).ports()){
                    for(var o:chosen.values()) if(!o.isAir() && port.role().equals(o.role()) && modelOf(o).is(hover)){
                        tooltip.add(Component.translatable(port.label()).append(" · ").append(Projection.tr(port.flow().name()))
                            .append(" · ").append(Projection.tr(port.face().apply(Direction.SOUTH).getName())));
                        g.renderItem(port.icon().get(),103,64);
                        break;
                    }
                }
                g.renderTooltip(font,tooltip,Optional.empty(),x,y);
            }
        }
    }
}
