package tsu.geology.mod;

import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import tsu.geology.mod.api.CoreSample;

/** A collar is a point, never a coverage radius. Fill = intersection, bar = known stop. */
final class WellMap {
    static boolean ore(CoreSample c){return c.intervals().stream().anyMatch(a->a.material().startsWith("+"));}
    static CoreSample nearest(FieldLayer.Camera cam,List<CoreSample> wells,double x,double y){
        CoreSample found=null;double best=7;
        for(var c:wells){
            double d=Math.hypot(cam.px(c.collar().getX())-x,cam.py(c.collar().getZ())-y);
            if(d<=best){found=c;best=d;}
        }
        return found;
    }
    static String draw(GuiGraphics g,FieldLayer.Camera cam,List<CoreSample> wells,int mx,int my){
        for(var c:wells){
            int x=cam.px(c.collar().getX()),y=cam.py(c.collar().getZ());if(!cam.contains(x,y))continue;
            int ink=ore(c)?0xff61ffc3:0xfff8d58c;
            g.fill(x-4,y-4,x+5,y+5,0xff0f1c26);g.renderOutline(x-3,y-3,7,7,ink);
            if(ore(c))g.fill(x-1,y-1,x+2,y+2,ink);
            if(c.bottom())g.fill(x-4,y+4,x+5,y+6,ink);
        }
        var c=nearest(cam,wells,mx,my);
        return c==null?"":c.collar().getX()+" / "+c.collar().getZ()+" · 0…"+c.lastDepth()+" м · "+(ore(c)?"есть руда":"руда не отмечена")+(c.bottom()?" · упор":" · ниже ?");
    }
}
