package tsu.geology.sim;

import tsu.geology.Region.Deposit;
import javax.swing.*;
import java.awt.*;
import java.util.*;
import java.util.List;
import static tsu.geology.sim.Supply.*;

final class Transport {
    final Regional ui;
    final JPanel bar=new JPanel(new FlowLayout(FlowLayout.LEFT)), info=new JPanel();
    final JComboBox<String> preset=new JComboBox<>(new String[]{"Стандартный","Железнодорожный"});
    final JComboBox<String> kind=new JComboBox<>(new String[]{"Все классы","Поверхностные","Промышленные","Глубинные"});
    final JSpinner radius=new JSpinner(new SpinnerNumberModel(3000,1,16000,250));
    final JCheckBox routes=new JCheckBox("Связи",true);
    final JButton batch=new JButton("Сравнить");
    final JTabbedPane tabs=new JTabbedPane();
    Settings settings;
    int x,z;
    List<Field> data=List.of();
    Selection selection=new Selection(List.of(),List.of(),Map.of());
    Transport(Regional ui) {
        this.ui=ui;
        info.setLayout(new BoxLayout(info,BoxLayout.Y_AXIS));info.setBackground(Atlas.BG);
        info.setBorder(BorderFactory.createEmptyBorder(12,14,12,8));
        tabs.addTab("Снабжение",new JScrollPane(info));tabs.addTab("Геология",new JScrollPane(ui.info));
        tabs.setPreferredSize(new Dimension(303,500));
        bar.add(preset);bar.add(kind);bar.add(new JLabel("Радиус, м"));bar.add(radius);bar.add(routes);
        JButton reset=new JButton("База в (0,0)");bar.add(reset);bar.add(batch);
        bar.add(new JLabel("ПКМ — база"));
        reset.addActionListener(e->move(0,0));preset.addActionListener(e->recalculate());
        kind.addActionListener(e->ui.filter());radius.addChangeListener(e->ui.filter());
        routes.addActionListener(e->ui.chart.repaint());batch.addActionListener(e->compare());
    }
    void move(int x,int z){this.x=x;this.z=z;tabs.setSelectedIndex(0);ui.filter();}
    String ore(){return ui.resource.getSelectedIndex()<=0?null:(String)ui.resource.getSelectedItem();}
    void recalculate(){
        if(ui.snapshot==null)return;
        data=fields(ui.snapshot.fields(),ui.snapshot.seed(),settings.presets().get(preset.getSelectedIndex()));
        ui.filter();
    }
    void line(String label,Color c){var l=new JLabel(label);l.setForeground(c);info.add(l);info.add(Box.createVerticalStrut(5));}
    void heading(String s){info.add(Box.createVerticalStrut(9));line(s,Atlas.TEAL);}
    void describe(List<Field> list,int count) {
        if(list.isEmpty())line("Нет в выборке",Atlas.INK);
        for(int i=0;i<Math.min(count,list.size());i++) {
            Field f=list.get(i);Deposit p=f.p();
            line("%d. %s · %.0f м".formatted(i+1,p.family().name(),f.distance(x,z)),Atlas.INK);
            line("    (%d, %d)  ≈ %,d бл.".formatted(p.x(),p.z(),Math.round(f.amount(ore()))),new Color(0xa6c2ce));
        }
    }
    void filter(){
        String ore=ore();int k=kind.getSelectedIndex(),r=(int)radius.getValue();
        var subset=data.stream().filter(f->k==0 || f.p().family().kind().ordinal()==k-1)
            .filter(f->ore==null || f.p().family().ores().ids().contains(ore)).toList();
        ui.visible=subset.stream().map(Field::p).toList();
        selection=analyze(subset,ore,x,z,r);
        info.removeAll();line("БАЗА   X "+x+"    Z "+z,Atlas.TEAL);
        line("В выборке: "+subset.size()+" / "+data.size()+" полей",Atlas.INK);
        boolean ok=start(data,settings,x,z);
        line("Старт · "+String.join("+",settings.starters())+" · "+settings.walk()+" м: "+(ok?"есть":"не найден"),ok?Atlas.TEAL:new Color(0xffbf79));
        if(clipped(x,z,Math.max(r,settings.walk())))line("Часть круга вне карты",Color.ORANGE);
        heading("БЛИЖАЙШИЙ ВЫХОД");describe(selection.manual(),1);
        heading("ПРОМЫШЛЕННЫЕ И ГЛУБИННЫЕ");describe(selection.industrial(),3);
        heading("ЗАПАСЫ В "+r+" м · ОЦЕНКА");
        if(selection.reserves().isEmpty())line("Нет в выборке",Atlas.INK);
        selection.reserves().forEach((id,n)->line("%-5s    %,d бл.".formatted(id,Math.round(n)),Atlas.INK));
        info.revalidate();info.repaint();
    }
    void draw(Graphics2D g,Regional.Chart chart){
        int a=chart.pixel(x),b=chart.pixel(z);
        if(routes.isSelected()) {
            for(int range:new int[]{(int)radius.getValue(),settings.walk()}) {
                int r=Math.round(range*(float)chart.side/Regional.SPAN);
                g.setColor(range==settings.walk()?Color.WHITE:Atlas.TEAL);
                g.drawOval(a-r,b-r,2*r,2*r);
            }
            var labels=new ArrayList<Rectangle>();
            labels.add(new Rectangle(a-12,b-12,24,24));
            var points=new HashSet<Deposit>();
            for(var list:List.of(selection.industrial(),selection.manual())) {
                boolean manual=list==selection.manual();
                for(int i=0;i<Math.min(manual?1:3,list.size());i++) {
                    var f=list.get(i);if(!points.add(f.p()))continue;
                    int u=chart.pixel(f.p().x()),v=chart.pixel(f.p().z());
                    Color ink=manual?Color.WHITE:new Color(0xffdf7d);
                    g.setColor(ink);g.drawLine(a,b,u,v);
                    String text=Math.round(f.distance(x,z))+" м";
                    int w=g.getFontMetrics().stringWidth(text)+6;
                    find: for(int offset:new int[]{-18,3,-36,21})for(int dx:new int[]{8,-8-w}) {
                        Rectangle box=new Rectangle(u+dx,v+offset,w,16);
                        if(box.x<0 || box.y<0 || box.getMaxX()>chart.side || box.getMaxY()>chart.side)continue;
                        if(labels.stream().anyMatch(box::intersects))continue;
                        if(ui.visible.stream().anyMatch(d->box.intersects(chart.pixel(d.x())-5,chart.pixel(d.z())-5,10,10)))continue;
                        labels.add(box);g.setColor(Atlas.BG);g.fill(box);
                        g.setColor(ink);g.drawString(text,box.x+3,box.y+12);break find;
                    }
                }
            }
        }
        g.setColor(Atlas.BG);g.fillOval(a-7,b-7,14,14);g.setColor(Color.WHITE);
        g.drawOval(a-7,b-7,14,14);g.drawLine(a-12,b,a+12,b);g.drawLine(a,b-12,a,b+12);
    }
    void compare(){
        var s=ui.snapshot;if(s==null)return;
        int bx=x,bz=z;String id=ore();var cfg=settings;
        batch.setEnabled(false);batch.setText("Расчёт…");
        new SwingWorker<String,Void>(){
            protected String doInBackground(){return Batch.run(s.config(),cfg,s.seed(),bx,bz,id);}
            protected void done(){
                try {if(ui.isShowing())JOptionPane.showMessageDialog(ui,get(),"Сравнение пресетов",JOptionPane.INFORMATION_MESSAGE);}
                catch(Exception e){JOptionPane.showMessageDialog(ui,e.toString());}
                finally{batch.setText("Сравнить");batch.setEnabled(true);}
            }
        }.execute();
    }
}
