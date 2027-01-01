package tsu.geology.sim;

import tsu.geology.Region;
import tsu.geology.Region.*;
import tsu.geology.RegionConfig;
import tsu.geology.RegionConfig.*;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/** Regional view: only descriptors are calculated until a field is opened. */
public final class Regional extends JPanel {
    static final int HALF=8000, SPAN=HALF*2;
    final String path;
    final JTextField seed=new JTextField(15);
    final JComboBox<String> resource=new JComboBox<>();
    final JCheckBox areas=new JCheckBox("Районы",true), provinces=new JCheckBox("Провинции",true);
    final JLabel status=new JLabel(" Наведи на район. Щелчок по метке — открыть месторождение.");
    final JPanel info=new JPanel();
    final Chart chart=new Chart();
    final JButton build=new JButton("Построить"),reload=new JButton("Перечитать профиль");
    final Transport transport=new Transport(this);
    Snapshot snapshot;
    List<Deposit> visible=List.of();
    static RegionConfig load(String path) throws IOException {
        try (Reader reader=path==null || path.equals("@playable") ? new InputStreamReader(Regional.class.getResourceAsStream(path==null?"/profiles/region.properties":"/profiles/playable/region.properties"),StandardCharsets.UTF_8)
                : Files.newBufferedReader(Path.of(path))) {return RegionConfig.load(reader);}
    }
    record Snapshot(RegionConfig config,long seed,Region region,List<Deposit> fields,BufferedImage bg,Supply.Settings settings) {
        static Snapshot create(RegionConfig cfg,long seed) throws IOException {
            return create(cfg,seed,Supply.Settings.load(null));
        }
        static Snapshot create(RegionConfig cfg,long seed,Supply.Settings settings) {
            var region=new Region(cfg,seed);
            List<Deposit> fields=region.query(-HALF,-HALF,HALF,HALF);
            int n=400;
            var image=new BufferedImage(n,n,BufferedImage.TYPE_INT_RGB);
            Site[] above=new Site[n];
            for(int j=0;j<n;j++) {
                Site last=null;
                for(int i=0;i<n;i++) {
                    Site site=region.province(i*SPAN/n-HALF,j*SPAN/n-HALF);
                    boolean edge=(last!=null && last!=site)||(above[i]!=null && above[i]!=site);
                    image.setRGB(i,j,edge?0xa4b4bc:site.type().rgb());
                    last=above[i]=site;
                }
            }
            return new Snapshot(cfg,seed,region,fields,image,settings);
        }
    }
    Regional(String path) {
        super(new BorderLayout());this.path=path;
        JPanel tools=new JPanel(new FlowLayout(FlowLayout.LEFT));
        tools.add(new JLabel(" Seed"));tools.add(seed);tools.add(build);
        var random=new JButton("Случайный");tools.add(random);
        random.addActionListener(e->{if(build.isEnabled()){seed.setText(Long.toString(new Random().nextLong()));build.doClick();}});
        tools.add(reload);tools.add(new JLabel(" Ресурс"));tools.add(resource);
        tools.add(provinces);tools.add(areas);
        build.addActionListener(e->refresh(false));seed.addActionListener(e->build.doClick());
        reload.addActionListener(e->refresh(true));resource.addActionListener(e->filter());
        provinces.addActionListener(e->chart.repaint());areas.addActionListener(e->chart.repaint());
        info.setLayout(new BoxLayout(info,BoxLayout.Y_AXIS));info.setBackground(Atlas.BG);
        info.setBorder(BorderFactory.createEmptyBorder(15,18,16,12));
        var bars=new JPanel(new GridLayout(2,1));bars.add(tools);bars.add(transport.bar);
        add(transport.tabs,BorderLayout.WEST);add(bars,BorderLayout.NORTH);add(chart);add(status,BorderLayout.SOUTH);
        resource.setPrototypeDisplayValue("Все");resource.setPreferredSize(new Dimension(75,26));
    }
    void refresh(boolean fromFile) {
        build.setEnabled(false);reload.setEnabled(false);seed.setEnabled(false);
        String value=seed.getText().strip();status.setText(" Расчёт региона…");
        var old=snapshot;
        new SwingWorker<Snapshot,Void>() {
            protected Snapshot doInBackground() throws Exception {
                RegionConfig c=fromFile || old==null?load(path):old.config;
                return Snapshot.create(c,fromFile?c.seed():Long.parseLong(value),
                        fromFile || old==null?Supply.Settings.load(path):old.settings);
            }
            protected void done() {
                try {showSnapshot(get());}
                catch(Exception e) {
                    String msg="Не удалось построить регион: "+(e.getCause()==null?e:e.getCause()).getMessage();
                    status.setText(msg);JOptionPane.showMessageDialog(Regional.this,msg,"Профиль",JOptionPane.ERROR_MESSAGE);
                } finally {build.setEnabled(true);reload.setEnabled(true);seed.setEnabled(true);}
            }
        }.execute();
    }
    void showSnapshot(Snapshot s) {
        boolean resetRadius=transport.settings!=s.settings;
        snapshot=s;seed.setText(Long.toString(s.seed));
        transport.settings=s.settings;
        if(resetRadius)transport.radius.setValue(s.settings.radius());
        var ids=new TreeSet<String>();s.config.families().values().forEach(f->ids.addAll(f.ores().ids()));
        var rules=s.settings.presets().getFirst().rules();
        if(rules.radius()>0)ids.addAll(rules.ores());
        String previous=(String)resource.getSelectedItem();
        var model=new DefaultComboBoxModel<String>();model.addElement("Все");ids.forEach(model::addElement);
        resource.setModel(model);if(previous!=null && ids.contains(previous)) resource.setSelectedItem(previous);
        status.setText(" ПКМ — переместить базу. ЛКМ по метке — открыть месторождение.");transport.recalculate();
    }
    void filter() {
        if(snapshot==null) return;
        transport.filter();
        info.removeAll();line("TSUGEOLOGY    /    0.6.1",Atlas.TEAL);
        line("16 × 16 км    ·    seed "+snapshot.seed,Atlas.INK);
        title("ПРОВИНЦИИ");
        new TreeMap<>(snapshot.config.types()).values().forEach(p->swatch(p.name(),p.rgb()));
        title("СЕМЕЙСТВА    /    ПОЛЕЙ");
        new TreeMap<>(snapshot.config.families()).values().forEach(f->{
            long count=visible.stream().filter(p->p.family().name().equals(f.name())).count();
            swatch(f.name()+"   "+count,f.rgb());
        });
        title("ПО ВЫБОРКЕ");
        line("Полей: "+visible.size()+" из "+transport.data.size(),Atlas.INK);
        line("Районов с полями: "+visible.stream().map(Deposit::area).distinct().count(),Atlas.INK);
        line("До ближайшего от базы: "+distance(visible.stream().mapToDouble(p->Math.hypot(p.x()-transport.x,p.z()-transport.z)).min()),Atlas.INK);
        double[] nearest=visible.stream().mapToDouble(p->visible.stream().filter(q->q!=p)
            .mapToDouble(q->Math.sqrt(squared(q,p.x(),p.z()))).min().orElse(Double.NaN)).sorted().toArray();
        line("Сосед, медиана: "+(nearest.length<2?"—":Math.round((nearest[(nearest.length-1)/2]+nearest[nearest.length/2])/2)+" м"),Atlas.INK);
        title("КЛАССЫ");line("●  Поверхностное",Atlas.INK);line("■  Промышленное",Atlas.INK);line("◆  Глубинное",Atlas.INK);
        info.revalidate();info.repaint();chart.repaint();
    }
    static String distance(OptionalDouble d){return d.isEmpty()?"—":Math.round(d.getAsDouble())+" м";}
    static double squared(Deposit p,int x,int z){double u=p.x()-x,v=p.z()-z;return u*u+v*v;}
    void line(String s,Color c) {
        JLabel l=new JLabel(s);l.setForeground(c);info.add(l);info.add(Box.createVerticalStrut(5));
    }
    void title(String s) {info.add(Box.createVerticalStrut(14));line(s,Atlas.TEAL);}
    void swatch(String name,int rgb) {
        JLabel l=new JLabel(name,new Icon(){
            public int getIconHeight(){return 14;} public int getIconWidth(){return 20;}
            public void paintIcon(Component c,Graphics g,int x,int y){g.setColor(new Color(rgb));g.fillRect(x,y,15,14);}
        },JLabel.LEFT);l.setForeground(Atlas.INK);info.add(l);info.add(Box.createVerticalStrut(5));
    }
    final class Chart extends JPanel {
        int left,top,side;
        Chart() {
            setBackground(new Color(0x182732));
            MouseAdapter mouse=new MouseAdapter(){
                public void mouseMoved(MouseEvent e){
                    if(snapshot==null || !inside(e))return;
                    int x=world(e.getX()-left),z=world(e.getY()-top);
                    Deposit p=nearest(e);
                    String label;
                    if(p!=null) label=describe(p)+"    ["+p.x()+", "+p.z()+"]";
                    else {
                        label=snapshot.region.province(x,z).type().name();
                        if(areas.isSelected()) for(Deposit field:visible) {
                            Area area=field.area();
                            if(Math.hypot(area.x()-x,area.z()-z)<=area.type().radius()) {
                                label+="   /   район: "+area.type().name();break;
                            }
                        }
                    }
                    status.setText(" X "+x+"   Z "+z+"      /      "+label);
                }
                public void mouseClicked(MouseEvent e){
                    if(!inside(e) || e.getClickCount()!=1) return;
                    if(SwingUtilities.isRightMouseButton(e)) {
                        transport.move(world(e.getX()-left),world(e.getY()-top));return;
                    }
                    Deposit p=nearest(e);if(p!=null) open(p,snapshot.seed);
                }
            };addMouseListener(mouse);addMouseMotionListener(mouse);
        }
        int pixel(int coord){return (int)Math.floor((coord+HALF)*(double)side/SPAN);}
        int world(int pos){return pos*SPAN/side-HALF;}
        boolean inside(MouseEvent e){return new Rectangle(left,top,side,side).contains(e.getPoint());}
        Deposit nearest(MouseEvent e){
            int x=e.getX()-left,z=e.getY()-top;
            double best=81;Deposit found=null;
            for(var p:visible){double u=x-pixel(p.x()),v=z-pixel(p.z()),d=u*u+v*v;
                if(d<best){best=d;found=p;}}
            return found;
        }
        @Override protected void paintComponent(Graphics original){
            super.paintComponent(original);if(snapshot==null)return;
            var g=(Graphics2D)original.create();
            side=Math.max(1,Math.min(getWidth()-100,getHeight()-60));left=(getWidth()-side)/2;top=(getHeight()-side)/2;
            g.translate(left,top);
            if(provinces.isSelected())g.drawImage(snapshot.bg,0,0,side,side,null);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            for(int i=-8;i<=8;i+=2){int t=pixel(i*1000);
                g.setColor(new Color(255,255,255,i==0?130:44));g.drawLine(t,0,t,side);g.drawLine(0,t,side,t);
                g.setColor(Atlas.INK);g.drawString(i+" км",t-15,-9);g.drawString(i+"",-26,t+4);
            }
            g.clipRect(0,0,side,side);
            int spawn=snapshot.settings.presets().getFirst().rules().radius();
            if(spawn>0){int r=(int)Math.round(spawn*(double)side/SPAN);g.setColor(new Color(0x356054));g.fillOval(side/2-r,side/2-r,2*r,2*r);}
            if(areas.isSelected()) {
                var seen=new HashSet<Area>();
                for(Deposit p:visible) if(seen.add(p.area())) {
                    Area a=p.area();int r=Math.round(a.type().radius()*(float)side/SPAN);
                    int x=pixel(a.x())-r,z=pixel(a.z())-r;
                    g.setColor(new Color(10,18,27,85));g.fillOval(x,z,2*r,2*r);
                    g.setColor(new Color(245,255,255,135));g.drawOval(x,z,2*r,2*r);
                }
            }
            for(Deposit p:visible) {
                int x=pixel(p.x()),z=pixel(p.z());
                Shape shape=switch(p.family().kind()) {
                    case surface -> new java.awt.geom.Ellipse2D.Double(x-4,z-4,8,8);
                    case industrial -> new Rectangle(x-4,z-4,8,8);
                    case deep -> new Polygon(new int[]{x,x+6,x,x-6},new int[]{z-6,z,z+6,z},4);
                };
                g.setColor(new Color(p.family().rgb()));g.fill(shape);g.setColor(Atlas.BG);g.draw(shape);
            }
            transport.draw(g,this);
            g.dispose();
        }
    }
    static String describe(Deposit p) {
        return p.area().site().type().name()+"  /  "+p.area().type().name()+"  /  "+p.family().name()+"    "+String.join(" · ",p.family().ores().ids());
    }
    static JPanel local(Deposit p,long seed) {
        return local(p,new Scene(p,seed),false);
    }
    static JPanel local(Deposit p,Scene s,boolean field) {
        JPanel pane=new JPanel(new BorderLayout());
        JLabel status=new JLabel(" Центр: X "+p.x()+"   Z "+p.z()+"     /     ПКМ — разрез, колесо — масштаб, ЛКМ — сдвиг");
        Atlas atlas=new Atlas(status);atlas.scene=s;atlas.updateMap();atlas.updateSection();
        JPanel tools=new JPanel();var mode=new JComboBox<>(new String[]{"Запасы","Слой Y","Поверхность"});
        mode.addActionListener(e->{atlas.mode=mode.getSelectedIndex();atlas.updateMap();});tools.add(mode);
        var slider=new JSlider(Scene.LOW,Scene.HIGH,atlas.y);var y=new JLabel("Y 8");
        slider.addChangeListener(e->{atlas.y=slider.getValue();y.setText("Y "+atlas.y);mode.setSelectedIndex(1);atlas.updateMap();});
        tools.add(y);tools.add(slider);
        var grid=new JCheckBox("Сетка 16",true);grid.addActionListener(e->{atlas.grid=grid.isSelected();atlas.repaint();});tools.add(grid);
        var reset=new JButton("Вписать");reset.addActionListener(e->{atlas.zoom=1;atlas.clamp();});tools.add(reset);
        var info=new JPanel();info.setBackground(Atlas.BG);info.setLayout(new BoxLayout(info,BoxLayout.Y_AXIS));
        info.setBorder(BorderFactory.createEmptyBorder(20,15,10,20));
        int total=Arrays.stream(s.counts).sum();
        for(String label:List.of(p.family().name(),"X "+p.x()+"   Z "+p.z(),(field||Math.max(p.family().width(),p.family().length())>192?"В окне 192²: ":"Всего: ")+total,"На поверхности: "+s.exposed," ")) {
            var l=new JLabel(label);l.setForeground(Atlas.INK);info.add(l);info.add(Box.createVerticalStrut(6));
        }
        for(int i=0;i<s.ores.length;i++) {
            var label=new JLabel("■   "+s.ores[i]+"     "+s.counts[i]);label.setForeground(new Color(s.color((byte)(Scene.FE+i))));
            info.add(label);info.add(Box.createVerticalStrut(7));
        }
        pane.add(info,BorderLayout.WEST);pane.add(atlas);pane.add(status,BorderLayout.SOUTH);pane.add(tools,BorderLayout.NORTH);return pane;
    }
    static JFrame window(String name,JPanel panel) {
        JFrame f=new JFrame(name);f.setContentPane(panel);f.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        Rectangle bounds=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        f.setMinimumSize(new Dimension(1030,660));f.setSize(Math.min(1240,bounds.width),Math.min(860,bounds.height));f.setLocationRelativeTo(null);f.setVisible(true);return f;
    }
    static void open(Deposit p,long seed){window(describe(p)+"   /   seed "+seed,local(p,seed));}
    public static void main(String[] args){
        SwingUtilities.invokeLater(()->{
            var ui=new Regional(args.length==0?"@playable":args[0]);
            window("TSUGeology 0.6.1   /   Транспортная география",ui);ui.refresh(true);
        });
    }
}
