package tsu.geology.sim;
import javax.swing.*;
import java.util.Arrays;
import static tsu.geology.sim.Shapes.check;
import static tsu.geology.sim.Drilling.*;

public class DrillViews {
    static void run(boolean gui)throws Exception{
        var frame=gui?IndustrialApp.window():null;
        try{
            var app=gui?(IndustrialApp)frame.getContentPane():new IndustrialApp();if(!gui)app.setSize(979,678);
            app.seed.setText("43");app.reset();var f=app.field;var panel=app.drill;
            f.copied=true;f.goal=Walk.choose(app.sounding,1);f.layer.setSelectedIndex(1);
            var c=f.goal;check(Arrays.equals(c.values(),Traverse.survey(app.sounding,c).get(12).values()));
            f.walkTo(c.x(),c.z());app.pages.setSelectedComponent(panel);panel.place();panel.toggle();panel.step();
            app.pages.setSelectedComponent(f);check(panel.rig.current.state==State.PAUSE&&!panel.timer.isRunning());
            app.pages.setSelectedComponent(panel);panel.speed.setSelectedItem(60);panel.toggle();
            while(panel.timer.isRunning())panel.step();check(panel.rig.current.metres==81);Views.shot(app,"short-core");
            for(int i=0;i<3;i++){
                app.pages.setSelectedComponent(f);Views.button(f,"Уточнить").doClick();
                if(i==0)Views.shot(app,"refine");
                Views.button(f,"К буровой").doClick();check(!panel.start.isEnabled());
                Views.button(panel,"Установить здесь").doClick();check(panel.start.isEnabled());
                panel.rig.power=40000;panel.depth.setValue(160);panel.toggle();while(panel.timer.isRunning())panel.step();
                var h=panel.rig.current;check(h.state==State.BOTTOM);System.out.println(h+" "+h.snapshot(0).positive());
            }
            check(panel.rig.holes.size()>=3);panel.guess.doClick();panel.zoom.setValue(3);
            Views.shot(app,"cores");check(panel.section.data.size()==panel.rig.holes.size());
            panel.wells.setSelectedIndex(0);check(panel.text.getText().contains("пауза"));
            Views.button(panel,"К устью").doClick();check(panel.rig.current.metres==81&&panel.start.isEnabled());
            panel.rig.power=40000;panel.start.doClick();while(panel.timer.isRunning())panel.step();
            check(panel.rig.current.state==State.BOTTOM&&panel.rig.holes.size()==4);
            app.reset();check(app.drill.rig.holes.isEmpty());System.out.println("DrillViews PASS gui="+gui+" size="+app.getSize());
        }finally{if(frame!=null)frame.dispose();}
    }
    public static void main(String[] args)throws Exception{SwingUtilities.invokeAndWait(()->{try{run(args.length>0);}catch(Exception e){throw new RuntimeException(e);}});}
}
