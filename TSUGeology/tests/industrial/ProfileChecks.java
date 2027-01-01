package tsu.geology.sim;
import java.util.*;
import static tsu.geology.sim.Shapes.check;
import static tsu.geology.sim.Drilling.*;
public class ProfileChecks {
    public static void main(String[] args)throws Exception{
        var w=new Industrial(43,"standard",Industrial.Mode.DEEP,0,0);var s=new Sounding(w);
        for(var c:s.sheet){
            var detail=Traverse.survey(s,c);check(Arrays.equals(detail.get(12).values(),c.values()));
            for(int m=0;m<3;m++)for(boolean fine:new boolean[]{false,true}){
                var picks=Traverse.rank(fine?detail:s.sheet,c,m,fine);check(new HashSet<>(picks).size()==3);
                for(var p:picks)check(Math.abs(p.x()-c.x())<=104&&Math.abs(p.z()-c.z())<=104);
            }
        }
        check(w.cache.isEmpty());var c=Walk.choose(s,1);
        var list=Traverse.rank(Traverse.survey(s,c),c,1,true);check(list.getFirst().equals(new Site(992,192)));
        System.out.println("Profile PASS: 448 centres, no chunks. EM "+c.x()+" / "+c.z()+" -> "+list);
    }
}
