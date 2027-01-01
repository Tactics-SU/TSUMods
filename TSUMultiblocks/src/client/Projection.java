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

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.model.pipeline.VertexConsumerWrapper;
import su.tactics.multiblocks.api.client.Visuals;

@EventBusSubscriber(modid="tsumultiblocks",value=Dist.CLIENT)
public final class Projection {
    record Ghost(BlockPos pos,BlockState state,int left,boolean candidate) {
        ItemStack stack(){return new ItemStack(state.getBlock());}
        Component tip(){return candidate?tr("candidate",left,stack().getHoverName()):Component.translatable("tsumultiblocks.left",stack().getHoverName(),left);}
    }
    private static Multiblocks.Entry entry;
    private static BlockPos anchor;
    private static Level level;
    private static long searched;
    private static List<Ghost> ghosts=List.of();
    static boolean jade;
    @SubscribeEvent static void logout(ClientPlayerNetworkEvent.LoggingOut e){
        level=null; entry=null; pinned=false; invalidate();
    }
    static void model(PoseStack pose,MultiBufferSource out,BlockState state){
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(state,pose,out,LightTexture.FULL_BRIGHT,
            net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
    }
    private static boolean active(Multiblocks.Entry e){
        var player=Minecraft.getInstance().player;
        return player.isHolding(stack->{
            if(stack.isEmpty()) return false;
            var id=net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
            if(e.tool().test(stack)||id.toString().equals("mekanism:configurator")
                ||stack.getTags().anyMatch(t->t.location().toString().equals("c:tools/wrench"))) return true;
            for(var c:e.plan().cells()) for(var o:c.choices())
                if(!o.isAir() && stack.is(o.model().apply(Direction.SOUTH).getBlock().asItem())) return true;
            return false;
        });
    }
    private static BlockState state(BlockPos p){
        var chunk=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
        return chunk==null?null:chunk.getBlockState(p);
    }
    static boolean pinned, enabled=true;
    static int layerIndex, filter, opacity=40;
    static boolean cumulative;
    static Result report;
    static Component limits;
    static void invalidate(){
        ghosts=List.of();marks.clear();rows.clear();report=null;limits=null;variants=List.of();notes.clear();portTips.clear();faces.clear();
    }
    static Direction front;
    static List<Integer> layers=List.of();
    static final Map<Block,Materials.Row> rows=new LinkedHashMap<>();
    private static final Map<Block,List<Multiblocks.Entry>> index=new IdentityHashMap<>();
    private static int indexed;
    private static final List<Mark> marks=new ArrayList<>();
    record Mark(BlockPos pos,Component tip,Direction arrow,boolean candidate){}
    static Component tr(String id,Object... args){return Component.translatable("tsumultiblocks."+id,args);}

    static List<Multiblocks.Entry> variants=List.of();
    static Multiblocks.Entry manual;
    static boolean locked,connections;
    static List<Component> notes=new ArrayList<>();
    static final Map<BlockPos,Component> portTips=new LinkedHashMap<>();
    record Connection(Direction face,Features.Flow flow){}
    static final Map<BlockPos,Connection> faces=new LinkedHashMap<>();
    static Component name(Multiblocks.Entry e){
        return Component.translatableWithFallback(Features.of(e.plan()).name(),e.plan().id().toString());
    }
    static void cycle(){
        int next=manual==null?0:variants.indexOf(manual)+1;
        manual=next==variants.size()?null:variants.get(next);
    }
    private static void locate(Multiblocks.Entry e,BlockPos p){
        if(entry==null||!p.equals(anchor)||entry.anchor()!=e.anchor()){
            manual=null;select(e,p);
        }
    }
    private static Blueprint currentPlan;
    private static Cuboids.Shape previous;
    private static Direction previousFront;
    private static void inspect(Minecraft mc){
        variants=index.get(entry.anchor()).stream().filter(e->e.visible().test(level)).toList();
        var state=state(anchor);
        var results=new IdentityHashMap<Multiblocks.Entry,Result>();
        var matches=new IdentityHashMap<Multiblocks.Entry,Cuboids.Match>();
        Function<Multiblocks.Entry,Result> check=e->results.computeIfAbsent(e,k->{
            var orientation=k.front().apply(state);
            var family=Cuboids.of(k.plan());
            if(family==null)return Inspection.preview(level,k.plan(),anchor,orientation);
            var m=family.preview(level,anchor,orientation,k==entry && orientation==previousFront?previous:null);
            matches.put(k,m);
            return m.result();
        });
        locked=false;
        var chosen=Features.resolve(variants,e->{
            var test=Features.of(e.plan()).selected();
            boolean fixed=test!=null&&test.test(level,anchor);
            locked|=fixed;return fixed;
        },manual,e->check.apply(e).status()==Status.VALID);
        if(chosen.isEmpty()){
            notes.add(tr(locked?"conflict":"choose"));return;
        }
        select(chosen.get(),anchor);
        front=entry.front().apply(state);
        report=check.apply(entry);
        var match=matches.get(entry);
        currentPlan=match==null?entry.plan():match.plan();
        if(match!=null){
            locked=true;
            if(!match.shape().equals(previous)||front!=previousFront){
                layerIndex=0;
                layers=currentPlan.cells().stream().filter(c->c.kind()==Kind.PART).map(c->c.at().getY()).distinct().toList();
            }
            previous=match.shape();previousFront=front;
            notes.add(Component.literal(previous.dimensions()));
        }
        if(variants.size()>1) notes.add(name(entry));
        if(report.status()==Status.UNLOADED){notes.add(tr("unloaded"));return;}
        if(Features.of(entry.plan()).status()!=null) notes.add(tr(report.status()==Status.VALID?"assembled":"incomplete"));
        prepare(mc);
        var provider=Features.of(entry.plan()).status();
        if(provider!=null) notes.addAll(provider.read(level,anchor,report));
    }
    private static void select(Multiblocks.Entry next, BlockPos p){
        if(entry!=next || !p.equals(anchor)){
            previous=null;
            layerIndex=0;
            layers=next.plan().cells().stream().filter(c->c.kind()==Kind.PART)
                .map(c->c.at().getY()).distinct().toList();
        }
        entry=next;anchor=p.immutable();
    }
    private static double range(int base){
        if(previous==null)return base;
        double w=previous.width(),h=previous.height(),d=previous.depth();
        return Math.max(base,Math.sqrt(w*w+h*h+d*d)+5);
    }
    private static boolean find(Minecraft mc, Vec3 eye){
        if(indexed!=Multiblocks.entries().size()){
            index.clear();
            for(var e:Multiblocks.entries()) index.computeIfAbsent(e.anchor(),b->new ArrayList<>()).add(e);
            indexed=Multiblocks.entries().size();
        }
        if(entry!=null){
            var s=state(anchor);
            if(pinned && s==null) return false;
            if(s==null||!s.is(entry.anchor())||!entry.visible().test(level)){entry=null;pinned=false;}
            else if(pinned) return anchor.closerToCenterThan(eye,range(24));
            else if(!anchor.closerToCenterThan(eye,range(9))) entry=null;
        }
        if(mc.hitResult instanceof BlockHitResult h && h.getType()==HitResult.Type.BLOCK){
            var s=state(h.getBlockPos());
            if(s!=null) for(var e:index.getOrDefault(s.getBlock(),List.of()))
                if(e.visible().test(level)){locate(e,h.getBlockPos());return true;}
        }
        if(entry!=null && index.get(entry.anchor()).stream().anyMatch(e->e.visible().test(level)&&active(e))) return true;
        if(searched==level.getGameTime()/5) return false;
        searched=level.getGameTime()/5;
        var eligible=new IdentityHashMap<Block,Multiblocks.Entry>();
        for(var e:Multiblocks.entries()) if(e.visible().test(level)&&active(e)) eligible.putIfAbsent(e.anchor(),e);
        if(eligible.isEmpty()) return false;
        var center=mc.player.blockPosition();
        double best=49;
        for(var p:BlockPos.betweenClosed(center.offset(-6,-5,-6),center.offset(6,5,6))){
            double d=p.distToCenterSqr(eye);
            if(d>=best) continue;
            var s=state(p);
            var e=s==null?null:eligible.get(s.getBlock());
            if(e!=null){locate(e,p);best=d;}
        }
        return best<49;
    }
    static boolean shown(int y){
        return layerIndex==0 || (cumulative?y<=layers.get(layerIndex-1):y==layers.get(layerIndex-1));
    }
    @SubscribeEvent static void tick(ClientTickEvent.Post event){
        var mc=Minecraft.getInstance();
        if(level!=mc.level){level=mc.level;entry=null;pinned=false;searched=Long.MIN_VALUE;}
        if(mc.screen instanceof GuideScreen) return;
        invalidate();
        if(level==null||mc.player==null||mc.player.isSpectator()||mc.screen!=null) return;
        if(enabled && find(mc,mc.player.getEyePosition())){
            inspect(mc);
        }
        if(GuideScreen.Keys.OPEN.consumeClick()) mc.setScreen(new GuideScreen());
    }
    static Ghost focus(){
        var mc=Minecraft.getInstance();
        if(!enabled||ghosts.isEmpty()||mc.level!=level||mc.player==null||mc.screen!=null||mc.options.hideGui||
                mc.player.isSpectator()||state(anchor)==null||!state(anchor).is(entry.anchor())) return null;
        var eye=mc.player.getEyePosition();
        var end=eye.add(mc.player.getLookAngle().scale(mc.player.blockInteractionRange()));
        double best=mc.hitResult!=null&&mc.hitResult.getType()!=HitResult.Type.MISS?
            mc.hitResult.getLocation().distanceToSqr(eye):Double.MAX_VALUE;
        Ghost found=null;
        for(var g:ghosts){
            var hit=new AABB(g.pos).clip(eye,end);
            if(hit.isEmpty()) continue;
            double d=eye.distanceToSqr(hit.get());
            if(d<best&&state(g.pos)!=null&&(g.candidate?state(g.pos).isAir():state(g.pos).canBeReplaced())){best=d;found=g;}
        }
        return found;
    }
    @SubscribeEvent static void pick(ClientTickEvent.Pre e){
        var mc=Minecraft.getInstance();
        var g=focus();
        if(g==null||mc.gameMode==null) return;
        while(mc.options.keyPickItem.consumeClick()){
            var inv=mc.player.getInventory();
            var stack=g.stack();
            if(stack.isEmpty()) continue;
            int slot=inv.findSlotMatchingItem(stack);
            if(mc.player.getAbilities().instabuild){
                inv.setPickedItem(stack);
                mc.gameMode.handleCreativeModeItemAdd(mc.player.getMainHandItem(),36+inv.selected);
            } else if(slot>=0){
                if(slot<9) inv.selected=slot;
                else mc.gameMode.handlePickItem(slot);
            }
        }
    }
    private static void prepare(Minecraft mc){
        var plan=currentPlan;
        var profile=Features.of(plan);
        // Include blocked cells in the proposed bill, never in the pickable ghost set.
        var choices=Suggestions.choose(plan,report,d->!profile.rules().isEmpty()||d.actual().canBeReplaced(),
            o->mc.player.isHolding(o.model().apply(front).getBlock().asItem()));
        boolean unresolved=!profile.rules().isEmpty() && choices.isEmpty() &&
            report.details().stream().anyMatch(d->d.cell().kind()==Kind.PART&&d.cell().airOption()==null&&d.match()==null);
        var ruleIssues=report.issues().stream().filter(i->i.error()==Inspection.Error.RULE).toList();
        for(var i:ruleIssues) notes.add(Component.translatable(i.role()));
        if(unresolved) notes.add(tr("unresolved"));
        var targets=new LinkedHashMap<BlockPos,BlockState>();
        var missing=new HashMap<Block,Integer>();
        var faults=new HashMap<BlockPos,Issue>();
        for(var i:report.issues()) if(i.pos()!=null) faults.put(i.pos(),i);
        var deficits=new LinkedHashMap<String,Integer>();
        for(var limit:plan.limits()){
            int installed=report.positions(limit.role()).size();
            var sample=plan.cells().stream().map(c->c.option(limit.role())).filter(Objects::nonNull).findFirst();
            if(sample.isPresent()){
                var label=sample.get().model().apply(front).getBlock().getName();
                var summary=tr("quota",label,installed,limit.min(),limit.max());
                limits=limits==null?summary:limits.copy().append("; ").append(summary);
            }
            int need=limit.min()-installed;
            for(var o:choices.values()) if(o.role().equals(limit.role())) need--;
            if(need>0) deficits.put(limit.role(),need);
        }
        var replacements=Materials.replacements(report,choices,deficits);
        var groups=OptionalParts.groups(plan);
        var candidates=new ArrayList<Ghost>();
        if(!groups.isEmpty()){
            var details=new HashMap<String,Detail>();
            for(var d:report.details()) details.put(d.cell().key(),d);
            for(var group:groups){
                var hint=group.hint(details,o->mc.player.isHolding(o.model().apply(front).getBlock().asItem()));
                if(hint.role()==null) continue;
                var state=group.cells().getFirst().option(hint.role()).model().apply(front);
                for(int n=0;n<hint.need();n++) Materials.add(rows,state.getBlock(),false);
                for(var d:hint.candidates()) if(shown(d.cell().at().getY()) && filter!=2){
                    var model=d.cell().option(hint.role()).model().apply(front);
                    candidates.add(new Ghost(d.pos(),model,hint.need(),true));
                    marks.add(new Mark(d.pos(),tr("candidate",hint.need(),model.getBlock().getName()),null,true));
                }
            }
        }
        for(var d:report.details()){
            var c=d.cell();
            var pos=d.pos();
            var fault=faults.get(pos);
            boolean visible=shown(c.kind()==Kind.SUPPORT?plan.origin().getY():c.at().getY());
            if(c.kind()==Kind.PART){
                if(c.airOption()!=null){
                    if(d.match()==null){
                        if(visible && filter!=1) marks.add(new Mark(pos,tr("clear"),null,false));
                    } else if(!d.match().isAir()){
                        Materials.add(rows,d.actual().getBlock(),true);
                        if(visible && filter!=1) for(var issue:ruleIssues) for(var rule:profile.rules())
                            if(rule.translationKey().equals(issue.role()) && rule.cells().contains(c.key()))
                                marks.add(new Mark(pos,Component.translatable(issue.role()),null,false));
                    }
                    continue;
                }
                var actual=d.match()!=null?d.match():choices.get(pos);
                if(actual!=null && visible && connections){
                    var port=profile.port(actual.role());
                    if(port!=null){
                        var face=port.face().apply(front);
                        faces.put(pos,new Connection(face,port.flow()));
                        portTips.put(pos,Component.translatable(port.label()).append(" · ")
                            .append(tr(port.flow().name())).append(" · ").append(tr(face.getName())));
                    }
                }
                for(var issue:ruleIssues) if(visible && filter!=1)
                    for(var rule:profile.rules()) if(rule.translationKey().equals(issue.role()) &&
                        (rule.cells().isEmpty()||rule.cells().contains(c.key())))
                            marks.add(new Mark(pos,Component.translatable(issue.role()),null,false));
                if(unresolved && d.match()==null){
                    if(visible && filter!=1) marks.add(new Mark(pos,tr("unresolved"),null,false));
                    continue;
                }
                var replacement=replacements.get(pos);
                var choice=replacement!=null?replacement:choices.get(pos);
                if(d.match()!=null && fault==null){
                    if(replacement!=null) Materials.add(rows,replacement.model().apply(front).getBlock(),false);
                    else Materials.add(rows,d.actual().getBlock(),true);
                }
                else {
                    if(choice==null) choice=c.choices().stream().filter(o->plan.limits().stream()
                        .noneMatch(l->l.role().equals(o.role()))).findFirst().orElse(c.choices().getFirst());
                    var expected=choice.model().apply(front);
                    boolean rotate=canRotate(d.actual(),expected,choice);
                    Materials.add(rows,expected.getBlock(),rotate);
                    if(d.actual().canBeReplaced() && choices.containsKey(pos)){
                        missing.merge(expected.getBlock(),1,Integer::sum);
                        if(visible && filter!=2) targets.put(pos,expected);
                        continue;
                    }
                    if(visible && filter!=1){
                        var dir=rotate?direction(expected):null;
                        var tip=rotate?tr("rotate",tr(dir.getName())):fault!=null && fault.error()==Inspection.Error.TOO_MANY?
                            tr("excess",d.actual().getBlock().getName()):tr("replace",expected.getBlock().getName());
                        var custom=Visuals.explain(plan.id(),d,front);
                        marks.add(new Mark(pos,custom==null?tip:custom,dir,false));
                    }
                }
                if(visible && filter!=1) for(var pair:deficits.entrySet()){
                    var opt=c.option(pair.getKey());
                    if(opt!=null && d.match()!=opt)
                        marks.add(new Mark(pos,tr("candidate",pair.getValue(),opt.model().apply(front).getBlock().getName()),null,true));
                }
            } else if(visible && filter!=1 && fault!=null)
                marks.add(new Mark(pos,tr(c.kind()==Kind.AIR?"clear":"support"),null,false));
        }
        if(unresolved || ruleIssues.stream().anyMatch(i->groups.stream().noneMatch(g->g.message().equals(i.role())))) rows.clear();
        targets.forEach((p,state)->candidates.add(new Ghost(p,state,missing.get(state.getBlock()),false)));
        ghosts=List.copyOf(candidates);
    }
    static boolean canRotate(BlockState actual,BlockState expected,Option choice){
        if(!actual.is(expected.getBlock())) return false;
        for(var p:actual.getProperties()){
            if(p.getName().equals("facing") && p instanceof net.minecraft.world.level.block.state.properties.DirectionProperty dir
                    && actual.getValue(dir)!=expected.getValue(dir))
                return choice.matches().test(actual.setValue(dir,expected.getValue(dir)),front);
        }
        return false;
    }
    static Direction direction(BlockState s){
        for(var p:s.getProperties()) if(p.getName().equals("facing") && s.getValue(p) instanceof Direction d) return d;
        return null;
    }
    static Component problem(BlockPos pos){
        for(var m:marks) if(m.pos.equals(pos)) return m.tip;
        return portTips.get(pos);
    }
    static boolean isAnchor(BlockPos pos){return report!=null&&pos.equals(anchor);}
    @SubscribeEvent static void hud(RenderGuiEvent.Post e){
        var mc=Minecraft.getInstance();
        if(mc.screen!=null||mc.options.hideGui||level!=mc.level) return;
        if(!notes.isEmpty() && (report==null||!jade&&mc.hitResult instanceof BlockHitResult hit&&isAnchor(hit.getBlockPos())))
            e.getGuiGraphics().drawCenteredString(mc.font,notes.getFirst(),e.getGuiGraphics().guiWidth()/2,
                e.getGuiGraphics().guiHeight()-80,0xffffdc82);
        if(report==null) return;
        Component msg=report.status()==Status.UNLOADED?tr("unloaded"):null;
        if(!jade){
            var g=focus();
            if(g!=null) msg=portTips.getOrDefault(g.pos(),g.tip());
            else if(mc.hitResult instanceof BlockHitResult h) msg=problem(h.getBlockPos());
        }

        if(msg!=null) e.getGuiGraphics().drawCenteredString(mc.font,msg,e.getGuiGraphics().guiWidth()/2,
            e.getGuiGraphics().guiHeight()-66,0xffffdc82);
    }
    @SubscribeEvent static void render(RenderLevelStageEvent e){
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var mc=Minecraft.getInstance();
        if(report==null||!enabled||level!=mc.level||mc.screen!=null||mc.options.hideGui||report.status()==Status.UNLOADED) return;
        var eye=e.getCamera().getPosition();
        var pose=e.getPoseStack();
        var out=mc.renderBuffers().bufferSource();
        pose.pushPose();
        pose.translate(-eye.x,-eye.y,-eye.z);
        if(connections && !faces.isEmpty()){
            var lines=out.getBuffer(RenderType.lines());
            faces.forEach((p,connection)->{
                var face=connection.face();
                var dir=Vec3.atLowerCornerOf(face.getNormal());
                var a=p.getCenter().add(dir.scale(.51));
                var b=a.add(dir.scale(.46));
                LevelRenderer.renderLineBox(pose,lines,new AABB(p).inflate(.012),.3f,.6f,1,1);
                line(pose,lines,a,b);
                var side=face.getAxis().isVertical()?new Vec3(.12,0,0):new Vec3(0,.12,0);
                for(int sign:new int[]{-1,1}){
                    var mid=a.add(dir.scale(.23)).add(side.scale(sign));
                    if(connection.flow()!=Features.Flow.OUT) line(pose,lines,mid,a);
                    if(connection.flow()!=Features.Flow.IN) line(pose,lines,mid,b);
                }
            });
            out.endBatch(RenderType.lines());
        }
        if(report.status()==Status.VALID){
            var hook=Visuals.get(entry.plan().id());
            pose.translate(anchor.getX(),anchor.getY(),anchor.getZ());
            if(hook!=null) hook.draw(mc.level,anchor,front,pose,out,e.getPartialTick().getGameTimeDeltaPartialTick(false));
            pose.popPose();
            return;
        }
        var layer=Sheets.translucentCullBlockSheet();
        MultiBufferSource transparent=ignored->new VertexConsumerWrapper(out.getBuffer(layer)){
            @Override public VertexConsumer setColor(int r,int g,int b,int a){super.setColor(r,g,b,opacity*255/100);return this;}
        };
        for(var g:ghosts){
            if(g.candidate) continue; // interchangeable positions use yellow frames, not required ghosts
            var p=g.pos();
            pose.pushPose();pose.translate(p.getX(),p.getY(),p.getZ());model(pose,transparent,g.state());pose.popPose();
            box(pose,out,p,false);
        }
        for(var m:marks){
            var p=m.pos;
            if(m.candidate) LevelRenderer.renderLineBox(pose,out.getBuffer(RenderType.lines()),new AABB(p).inflate(.02),1,1,.1f,.9f);
            else if(m.arrow!=null){
                var lines=out.getBuffer(RenderType.lines());
                LevelRenderer.renderLineBox(pose,lines,new AABB(p).inflate(.01),1,.55f,0,1);
                var dir=Vec3.atLowerCornerOf(m.arrow.getNormal());
                var start=p.getCenter().add(dir.scale(.51));
                var tip=start.add(dir.scale(.5));
                var side=m.arrow.getAxis().isVertical()?new Vec3(.15,0,0):new Vec3(0,.15,0);
                line(pose,lines,start,tip);
                for(int sign:new int[]{-1,1}) line(pose,lines,tip,tip.subtract(dir.scale(.16)).add(side.scale(sign)));
            } else {
                box(pose,out,p,true);
                if(m.tip.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t && t.getKey().equals("tsumultiblocks.clear")) for(int n=1;n<5;n++){
                    var a=new Vec3(p.getX(),p.getY()+n*.2,p.getZ());
                    line(pose,out.getBuffer(RenderType.lines()),a.add(-.01,0,-.01),a.add(1.01,0,-.01));
                    line(pose,out.getBuffer(RenderType.lines()),a.add(-.01,0,1.01),a.add(1.01,0,1.01));
                }
            }
        }
        pose.popPose();out.endBatch(layer);out.endBatch(RenderType.lines());
    }
    static void line(PoseStack pose,VertexConsumer lines,Vec3 a,Vec3 b){
        var n=b.subtract(a).normalize();
        for(var p:new Vec3[]{a,b}) lines.addVertex(pose.last(),(float)p.x,(float)p.y,(float)p.z)
            .setColor(255,140,0,255).setNormal(pose.last(),(float)n.x,(float)n.y,(float)n.z);
    }
    static void box(PoseStack pose,MultiBufferSource out,BlockPos p,boolean bad){
        LevelRenderer.renderLineBox(pose,out.getBuffer(RenderType.lines()),new AABB(p).inflate(.006),
            bad?1:.15f,bad?.18f:1,bad?.12f:.86f,.85f);
    }
}
