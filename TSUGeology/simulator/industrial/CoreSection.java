package tsu.geology.sim;

import java.awt.*;
import java.util.ArrayList;
import javax.swing.*;
import static tsu.geology.sim.IndustrialApp.*;
import static tsu.geology.sim.Drilling.*;

final class CoreSection extends JPanel {
    final ArrayList<Core> data=new ArrayList<>();
    Site selected;int zoom=2;boolean guess;
    CoreSection(){setBackground(BG);resizeChart();}
    int y(int elevation){return 48+(90-elevation)*zoom;}
    void resizeChart(){setPreferredSize(new Dimension(60+156*data.size(),y(-65)+38));revalidate();repaint();}
    static Color color(Block b){return switch(b.type()){
        case ORE -> new Color(ORE.get(b.ore()));case ROCK -> new Color(0x788897);case HARD -> new Color(0x465b6e);
        case VOID -> Color.BLACK;case WATER -> Color.BLUE;case LOST -> Color.PINK;case BED -> Color.DARK_GRAY;};}
    static Interval first(Core c,String ore){for(var i:c.intervals())if(i.block().ore().equals(ore))return i;return null;}
    protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics);var g=(Graphics2D)graphics.create();
        for(int level=80;level>=-64;level-=16){g.setColor(INK);g.drawString("Y"+level,5,y(level)+4);g.setColor(new Color(0x30414d));g.drawLine(44,y(level),getWidth(),y(level));}
        int x=108;Core prev=null;
        for(var c:data){
            g.setColor(c.site().equals(selected)?GOLD:INK);g.drawString(c.site()+"  Y"+c.collar(),x-46,17);
            if(prev!=null){int distance=(int)Math.round(Math.hypot(c.site().x()-prev.site().x(),c.site().z()-prev.site().z()));g.drawString(distance+" м",x-95,36);
                if(guess)for(String id:ORE.keySet()){
                    var a=first(prev,id);var b=first(c,id);if(a==null||b==null)continue;
                    g.setColor(new Color(ORE.get(id)));g.setStroke(new BasicStroke(1,0,0,1,new float[]{4,5},0));
                    g.drawLine(x-138,y(a.top()),x-18,y(b.top()));g.drawString(id+" ?",x-90,(y(a.top())+y(b.top()))/2-3);
                }
            }
            int end=y(c.collar()-c.metres());g.setColor(new Color(0x425160));
            if(c.state()!=State.BOTTOM)for(int j=end;j<y(-64);j+=7)g.drawLine(x-18,j+5,x+18,j);
            else {g.setColor(INK);g.drawString("упор",x+23,end);}
            var ores=new java.util.LinkedHashSet<String>();
            for(var i:c.intervals()){
                g.setColor(color(i.block()));g.fillRect(x-18,y(i.top()),36,(1+i.to()-i.from())*zoom);
                if(i.block().type()==Material.ORE)ores.add(i.block().ore());
            }
            int dx=-30;for(var id:ores){g.setColor(new Color(ORE.get(id)));g.drawString(id,x+dx,y(-65)+25);dx+=32;}
            prev=c;x+=156;
        }
        g.dispose();
    }
}
