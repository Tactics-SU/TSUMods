package tsu.geology.mod;
import static tsu.geology.mod.Physics.*;
class Checks {
    public static void main(String[] args)throws Exception{
        var b=new Basin(null,42,false);var f=new Physics(b);
        var a=new Setup(Method.GR,256,16,24,Band.ALL,1,Scale.TANH);
        var j=new Station(f,b.home,a,90,90,240,640,20,0);
        var k=new Station(f,b.home.move(100,50),a,0,360,240,640,20,0);
        k.advance(30);j.advance(30);j.paused=true;int n=j.cursor;k.advance(210);j.advance(30);
        assert n>0&&n==j.cursor&&!j.done()&&k.done()&&k.cost()==153600;
        j.paused=false;j.advance(30);assert j.done()&&j.cost()==38400;
        assert j.order.stream().allMatch(p->p.x()>=Math.abs(p.z()));
        assert Double.isNaN(j.sheet.value(b.home.move(-8,0),true,false,null));
        var p=b.bodies.stream().map(l->new Basin.Point(l.site.x(),l.site.z())).filter(b::inside).filter(q->Drilling.drill(f,q).ores().size()>12).findFirst().orElseThrow();
        var c=Drilling.drill(f,p);var old=new Station(f,p,a,0,360,240,640,20,0);old.advance(240);
        var initial=old.sheet.samples.get(p);int n0=c.ores().size();
        f.cuts.add(new Cut(p,64,(c.ores().firstKey()+c.ores().lastKey())/2));
        int n1=Drilling.drill(f,p).ores().size();assert n1>0&&n1<n0;
        var partial=f.measure(p,a);assert partial.raw()!=initial.raw();
        f.cuts.add(new Cut(p,384,-64));assert Drilling.drill(f,p).ores().isEmpty();
        var after=f.measure(p,a);assert Math.abs(after.raw())<Math.abs(partial.raw());
        assert c.ores().size()==n0&&old.sheet.samples.get(p).equals(initial);
        System.out.println("stations PASS; drill "+n0+" / "+n1+" / 0, GR "+initial.raw()+" / "+partial.raw()+" / "+after.raw());
    }
}
