package tsu.geology.sim;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.ImageIO;
import javax.swing.*;
import static tsu.geology.sim.Shapes.check;

public class Views {
    static void layout(Container c){c.doLayout();for(var child:c.getComponents())if(child instanceof Container nest)layout(nest);}
    static void shot(IndustrialApp app,String name)throws Exception{
        layout(app);var b=new BufferedImage(app.getWidth(),app.getHeight(),BufferedImage.TYPE_INT_RGB);
        var g=b.createGraphics();app.printAll(g);g.dispose();ImageIO.write(b,"png",new File(name+".png"));
    }
    static JButton button(Container c,String label){for(var child:c.getComponents()){
        if(child instanceof JButton b&&b.getText().equals(label))return b;
        if(child instanceof Container p){var b=button(p,label);if(b!=null)return b;}
    }return null;}
    static void run(boolean gui)throws Exception{
        var frame=gui?IndustrialApp.window():null;
        try{
            var app=gui?(IndustrialApp)frame.getContentPane():new IndustrialApp();
            if(!gui)app.setSize(1120,700);
            shot(app,"sheet");var field=app.field;var map=field.sheet;
            var goal=app.sounding.sheet.stream().filter(c->Math.hypot(c.x(),c.z())>900).max(java.util.Comparator.comparingInt(c->Math.abs(c.values()[Sounding.best(c.values())]))).orElseThrow();
            var click=new MouseEvent(map,MouseEvent.MOUSE_PRESSED,1,0,map.screen(goal.x(),map.left(),1664),map.screen(goal.z(),map.top(),1664),1,false);
            map.dispatchEvent(click);check(field.goal==null);button(field,"Копировать").doClick();map.dispatchEvent(click);check(field.goal==goal);
            button(field,"Дойти").doClick();check(field.x==goal.x()&&field.z==goal.z());
            field.getActionMap().get("A").actionPerformed(null);check(field.x==goal.x()-4);field.level(4);field.hit();check(field.probes==1);
            shot(app,"field");app.pages.setSelectedIndex(1);var a=app.atlas;
            for(int i=1;i<a.filter.getItemCount();i++){
                a.filter.setSelectedIndex(i);var l=a.selected;
                for(int axis=0;axis<4;axis++){a.axis.setSelectedIndex(axis);check(a.section.image!=null);
                    if(!tsu.geology.Starter.is(l.d)&&axis==0)shot(app,"body"+i);
                    if(axis<3){a.slice.setValue(a.slice.getMaximum());a.slice.setValue(a.slice.getMinimum());}}
            }
            a.filter.setSelectedIndex(0);a.axis.setSelectedIndex(0);a.compare.doClick();
            for(int i=1;i<=3;i++){
                a.horizon.setSelectedIndex(i);check(a.selected.horizon.ordinal()==i-1&&a.reference.isVisible());
                check(a.paired.d.seed()==a.selected.d.seed()&&a.reference.image.getWidth()==a.section.image.getWidth());
                System.out.println(a.info.getText()+" / "+a.heights.getText());shot(app,"level"+i);
                for(int axis=1;axis<=3;axis++){
                    a.axis.setSelectedIndex(axis);check(a.section.image.getHeight()==a.reference.image.getHeight());
                    if(axis==2)check(a.slice.getValue()==a.selected.roof(a.selected.anchor())-a.selected.d.family().thickness()/2);
                    a.slice.setValue(a.slice.getMaximum());a.slice.setValue(a.slice.getMinimum());
                }
                a.axis.setSelectedIndex(0);
            }
            for(int i=1;i<a.filter.getItemCount();i++){
                a.filter.setSelectedIndex(i);if(a.order.isEmpty()){check(a.selected==null&&a.section.image==null&&!a.compare.isEnabled());break;}
            }
            check(a.order.isEmpty());a.horizon.setSelectedIndex(0);check(a.selected!=null);
            a.horizon.setSelectedIndex(3);a.filter.setSelectedItem("Железистая пачка");check(a.paired!=null);
            shot(app,"iron");
            app.pages.setSelectedIndex(0);app.preset.setSelectedIndex(1);app.seed.setText("78");app.reset();
            var pit=app.field;layout(app);button(pit,"Копировать").doClick();
            var sheet=pit.sheet;sheet.dispatchEvent(new MouseEvent(sheet,MouseEvent.MOUSE_PRESSED,1,0,sheet.screen(-832,sheet.left(),1664),sheet.screen(704,sheet.top(),1664),1,false));
            button(pit,"Дойти").doClick();check(pit.x==-832&&pit.z==704&&app.sounding.measure(pit.x,pit.z,0).power()==0);
            for(int i=0;i<8;i++){check(app.sounding.hammer(pit.x,pit.z,pit.depth).isEmpty());button(pit,"Шурф +4 м").doClick();}
            button(pit,"Проба [H]").doClick();check(pit.depth==32&&pit.log.getText().contains("Cu:"));shot(app,"pit");
            app.pages.setSelectedIndex(1);a=app.atlas;a.filter.setSelectedItem("Порфировая медь");a.horizon.setSelectedIndex(3);
            a.select(a.order.indexOf(a.order.stream().filter(l->l.d.x()==-822&&l.d.z()==693).findFirst().orElseThrow()));
            a.compare.doClick();a.slice.setValue(11);shot(app,"copper");
            app.seed.setText("-1");app.model.setSelectedIndex(0);app.reset();check(app.atlas.selected!=null&&app.world.seed==-1&&!app.field.copied);
            System.out.println("Views PASS gui="+gui+" size="+app.getSize());
        }finally{if(frame!=null)frame.dispose();}
    }
    public static void main(String[] args)throws Exception{SwingUtilities.invokeAndWait(()->{try{run(args.length>0);}catch(Exception e){throw new RuntimeException(e);}});}
}
