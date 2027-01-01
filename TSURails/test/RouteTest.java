import su.tactics.tsurails.Route;
import java.util.EnumSet;
import static su.tactics.tsurails.Route.Heading;
class RouteTest {
    static void expect(Heading want, Heading got){if(want!=got)throw new AssertionError(want+" != "+got);}
    public static void main(String[] args){
        var all=EnumSet.allOf(Heading.class);
        for(var h:all){
            expect(h,Route.exit(h,all,0,null));expect(h.turn(1),Route.exit(h,all,1,null));expect(h.turn(-1),Route.exit(h,all,-1,null));
            expect(h.turn(1),Route.exit(h,all,0,h.turn(1)));expect(null,Route.exit(h,all,0,h.turn(2)));
            expect(h.turn(-1),Route.exit(h,EnumSet.of(h.turn(2),h.turn(-1)),0,null));
            expect(null,Route.exit(h,EnumSet.of(h.turn(2)),0,null));
            expect(null,Route.exit(h,EnumSet.of(h.turn(-1),h.turn(1)),0,null));
        }
        System.out.println("RouteTest: 32 checks passed");
    }
}
