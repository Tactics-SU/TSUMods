package tsu.geology.mod;
import java.awt.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import static tsu.geology.mod.Basin.Point;

final class Drilling {
    record Core(Point point,int surface,NavigableMap<Integer,String> ores,boolean actual,int revision){
        int cover(){return ores.isEmpty()?0:surface-ores.lastKey();}
        int span(){return ores.isEmpty()?0:ores.lastKey()-ores.firstKey()+1;}
        public String toString(){return point.x()+", "+point.z()+" · "+(actual?"Anvil":"модель")+" #"+revision;}
    }
    static Core drill(Physics f,Point p){
        var b=f.world;var a=b.actual.get(p);int top=Math.min(b.surface(p),f.ceiling(p));var ores=new TreeMap<Integer,String>();
        if(a!=null){a.ores().forEach((y,id)->{if(y<=top)ores.put(y,id);});}
        else if(!b.allowed(p))return null;
        else {var l=b.at(p);if(l!=null){var body=l.body(p.x(),p.z());
            for(int y=body.bottom();y<=Math.min(top,body.top());y++){var ore=l.ore(p.x(),y,p.z());if(ore!=null)ores.put(y,ore.name());}
        }}
        return new Core(p,top,Collections.unmodifiableNavigableMap(ores),a!=null,f.cuts.size());
    }
    static String describe(Core c){return c+" · устье Y="+c.surface+" · руды "+c.ores.size()+" м · интервал "+c.span()+" м\n"+c.ores.descendingMap();}
    static void install(Desk ui){
        var chart=ui.chart;var field=ui.field;var cores=new ArrayList<Core>();var first=new JComboBox<Core>();var last=new JComboBox<Core>();
        var markers=chart.markers;chart.markers=g->{markers.accept(g);g.setColor(Color.WHITE);int i=0;
            for(var c:cores)g.drawString("●"+(++i),chart.x(c.point),chart.z(c.point));};
        Point[] camp={field.world.home};
        ui.panel.add(ui.button("Экспедиция",()->{var p=chart.chosen;ui.note("Переход "+Math.round(camp[0].distance(p))+" м");camp[0]=chart.center=p;chart.span=640;chart.repaint();}));
        ui.panel.add(ui.button("Бурить",()->{var c=drill(field,chart.chosen);if(c==null){ui.note("Нет данных старой геологии");return;}
            ui.note("От лагеря "+Math.round(camp[0].distance(c.point))+" м · "+describe(c));cores.add(c);first.addItem(c);last.addItem(c);last.setSelectedItem(c);chart.repaint();}));
        first.setPreferredSize(new Dimension(155,24));last.setPreferredSize(new Dimension(155,24));
        ui.row("Керн 1",first);ui.row("Керн 2",last);
        var truth=new JCheckBox("Контроль DEEP");truth.addActionListener(e->{chart.truth=truth.isSelected();chart.repaint();if(chart.truth){var l=field.world.at(chart.chosen);ui.note(l==null?"Вне тела":"Контроль модели: "+l.site.family().name()+" "+l.body(chart.chosen.x(),chart.chosen.z()));}});
        ui.panel.add(truth);ui.panel.add(ui.button("Разрез 1 → 2",()->{
            var a=(Core)first.getSelectedItem();var b=(Core)last.getSelectedItem();if(a==null)return;
            var panel=new JPanel(){protected void paintComponent(Graphics g){super.paintComponent(g);
                int base=Math.max(128,Math.max(a.surface,b.surface)+10);double scale=320./(base+64);
                for(int y=-60;y<=base;y+=20){int h=20+(int)((base-y)*scale);g.setColor(Color.GRAY);g.drawString(""+y,3,h);g.drawLine(38,h,660,h);}
                if(chart.truth)for(int i=0;i<=600;i++){
                    var p=a.point.move((b.point.x()-a.point.x())*i/600,(b.point.z()-a.point.z())*i/600);var l=field.world.at(p);
                    if(l==null)continue;var body=l.body(p.x(),p.z());if(body.top()<body.bottom())continue;
                    g.setColor(new Color(0xa388cb));g.drawLine(50+i,20+(int)((base-body.top())*scale),50+i,20+(int)((base-body.bottom())*scale));}
                else if(!Collections.disjoint(a.ores.values(),b.ores.values())){
                    g.setColor(Color.ORANGE);for(boolean roof:new boolean[]{true,false}){
                        int y=roof?a.ores.lastKey():a.ores.firstKey(),z=roof?b.ores.lastKey():b.ores.firstKey();
                        for(int i=0;i<600;i+=8)g.fillRect(50+i,20+(int)((base-y-(z-y)*i/600.)*scale),4,2);
                    }}
                int x=50;for(var c:List.of(a,b)){g.setColor(Color.DARK_GRAY);g.drawLine(x,20+(int)((base-c.surface)*scale),x,340);g.setColor(Color.RED);
                    for(int y:c.ores.keySet())g.fillRect(x-4,20+(int)((base-y)*scale),9,2);x+=600;}
                g.drawString(Math.round(a.point.distance(b.point))+" м · красный — керны · "+(chart.truth?"фиолетовый — исходная модель":"пунктир — гипотеза по общему материалу"),42,363);
            }};panel.setPreferredSize(new Dimension(690,380));
            var text=new JTextArea(describe(a)+"\n"+describe(b),6,62);text.setEditable(false);text.setLineWrap(true);
            JOptionPane.showMessageDialog(ui,new Object[]{panel,new JScrollPane(text)},"Разрез · Y",JOptionPane.PLAIN_MESSAGE);
        }));
    }
}
