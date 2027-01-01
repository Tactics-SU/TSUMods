package su.tactics.multiblocks.api;

import static su.tactics.multiblocks.api.AssemblyFeedback.Change.*;
import static su.tactics.multiblocks.api.Inspection.Status.*;
import su.tactics.multiblocks.api.AssemblyFeedback.History;

final class FeedbackChecks {
    static void run(){
        var h=new History();
        assert h.observe(0,VALID)==NONE;
        assert h.observe(1,INVALID)==STOP;
        assert h.removed(1)==NONE;
        assert h.observe(2,VALID)==NONE;
        for(int tick=3;tick<=100;tick++) assert h.observe(tick,VALID)==NONE;
        assert h.observe(101,UNLOADED)==NONE;
        assert h.observe(102,INVALID)==NONE;
        assert h.observe(103,VALID)==START;
        assert h.observe(103,VALID)==NONE;
        assert h.observe(104,INVALID)==STOP;
        assert h.observe(107,VALID)==NONE;
        assert h.observe(109,INVALID)==NONE;
        assert h.observe(110,VALID)==START;
        assert h.removed(112)==NONE;
        assert h.removed(112)==NONE;
        for(int delay=0;delay<=2;delay++){
            var be=new History();
            be.placed(10);
            assert be.observe(10+delay,VALID)==(delay<2?START:NONE);
            assert be.removed(10+delay)==STOP;
            assert be.removed(10+delay)==NONE;
        }
        h.placed(200);
        assert h.observe(200,UNLOADED)==NONE;
        assert h.observe(201,VALID)==NONE;
        assert h.removed(202)==STOP;
        h.placed(300);
        assert h.observe(301,INVALID)==NONE;
        assert h.observe(302,VALID)==START;
        assert h.observe(303,UNLOADED)==NONE;
        assert h.removed(303)==NONE;
        assert new History().observe(304,VALID)==NONE;
        System.out.println("PASS: assembly feedback: placement, transitions, unknown, gaps, reload, removal");
    }
}
