package su.tactics.frontier;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

public final class SceneTest {
    public static void main(String[] args) {
        var s=new Scene<Integer>();
        var order=new Scene.Order<>(0,15,List.of(20),50);
        var id=UUID.randomUUID();
        var calls=new AtomicInteger();
        var reply=new Scene.Reply(true,id,"scheduled");
        assert !s.pulse(true,20,1,()->reply);
        assert s.arm(order) && !s.arm(order);
        assert !s.pulse(false,20,2,()->reply) && !s.pulse(true,19,3,()->reply);
        assert s.pulse(true,20,4,()->{
            calls.incrementAndGet();
            assert !s.pulse(true,20,4,()->reply) && !s.reset() && !s.arm(order);
            return reply;
        });
        for(int i=1;i<=200;i++) assert !s.pulse(true,20,4+40*i,()->{calls.incrementAndGet();return reply;});
        assert calls.get()==1 && s.phase()==Scene.Phase.ACCEPTED && s.status().contains(id.toString());
        assert !s.arm(order) && s.reset() && s.arm(order);
        assert s.pulse(true,20,9000,()->new Scene.Reply(false,id,"refused"));
        assert s.phase()==Scene.Phase.REFUSED && s.status().contains(id.toString());
        assert !s.pulse(true,20,9040,()->reply) && !s.arm(order);
        assert s.reset() && s.arm(order);
        try { s.pulse(true,20,9100,()->{throw new IllegalStateException("test");});throw new AssertionError(); }
        catch(IllegalStateException expected){assert expected.getMessage().equals("test");}
        assert s.phase()==Scene.Phase.UNKNOWN && !s.pulse(true,20,9140,()->reply);
        assert s.reset() && s.arm(order) && s.pulse(true,20,9200,()->new Scene.Reply(true,null,"incomplete"));
        assert s.phase()==Scene.Phase.UNKNOWN && !s.arm(order);
        assert s.reset() && s.arm(order) && s.reset() && !s.pulse(true,20,9300,()->reply);
        for(int size : new int[]{50,75,100,150,200}) {
            assert s.arm(new Scene.Order<>(0,15,List.of(20),size));
            assert s.pulse(true,20,9400,()->{assert s.order().size()==size;return reply;});
            assert !s.pulse(true,20,9440,()->reply) && s.reset();
        }
        for(int size : new int[]{1,74,76,149,151,201}) {
            try {new Scene.Order<>(0,1,List.of(2),size);throw new AssertionError();}catch(IllegalArgumentException expected){}
        }
        for (int first : List.of(-678,-683,-673)) {
            var fresh = new Scene<Integer>();
            assert fresh.arm(new Scene.Order<>(-600,-677,List.of(-678,-683,-673),200));
            assert !fresh.pulse(false,first,1,()->reply) && !fresh.pulse(true,-679,2,()->reply);
            assert fresh.pulse(true,first,3,()->reply);
            for (int z : List.of(-678,-683,-673)) assert !fresh.pulse(true,z,3,()->reply);
            assert fresh.status().contains("attempts=1") && fresh.phase()==Scene.Phase.ACCEPTED;
            assert fresh.reset() && !fresh.pulse(true,first,4,()->reply);
        }
        System.out.println("Three GS triggers: first wins, one mixed 200 per arm PASS");
        System.out.println("Scene PASS: off, duplicate arm, dimension/source, reentrant, 200 repeats, rejection with ID, exception, missing ID, reset, invalid size");
    }
}
