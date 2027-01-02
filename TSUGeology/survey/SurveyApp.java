package tsu.geology.mod;
import java.awt.*;
import java.nio.file.*;
import javax.swing.*;

public final class SurveyApp {
    public static void main(String[] args)throws Exception{
        Path file=null;long seed=42;boolean edge=false,check=false;
        for(String arg:args)switch(arg){
            case "--edge" -> edge=true;
            case "--check" -> check=true;
            default -> {if(arg.endsWith(".zip"))file=Path.of(arg);else seed=Long.parseLong(arg);}
        }
        var world=new Basin(file,seed,edge);
        if(check){
            SwingUtilities.invokeAndWait(()->{
                var ui=new Desk(world);ui.chart.setSize(800,720);
                var img=new java.awt.image.BufferedImage(800,720,java.awt.image.BufferedImage.TYPE_INT_RGB);
                var g=img.createGraphics();int n=0;
                for(int i=0;i<ui.pages.getItemCount();i++){ui.pages.setSelectedIndex(i);ui.chart.paint(g);n+=ui.chart.sheet.samples.size();}
                for(Component c:ui.panel.getComponents())if(c instanceof JButton b&&b.getText().equals("Начать в точке"))b.doClick();
                if(ui.chart.sheet==null||ui.chart.sheet.setup.width()==0)throw new AssertionError();
                ui.chart.paint(g);g.dispose();System.out.println("UI OK; observations="+n+" columns="+world.actual.size());
            });return;
        }
        SwingUtilities.invokeLater(()->{
            var frame=new JFrame("TSUGeology · Survey 0.23.0 — "+(world.imported?"Приватный район":"Синтетический район"));
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.add(new Desk(world));
            var size=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            frame.setSize(Math.min(1440,size.width),Math.min(940,size.height));frame.setLocationRelativeTo(null);frame.setVisible(true);
        });
    }
}
