package su.tactics.drones;
import java.util.UUID;
import su.tactics.drones.api.DroneOrders;
public class Check {
    public static void main(String[] args) {
        var a=UUID.randomUUID();
        var b=UUID.randomUUID();
        var r=new Reservations<String>();
        var first=r.tryClaim("one",a,1,1);
        assert first!=null && r.taken("one");
        assert r.tryClaim("one",b,1,8)==null;
        assert r.tryClaim("two",a,1,1)==null;
        var second=r.tryClaim("two",a,1,2);
        assert second!=null;
        assert r.tryClaim("three",b,1,1)!=null;
        first.release();
        assert !r.taken("one");
        assert r.tryClaim("one",a,1,1)==null;
        second.release();
        assert r.tryClaim("one",a,1,1)!=null;
        first.release();
        assert r.taken("one");
        DroneOrders.Result result=new DroneOrders.Accepted(7);
        assert result instanceof DroneOrders.Accepted ok && ok.jobId()==7;
        System.out.println("PASS: reservations across pilots, scarce slots, recall, repeated release, API result");
    }
}
