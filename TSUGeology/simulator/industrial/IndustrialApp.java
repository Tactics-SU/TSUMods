package tsu.geology.sim;

import tsu.geology.Starter;
import tsu.geology.sim.Industrial.*;
import static tsu.geology.sim.Sounding.*;
import static java.lang.Math.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import javax.swing.*;

/** A field sheet and a separate, deliberately opt-in engineering view. */
public final class IndustrialApp extends JPanel {
    static final Color BG=new Color(0x101a22),INK=new Color(0xe4eff7),GOLD=new Color(0xffcf64);
    static final int[] CHANNEL={0xff984d,0x52cfef,0xcb8cff};
    static final Map<String,Integer> ORE=Map.of("Fe",0xff924c,"Cu",0x36edd7,"Coal",0xf4f4f4,"Ni",0xffd05c,"Co",0xd599ff);
    final JTextField seed=new JTextField("42",10);
    final JComboBox<String> preset=new JComboBox<>(new String[]{"standard","rail"});
    final JComboBox<Mode> model=new JComboBox<>(Mode.values());
    final JTabbedPane pages=new JTabbedPane();
    final JLabel status=new JLabel();
    Industrial world;
    Sounding sounding;
    Field field;AtlasView atlas;DrillPanel drill;
    static JButton button(String text,Runnable run){var b=new JButton(text);b.addActionListener(e->run.run());return b;}
    static JPanel row(Component... parts){var p=new JPanel(new FlowLayout(FlowLayout.LEFT,7,3));for(var c:parts)p.add(c);return p;}
    IndustrialApp()throws IOException{
        super(new BorderLayout());model.setSelectedItem(Mode.DEEP);
        add(row(new JLabel("Seed"),seed,preset,model,button("Построить",this::load),status),BorderLayout.NORTH);
        seed.addActionListener(e->load());add(pages);
        pages.addChangeListener(e->{
            if(pages.getSelectedIndex()==1&&atlas.selected==null)atlas.populate();
            if(drill!=null){if(pages.getSelectedComponent()==drill)drill.refresh();else drill.leave();}
        });reset();
    }
    void load(){if(!drill.rig.holes.isEmpty()&&JOptionPane.showConfirmDialog(this,"Начать заново и очистить журнал скважин?","Новый сеанс",JOptionPane.YES_NO_OPTION)!=0)return;try{reset();}catch(Exception e){JOptionPane.showMessageDialog(this,e.toString(),"Не удалось загрузить модель",JOptionPane.ERROR_MESSAGE);}}
    void reset()throws IOException{
        var w=new Industrial(Long.parseLong(seed.getText().strip()),(String)preset.getSelectedItem(),(Mode)model.getSelectedItem(),0,0);
        var s=new Sounding(w);int tab=max(0,pages.getSelectedIndex());
        world=w;sounding=s;pages.removeAll();field=new Field();atlas=new AtlasView((String)preset.getSelectedItem());
        pages.addTab("Разведка  •  без подсказок",field);pages.addTab("Инженерная карта и разрезы",atlas);
        drill=new DrillPanel(this);pages.addTab("Буровая • журнал и разрез",drill);
        pages.setSelectedIndex(tab);status.setText("Открыто: "+w.seed+" / "+preset.getSelectedItem()+" / "+w.mode);
    }
    abstract static class Canvas extends JPanel {
        Canvas(){setBackground(BG);setPreferredSize(new Dimension(485,490));}
        int side(){return max(1,min(getWidth(),getHeight())-24);}
        int left(){return (getWidth()-side())/2;}
        int top(){return (getHeight()-side())/2;}
        int screen(int p,int offset,int r){return offset+(int)round((p+r)*side()/(2.0*r));}
        int wx(int x,int r){return (int)floor((x-left())*2.0*r/side())-r;}
        int wz(int z,int r){return (int)floor((z-top())*2.0*r/side())-r;}
        void cross(Graphics g,int x,int z,int r,Color color){int u=screen(x,left(),r),v=screen(z,top(),r);g.setColor(color);g.drawLine(u-7,v,u+7,v);g.drawLine(u,v-7,u,v+7);}
        void label(Graphics g,String s){g.setColor(INK);g.drawString(s,12,16);}
    }
    static int channel(int m,int[] values){return m==3?best(values):m;}
    final class Field extends JPanel {
        int x,z,depth,walk,empty,probes;
        boolean copied;
        Cell goal;
        java.util.List<Cell> detail=java.util.List.of();int detailChannel;
        final JComboBox<String> layer=new JComboBox<>(new String[]{"MAG","EM","GR","Совместить"}),gp=new JComboBox<>(METHODS);
        final JSlider threshold=new JSlider(10,100,10);
        final JLabel reading=new JLabel(),log=new JLabel("Выбери квадрат слева. Справа — местность 256 × 256 м вокруг тебя. Север сверху.");
        final ArrayList<Point> trail=new ArrayList<>();
        final Sheet sheet=new Sheet();final Local local=new Local();
        Field(){
            super(new BorderLayout());layer.setSelectedIndex(3);gp.setSelectedIndex(3);
            threshold.setPreferredSize(new Dimension(95,25));threshold.setMajorTickSpacing(10);threshold.setSnapToTicks(true);
            add(row(new JLabel("ГС-1 • снято 448 × 3"),layer,button("Копировать",()->{copied=true;log.setText("Лист скопирован. ЛКМ на квадрате — цель, «Дойти» — прямой переход. Уточнение справа: WASD или ЛКМ.");sheet.repaint();}),button("Дойти",()->{if(goal!=null)walkTo(goal.x(),goal.z());else log.setText("Скопируй лист и выбери квадрат слева.");}),new JLabel("ГП-1"),gp,new JLabel("Порог"),threshold),BorderLayout.NORTH);
            var views=new JPanel(new GridLayout(1,2,4,0));views.add(sheet);views.add(local);add(views);
            var foot=new JPanel(new GridLayout(3,1));foot.add(reading);foot.add(log);
            foot.add(row(button("Проба [H]",this::hit),button("Шурф +4 м",()->level(4)),button("Подняться",()->level(-32)),button("Уточнить",()->suggest(true)),button("По листу",()->suggest(false)),button("К буровой",()->pages.setSelectedComponent(drill)),new JLabel("WASD — 4 м • переход сбрасывает шурф")));add(foot,BorderLayout.SOUTH);
            layer.addActionListener(e->sheet.repaint());gp.addActionListener(e->refresh());threshold.addChangeListener(e->refresh());
            for(String key:ListKeys){getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(key),key);
                getActionMap().put(key,new AbstractAction(){public void actionPerformed(ActionEvent e){switch(key){case "W"->walkTo(x,z-4);case "S"->walkTo(x,z+4);case "A"->walkTo(x-4,z);case "D"->walkTo(x+4,z);case "H"->hit();}}});}
            setFocusable(true);trail.add(new Point());refresh();
        }
        void suggest(boolean fine){
            if(goal==null){log.setText("Скопируй лист и выбери квадрат.");return;}
            int m=channel(layer.getSelectedIndex(),goal.values());
            if(goal.values()[m]==0){log.setText("Нет сигнала этого канала. Выбери другой слой.");return;}
            var samples=fine?Traverse.survey(sounding,goal):sounding.sheet;
            detail=fine?samples:java.util.List.of();detailChannel=m;
            var points=Traverse.rank(samples,goal,m,fine);
            for(var p:points)if(!drill.rig.holes.containsKey(p)){
                walkTo(p.x(),p.z());log.setText(METHODS[m]+(fine?" • местная сетка 32 м":" • лист 128 м")+" • переход в "+p+" по профилю. Это гипотеза. Повтор после бурения — следующая точка.");return;
            }
            log.setText("Три точки уже проверялись. Выбери другую вручную.");
        }
        void level(int delta){depth=clamp(depth+delta,0,32);refresh();}
        void hit(){var sample=sounding.hammer(x,z,depth);probes++;if(sample.isEmpty())empty++;
            log.setText("Проба "+probes+" в "+x+" / "+z+", −"+depth+" м: "+probe(sample)+". Пустых: "+empty);requestFocusInWindow();}
        void walkTo(int a,int b){
            if(abs(a)>8192||abs(b)>8192)return;
            walk+=(int)round(hypot(a-x,b-z));x=a;z=b;depth=0;trail.add(new Point(x,z));refresh();
        }
        void refresh(){
            var r=sounding.measure(x,z,depth);int m=channel(gp.getSelectedIndex(),r.values());int v=r.values()[m];
            String result=gp.getSelectedIndex()==3&&v==0?"ANY 0":METHODS[m]+" "+v+"  "+r.direction(m);
            if(gp.getSelectedIndex()==3)result+="  •  порог "+threshold.getValue()+(abs(v)>=threshold.getValue()?"  СИГНАЛ":"  тихо");
            reading.setText("  X/Z "+x+" / "+z+"   •   путь ≈ "+walk+" м   •   −"+depth+" м   •   "+result+(goal==null?"":"   •   до цели "+round(hypot(goal.x()-x,goal.z()-z))+" м"));
            sheet.repaint();local.repaint();requestFocusInWindow();
        }
        final class Sheet extends Canvas {
            static final int R=1664;
            Cell cell(MouseEvent e){int a=wx(e.getX(),R),b=wz(e.getY(),R);for(var c:sounding.sheet)if(a>=c.x()-64&&a<c.x()+64&&b>=c.z()-64&&b<c.z()+64)return c;return null;}
            Sheet(){addMouseListener(new MouseAdapter(){public void mousePressed(MouseEvent e){if(!copied){log.setText("Сначала скопируй готовую съёмку на ГП-1.");return;}goal=cell(e);detail=java.util.List.of();refresh();}});setToolTipText("");}
            public String getToolTipText(MouseEvent e){var c=cell(e);return c==null?null:"X/Z "+c.x()+" / "+c.z()+"   MAG, EM, GR: "+Arrays.toString(c.values());}
            protected void paintComponent(Graphics g){super.paintComponent(g);
                for(var c:sounding.sheet){int m=channel(layer.getSelectedIndex(),c.values()),v=c.values()[m];
                    int u=screen(c.x()-64,left(),R),t=screen(c.z()-64,top(),R),w=screen(c.x()+64,left(),R)-u,h=screen(c.z()+64,top(),R)-t;
                    g.setColor(new Color(0x233541));g.fillRect(u,t,w-1,h-1);
                    if(v!=0){g.setColor(new Color(CHANNEL[m]|((int)(55+200*sqrt(abs(v)/100.0))<<24),true));g.fillRect(u,t,w-1,h-1);if(v<0){g.setColor(INK);g.drawLine(u+2,t+h-3,u+w-4,t+h-3);}}
                    if(c==goal){g.setColor(GOLD);g.drawRect(u,t,w-1,h-1);}
                }
                cross(g,x,z,R,INK);label(g,(copied?"ГП-1 • копия":"ГС-1 • прогноз")+"   R1536   /   128 м");
                int i=0;for(String s:new String[]{"MAG","EM","GR"}){g.setColor(new Color(CHANNEL[i]));g.drawString(s,14+42*i++,getHeight()-8);}g.setColor(INK);g.drawString("черта — минус",150,getHeight()-8);
            }
        }
        final class Local extends Canvas {
            Local(){addMouseListener(new MouseAdapter(){public void mousePressed(MouseEvent e){int a=wx(e.getX(),128),b=wz(e.getY(),128);if(abs(a)<=128&&abs(b)<=128)walkTo(x+a,z+b);}});}
            protected void paintComponent(Graphics g){super.paintComponent(g);
                var map=new BufferedImage(128,128,BufferedImage.TYPE_INT_RGB);
                for(int i=0;i<128;i++)for(int j=0;j<128;j++){int h=world.surface(x+2*i-128,z+2*j-128);int v=clamp((h-45)*3,0,145);map.setRGB(i,j,new Color(22+v/2,40+v,45+v/2).getRGB());}
                g.drawImage(map,left(),top(),side(),side(),null);g.setColor(new Color(0xaaffffff,true));
                g.setClip(left(),top(),side(),side());Point last=null;for(var p:trail){if(last!=null)g.drawLine(screen(last.x-x,left(),128),screen(last.y-z,top(),128),screen(p.x-x,left(),128),screen(p.y-z,top(),128));last=p;}
                g.drawOval(screen(-32,left(),128),screen(-32,top(),128),side()/4,side()/4);for(var c:detail){int u=screen(c.x()-x,left(),128),v=screen(c.z()-z,top(),128);
                    g.setColor(BG);g.fillRect(u-14,v-19,32,15);g.setColor(new Color(CHANNEL[detailChannel]));g.drawString(""+c.values()[detailChannel],u-10,v-7);}
                if(drill!=null)for(var h:drill.rig.holes.values())cross(g,h.site.x()-x,h.site.z()-z,128,Color.CYAN);
                cross(g,0,0,128,INK);if(goal!=null)cross(g,goal.x()-x,goal.z()-z,128,GOLD);g.setClip(null);label(g,"Рельеф   •   кольцо R32   •   цель жёлтым");
            }
        }
    }
    static final String[] ListKeys={"W","A","S","D","H"};
    final class AtlasView extends JPanel {
        final ArrayList<Lens> order=new ArrayList<>();
        final JComboBox<String> filter=new JComboBox<>(),axis=new JComboBox<>(new String[]{"X–Y","Z–Y","X–Z","Запас / колонка"});
        final JSlider slice=new JSlider();final JLabel info=new JLabel(),stats=new JLabel(),sliceLabel=new JLabel();
        final RegionMap map=new RegionMap();final Section section=new Section(false),reference=new Section(true);
        final JComboBox<String> horizon=new JComboBox<>(new String[]{"Все горизонты","Неглубокие","Около Y=0","У бедрока"});
        final JCheckBox compare=new JCheckBox("Сравнить с 0.13.0");
        final JLabel heights=new JLabel();final JPanel left=new JPanel(new CardLayout());
        final Industrial baseline;
        Lens selected,paired;int index;
        AtlasView(String preset)throws IOException{super(new BorderLayout());
            baseline=world.mode.horizons()?new Industrial(world.seed,preset,Mode.PLANE,0,0):null;
            horizon.setEnabled(baseline!=null);compare.setEnabled(false);
            filter.addItem("Все промышленные");world.bodies.stream().map(l->l.d.family().name()).distinct().sorted().forEach(filter::addItem);
            slice.setPreferredSize(new Dimension(140,24));
            add(row(filter,horizon,button("◀",()->select(index-1)),button("▶",()->select(index+1)),axis,slice,sliceLabel),BorderLayout.NORTH);
            left.add(map,"map");left.add(reference,"compare");
            var maps=new JPanel(new GridLayout(1,2,4,0));maps.add(left);maps.add(section);add(maps);
            var foot=new JPanel(new GridLayout(3,1));foot.add(info);foot.add(stats);foot.add(row(compare,heights));add(foot,BorderLayout.SOUTH);
            filter.addActionListener(e->populate());horizon.addActionListener(e->populate());compare.addActionListener(e->refresh());
            axis.addActionListener(e->range());slice.addChangeListener(e->refresh());
        }
        void populate(){order.clear();for(var l:world.bodies)if(abs(l.d.x())<=8192&&abs(l.d.z())<=8192
                &&(horizon.getSelectedIndex()==0||(!Starter.is(l.d)&&horizon.getSelectedIndex()==1+l.horizon.ordinal()))
                &&(filter.getSelectedIndex()==0?!Starter.is(l.d):l.d.family().name().equals(filter.getSelectedItem())))order.add(l);
            order.sort(Comparator.comparingDouble(l->hypot(l.d.x(),l.d.z())));select(0);}
        void select(int n){
            if(order.isEmpty()){
                selected=paired=null;compare.setEnabled(false);slice.setEnabled(false);info.setText("  Нет тел. Измени семейство или горизонт.");
                stats.setText("");heights.setText("");sliceLabel.setText("");refresh();return;
            }
            index=floorMod(n,order.size());selected=order.get(index);var d=selected.d;var f=d.family();var s=world.stats(selected);
            paired=baseline==null||Starter.is(d)?null:baseline.bodies.stream().filter(l->l.d.seed()==d.seed()&&l.d.x()==d.x()&&l.d.z()==d.z()).findFirst().orElse(null);
            compare.setEnabled(paired!=null);
            var c=Scene.terrain(d.x(),d.z(),world.seed);int top=world.surface(d.x(),d.z());
            var b=selected.shape(0,0,c,c.surface());int roof=min(top,b.top());
            heights.setText((Starter.is(d)?"Старт":selected.horizon.label)+"  •  центр: поверхность Y"+top+", кровля Y"+roof+", подошва Y"+b.bottom()+"  •  покрытие "+(top-roof)+" м, мощность "+(roof-b.bottom()+1)+" м");
            info.setText("  "+(index+1)+"/"+order.size()+"   •   "+d.area().site().type().name()+" / "+d.area().type().name()+" / "+f.name()+"   •   X/Z "+d.x()+" / "+d.z()+"   •   "+round(hypot(d.x(),d.z()))+" м   •   "+f.width()+" × "+f.length()+" × "+f.thickness()+"   •   руда на глубине "+s.minCover()+"…"+s.maxCover()+" м");
            var text=new StringJoiner("   ");for(int i=0;i<s.ores().length;i++)text.add(f.ores().ids().get(i)+" "+s.ores()[i]);
            stats.setText(String.format("  Оценка до вскрыши ≈ %,d   •   факт %,d / %,d (%.1f%%)   •   на поверхности %,d   •   %s",round(selected.estimate()),s.total(),s.eligible(),s.fill(),s.exposed(),text));
            map.repaint();range();}
        void refresh(){
            boolean both=compare.isSelected()&&paired!=null;
            ((CardLayout)left.getLayout()).show(left,both?"compare":"map");
            if(both)reference.updateImage();section.updateImage();map.repaint();
        }
        void range(){if(selected==null)return;int a=axis.getSelectedIndex(),r=a==0?selected.rz:selected.rx;
            slice.setEnabled(a!=3);slice.setMinimum(a==2?Scene.LOW:-r);slice.setMaximum(a==2?Scene.HIGH:r-1);
            var f=selected.d.family();slice.setValue(a==2?selected.roof(selected.anchor())-f.thickness()/2:0);refresh();}
        final class RegionMap extends Canvas {
            BufferedImage base;
            RegionMap(){addMouseListener(new MouseAdapter(){public void mousePressed(MouseEvent e){int x=wx(e.getX(),8192),z=wz(e.getY(),8192);double best=Double.MAX_VALUE;int n=0;
                for(int i=0;i<order.size();i++){var d=order.get(i).d;double r=hypot(d.x()-x,d.z()-z);if(r<best){best=r;n=i;}}select(n);}});}
            protected void paintComponent(Graphics g){super.paintComponent(g);if(selected==null)return;
                if(base==null){base=new BufferedImage(256,256,BufferedImage.TYPE_INT_RGB);for(int i=0;i<256;i++)for(int j=0;j<256;j++)base.setRGB(i,j,new Color(world.plan.region.province(i*64-8160,j*64-8160).type().rgb()).darker().getRGB());}
                g.drawImage(base,left(),top(),side(),side(),null);var seen=new HashSet<tsu.geology.Region.Area>();
                for(var l:order){var d=l.d;var a=d.area();if(seen.add(a)){int r=a.type().radius();g.setColor(new Color(0x60ffffff,true));g.drawOval(screen(a.x()-r,left(),8192),screen(a.z()-r,top(),8192),r*side()/8192,r*side()/8192);}
                    g.setColor(new Color(d.family().rgb()));g.fillOval(screen(d.x(),left(),8192)-2,screen(d.z(),top(),8192)-2,5,5);}
                cross(g,0,0,8192,INK);cross(g,selected.d.x(),selected.d.z(),8192,GOLD);label(g,"Провинции  •  ±8192 м");
            }
        }
        final class Section extends Canvas {
            BufferedImage image;
            final boolean old;
            Section(boolean old){this.old=old;}
            void updateImage(){if(selected==null){image=null;repaint();return;}
                var l=old?paired:selected;var scene=old?baseline:world;
                var d=l.d;int a=axis.getSelectedIndex(),k=slice.getValue();
                if(!old)sliceLabel.setText(a==3?"блоков":a==2?"Y="+k:a==0?"Z="+(d.z()+k):"X="+(d.x()+k));
                int w=2*(a==1?selected.rz:selected.rx),h=a<2?Scene.HEIGHT:2*selected.rz;
                image=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);int[] counts=new int[w*h];
                for(int i=0;i<w;i++)for(int j=0;j<(a<2?1:h);j++){
                    int x=d.x()+(a==1?k:i-w/2),z=d.z()+(a==0?k:a==1?i-w/2:j-h/2);var c=Scene.terrain(x,z,scene.seed);int top=scene.surface(x,z);
                    if(a<2)for(int y=Scene.LOW;y<=Scene.HIGH;y++)image.setRGB(i,Scene.HIGH-y,host(c,top,y));
                    else image.setRGB(i,j,a==2?host(c,top,k):0x1d303b);
                }
                int x0=d.x()+(a==1?k:-selected.rx),x1=d.x()+(a==1?k:selected.rx-1),z0=d.z()+(a==0?k:-selected.rz),z1=d.z()+(a==0?k:selected.rz-1);
                for(int cx=x0>>4;cx<=x1>>4;cx++)for(int cz=z0>>4;cz<=z1>>4;cz++)for(var b:scene.chunk(cx,cz)){
                    if(b.owner()!=l||b.x()<x0||b.x()>x1||b.z()<z0||b.z()>z1||a==2&&b.y()!=k)continue;
                    int i=a==1?b.z()-z0:b.x()-x0,j=a<2?Scene.HIGH-b.y():b.z()-z0;
                    if(a==3)counts[j*w+i]++;else image.setRGB(i,j,ORE.get(b.id()));
                }
                if(a==3){int peak=Arrays.stream(counts).max().orElse(0);if(!old)sliceLabel.setText("макс. "+peak);
                    if(paired!=null&&compare.isSelected())peak=max(selected.d.family().thickness(),paired.d.family().thickness());for(int i=0;i<counts.length;i++)if(counts[i]>0)image.setRGB(i%w,i/w,Color.HSBtoRGB(.53f,.7f,.25f+.75f*counts[i]/peak));}
                repaint();}
            int host(Scene.Ground c,int top,int y){return y>top?0x233948:y<c.floor()?0x080c10:!c.replaceable(y)?0x11151c:y==top?0x789550:0x50545c;}
            protected void paintComponent(Graphics g){super.paintComponent(g);if(image==null)return;
                double f=min((getWidth()-78.)/image.getWidth(),(getHeight()-60.)/image.getHeight());int w=(int)(image.getWidth()*f),h=(int)(image.getHeight()*f);
                int left=(getWidth()-w)/2,top=(getHeight()-h)/2;g.drawImage(image,left,top,w,h,null);
                label(g,(old?"0.13.0 • наклон":world.mode.label)+"   /   "+image.getWidth()+" × "+image.getHeight()+" м  •  "+(axis.getSelectedIndex()<2?"высота Y":"север сверху"));
                if(axis.getSelectedIndex()<2)for(int y:new int[]{80,64,32,0,-32,-60}){
                    int v=top+(int)round((Scene.HIGH-y+.5)*h/Scene.HEIGHT);
                    g.setColor(y==0||y==-60?GOLD:INK);g.drawString(""+y,left-32,v+4);g.drawLine(left-6,v,left-1,v);
                    if(y==0||y==-60){g.setColor(new Color(0x70ffcf64,true));for(int x=left;x<left+w;x+=10)g.drawLine(x,v,min(left+w,x+4),v);}
                }
                int n=0;for(String id:ListOres){g.setColor(new Color(ORE.get(id)));g.drawString(id,16+55*n++,getHeight()-10);}
            }
        }
    }
    static final String[] ListOres={"Fe","Cu","Coal","Ni","Co"};
    static JFrame window()throws IOException{
        var f=new JFrame("TSUGeology  •  Разведочное бурение и керны 0.14.0");var app=new IndustrialApp();
        f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);f.setContentPane(app);f.pack();f.setMinimumSize(new Dimension(980,620));f.setLocationRelativeTo(null);f.setVisible(true);return f;
    }
    public static void main(String[] args){SwingUtilities.invokeLater(()->{try{window();}catch(Exception e){throw new RuntimeException(e);}});}
}
