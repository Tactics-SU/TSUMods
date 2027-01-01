package su.tactics.engineering;

import java.util.*;
import java.util.stream.Collectors;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import su.tactics.engineering.api.FixedLayout.Origin;
import su.tactics.multiblocks.api.*;
import su.tactics.multiblocks.api.Blueprint.Cell;
import static su.tactics.engineering.api.PowerPayment.*;

public class CenterTest {
    static List<Cell> slots(Blueprint b,String role){
        return b.cells().stream().filter(c->c.option(role)!=null).toList();
    }
    static void payments(){
        var ledger=new Payments();
        var a=BlockPos.ZERO; var b=a.above();
        var actor=new Object(); var input=new Object();
        int[] fe={8};
        java.util.function.IntConsumer debit=n->fe[0]=n;
        assert ledger.charge(0,a,actor,b,input,8,fe[0],n->{
            fe[0]=n;
            assert ledger.charge(0,a,actor,b,input,8,n,debit)==PAID;
        })==PAID;
        assert ledger.conflict(0,a,actor,b,new Object());
        assert !ledger.conflict(1,a,actor,b,new Object());
        assert ledger.charge(0,a,actor,b,input,8,fe[0],debit)==PAID && fe[0]==0;
        assert ledger.charge(0,a,actor,b,input,8,fe[0],debit)==PAID;
        assert ledger.charge(0,a,actor,b,input,1,fe[0],debit)==CONFLICT;
        assert ledger.charge(0,a,actor,b,new Object(),8,fe[0],debit)==CONFLICT;
        assert ledger.charge(0,a,new Object(),b,input,8,fe[0],debit)==CONFLICT;
        assert ledger.charge(0,a,actor,b.above(),new Object(),8,fe[0],debit)==CONFLICT;
        assert ledger.charge(0,a.below(),new Object(),b,input,8,fe[0],debit)==CONFLICT;
        fe[0]=7;
        assert ledger.charge(1,a,actor,b,input,8,fe[0],debit)==INSUFFICIENT && fe[0]==7;
        fe[0]=16;
        assert ledger.charge(1,a,actor,b,input,8,fe[0],debit)==INSUFFICIENT && fe[0]==16;
        assert ledger.charge(2,a,actor,b,input,8,fe[0],debit)==PAID && fe[0]==8;
        assert ledger.charge(2,a,actor,b,input,8,fe[0],debit)==PAID && fe[0]==8;
    }
    // Try placing a second shell at every displacement permitted by two
    // sockets on the same outward face. A wall must collide with required air.
    static void exclusive(Blueprint b,String role){
        var shell=b.cells().stream().filter(c->c.kind()==Blueprint.Kind.PART && c.airOption()==null)
            .map(Cell::at).collect(Collectors.toSet());
        var gap=b.cells().stream().filter(c->c.kind()==Blueprint.Kind.AIR).map(Cell::at).toList();
        var positions=slots(b,role);
        for(var a:positions)for(var other:positions){
            if(a==other)continue;
            if(role.equals("fe") && CenterPattern.normal(a.at(),Direction.SOUTH)!=
                CenterPattern.normal(other.at(),Direction.SOUTH))continue;
            var shift=a.at().subtract(other.at());
            assert gap.stream().anyMatch(p->shell.contains(p.offset(shift))):shift;
        }
    }

    public static void main(String[] args){
        payments();
        int pairs=0, shells=0, floors=0;
        var offsets=Machines.offsets();
        assert offsets.size()==65;
        for(var o:Origin.values()){
            if(o==Origin.LEGACY)continue;
            var b=CenterPattern.template(ResourceLocation.parse("test:"+o.getSerializedName()),()->null,()->null,o);
            var expected=new BlockPos(o.name().endsWith("LEFT")?2:3,o.name().startsWith("LOWER")?1:2,0);
            assert b.origin().equals(expected) && b.cells().size()==144;
            assert b.cells().stream().filter(c->c.kind()==Blueprint.Kind.AIR).count()==24;
            exclusive(b,"fe");
            exclusive(b,"data");
            var core=slots(b,"section");
            var keys=core.stream().map(Cell::key).collect(Collectors.toSet());
            assert keys.size()==8 && slots(b,"data").size()==4 && slots(b,"fe").size()==47;
            var rule=Features.Rule.count("test:sections",keys,Set.of("section"),1,8);
            Features.register(new Multiblocks.Entry(b,null,null,null,null,null),
                new Features.Profile("test",List.of(rule),List.of(),null,null));
            var roles=new HashMap<String,String>();
            for(var c:b.cells())if(c.kind()==Blueprint.Kind.PART)roles.put(c.key(),c.choices().getFirst().role());
            assert Features.valid(b,roles);
            assert Collections.frequency(roles.values(),"casing")==78;
            assert Collections.frequency(roles.values(),"glass")==31;
            assert Collections.frequency(roles.values(),"section")==2;
            for(var c:core)assert roles.get(c.key()).equals(c.at().getY()==1 && c.at().getZ()==3?"section":"empty");
            for(int mask=0;mask<256;mask++){
                for(int i=0;i<8;i++)roles.put(core.get(i).key(),(mask&(1<<i))==0?"empty":"section");
                assert Features.valid(b,roles)==(mask!=0);
            }
            for(var front:Direction.Plane.HORIZONTAL){
                var shell=b.cells().stream().map(c->b.world(BlockPos.ZERO,front,c)).collect(Collectors.toSet());
                assert shell.size()==144;
                for(var d:slots(b,"data")){
                    var port=b.world(BlockPos.ZERO,front,d);
                    assert offsets.contains(BlockPos.ZERO.subtract(port));
                    assert d.at().getY()==3 && Math.abs(2*d.at().getX()-5)==1 && Math.abs(2*d.at().getZ()-5)==1;
                    pairs++;
                    for(var energy:slots(b,"fe")){
                        var p=b.world(BlockPos.ZERO,front,energy);
                        var n=CenterPattern.normal(energy.at(),front);
                        assert !shell.contains(p.relative(n)) && shell.contains(p.relative(n.getOpposite()));
                        if(n==Direction.DOWN)floors++;
                        for(var c:slots(b,"data"))roles.put(c.key(),c==d?"data":"casing");
                        for(var c:slots(b,"fe"))roles.put(c.key(),c==energy?"fe":c.at().getY()==0?"casing":"glass");
                        assert Features.valid(b,roles);
                        shells++;
                    }
                }
            }
        }
        assert pairs==64 && shells==3008 && floors==1024;
        System.out.println("Center PASS: 64 pairs, 3008 shells, 1024 floor, 1984 wall, 256 masks per origin, payment replay");
    }
}
