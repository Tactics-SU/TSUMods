package tsu.geology.sim;

import tsu.geology.*;
import tsu.geology.Region.Deposit;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.*;
import javax.swing.*;
import static java.lang.Math.*;

final class FieldMap extends JPanel {
    final Station station;
    final Set<Integer> keys=new HashSet<>();
    final ArrayList<Point> probes=new ArrayList<>();
    double x,z,cx,cz,span=4800;
    int speed=64,range=32,depth;
    double gain=1;
    boolean walking,follow,local,engineering,sound;
    Point target;
    String trend="—",sample="H · взять пробу";
    Prospecting.Reading reading;
    double since,beep;
    final ArrayDeque<tsu.geology.sim.api.GroundVibrations.Pulse> pulses=new ArrayDeque<>();
    FieldMap(Station station){
        this.station=station;setFocusable(true);setBackground(new Color(0x101e29));
        station.subscribe(pulses::addLast);
        addFocusListener(new FocusAdapter(){public void focusLost(FocusEvent e){keys.clear();}});
        addKeyListener(new KeyAdapter(){
            public void keyPressed(KeyEvent e){
                int k=e.getKeyCode();if(!keys.add(k))return;
                switch(k){case KeyEvent.VK_H->hammer();case KeyEvent.VK_ESCAPE->walking=false;
                    case KeyEvent.VK_SPACE->center(local?180:station.sheet().radius*2.25);}
            }
            public void keyReleased(KeyEvent e){keys.remove(e.getKeyCode());}
        });
        var mouse=new MouseAdapter(){
            Point last;
            public void mousePressed(MouseEvent e){requestFocusInWindow();last=e.getPoint();}
            public void mouseDragged(MouseEvent e){
                follow=false;cx-=(e.getX()-last.x)/scale();cz-=(e.getY()-last.y)/scale();last=e.getPoint();clampView();repaint();
            }
            public void mouseClicked(MouseEvent e){
                int a=limit(cx+(e.getX()-getWidth()*.5)/scale()),b=limit(cz+(e.getY()-getHeight()*.5)/scale());
                if(engineering&&e.getClickCount()==2){section(a,b);return;}
                int i=station.sheet().index(a,b);
                walking=SwingUtilities.isRightMouseButton(e);
                if(!walking&&!local&&i>=0&&!Float.isNaN(station.sheet().received[i])){
                    a=station.sheet().x(i);b=station.sheet().z(i);
                }
                target=new Point(a,b);repaint();
            }
            public void mouseWheelMoved(MouseWheelEvent e){
                double old=scale();span=Math.clamp(span*pow(1.32,e.getPreciseWheelRotation()),60,20000);
                cx+=(e.getX()-getWidth()*.5)*(1/old-1/scale());cz+=(e.getY()-getHeight()*.5)*(1/old-1/scale());
                follow=false;clampView();repaint();
            }
        };
        addMouseListener(mouse);addMouseMotionListener(mouse);addMouseWheelListener(mouse);
    }
    void center(double metres){follow=true;cx=x;cz=z;span=metres;requestFocusInWindow();repaint();}
    void overview(){follow=false;cx=cz=0;span=station.sheet().radius*2.25;repaint();}
    int limit(double n){return Math.clamp((int)round(n),-8192,8192);}
    void clampView(){cx=Math.clamp(cx,-8192,8192);cz=Math.clamp(cz,-8192,8192);}
    int bx(){return limit(x);}int bz(){return limit(z);}
    int y(){return station.world.surface(bx(),bz())-depth;}
    double scale(){return min(getWidth(),getHeight())/span;}
    int u(double a){return (int)round(getWidth()*.5+(a-cx)*scale());}
    int v(double a){return (int)round(getHeight()*.5+(a-cz)*scale());}
    int key(int k){return keys.contains(k)?1:0;}
    void tick(double dt){
        station.tick(dt);
        while(!pulses.isEmpty()&&station.clock-pulses.getFirst().seconds()>=6)pulses.removeFirst();
        double dx=key(KeyEvent.VK_D)-key(KeyEvent.VK_A),dz=key(KeyEvent.VK_S)-key(KeyEvent.VK_W);
        if(dx!=0||dz!=0){walking=false;follow=true;}
        double step=dt*speed;
        if(walking&&target!=null){dx=target.x-x;dz=target.y-z;if(hypot(dx,dz)<=step){step=hypot(dx,dz);walking=false;}}
        double len=hypot(dx,dz);
        if(len>0){x=Math.clamp(x+step*dx/len,-8192,8192);z=Math.clamp(z+step*dz/len,-8192,8192);}
        if(follow){cx=x;cz=z;}
        since+=dt;beep-=dt;
        if(local&&station.battery>0){
            station.battery=max(0,station.battery-dt*.2);
            if(since>=.2){
                var next=station.world.measure(station.method,bx(),y(),bz(),range);
                double delta=reading==null?0:abs(next.strength())-abs(reading.strength());
                trend=abs(delta)<.002?"стабильно":delta>0?"растёт":"слабеет";reading=next;since=0;
                if(sound&&beep<=0&&strength()>.02){Toolkit.getDefaultToolkit().beep();beep=1.6-1.3*strength();}
            }
        }else reading=null;
        repaint();
    }
    double strength(){return reading==null?0:min(1,abs(reading.strength())*gain);}
    static String bearing(double dx,double dz){
        if(hypot(dx,dz)<.001)return "здесь";
        return new String[]{"С ↑","СВ ↗","В →","ЮВ ↘","Ю ↓","ЮЗ ↙","З ←","СЗ ↖"}[floorMod((int)round(atan2(dx,-dz)*4/PI),8)];
    }
    String area(){
        if(target==null)return "ЛКМ · выбрать район";
        var a=station.sheet();int i=a.index(target.x,target.y);
        String sig=i<0||Float.isNaN(a.received[i])?"нет данных":"%+.1f%%".formatted(a.received[i]*100);
        return "%s   %.0f м   ·   %s".formatted(bearing(target.x-x,target.y-z),target.distance(x,z),sig);
    }
    String signal(){
        if(!local)return "Прогноз · ячейка "+station.sheet().cell+" м";
        if(station.battery<=0)return "Разряжен";
        if(reading==null)return "Измерение…";
        if(strength()<.01)return "На уровне фона";
        return "%s%.1f%%  %s  ·  %s".formatted(reading.strength()<0?"−":"+",100*strength(),bearing(reading.east(),reading.south()),trend);
    }
    void hammer(){
        var counts=station.world.hammer(bx(),y(),bz());
        var line=new StringJoiner("   ");
        counts.forEach((id,n)->line.add(id+":"+(engineering?n:n<5?"следы":n<40?"мало":n<200?"заметно":"много")));
        sample="Y"+y()+" · "+(counts.isEmpty()?"нет признаков":line.toString());
        probes.add(new Point(bx(),bz()));
    }
    void section(int a,int b){
        var d=station.world.sources.stream().map(Prospecting.Source::body).min(Comparator.comparingDouble(p->hypot(p.x()-a,p.z()-b))).orElseThrow();
        if(hypot(d.x()-a,d.z()-b)<max(12/scale(),max(d.family().width(),d.family().length())*.7))
            Regional.window("Разрез 192 × 192 м   /   "+Regional.describe(d),Regional.local(d,new Scene(station.world,d),true));
    }
    final Map<Deposit,Path2D> outlines=new HashMap<>();
    Path2D contour(Deposit d){
        var path=new Path2D.Double();var f=d.family();var g=new Geology(f.profile(d.seed()),Starter.is(d));
        for(int i=0;i<80;i++){
            double angle=2*PI*i/80;int x=0,z=0;
            for(int j=50;j>=0;j--){
                x=(int)round(cos(angle)*f.width()*j/100);z=(int)round(sin(angle)*f.length()*j/100);
                var body=g.body(x,z,Scene.terrain(d.x()+x,d.z()+z,station.world.seed));
                if(body.top()>=body.bottom())break;
            }
            if(i==0)path.moveTo(x,z);else path.lineTo(x,z);
        }
        path.closePath();return path;
    }
    // A small rolling tile cache keeps the relief independent of hidden ore positions.
    final Map<Point,java.awt.image.BufferedImage> relief=new LinkedHashMap<>(128,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<Point,java.awt.image.BufferedImage> e){return size()>96;}
    };
    java.awt.image.BufferedImage tile(Point start){
        var image=new java.awt.image.BufferedImage(64,64,java.awt.image.BufferedImage.TYPE_INT_RGB);
        for(int j=0;j<64;j++)for(int i=0;i<64;i++){
            int x=start.x+i,z=start.y+j,h=station.world.surface(x,z);
            int light=(h-48)*2+(station.world.surface(x-1,z-1)-h)*5;
            if(h%5==0)light-=10;
            image.setRGB(i,j,max(8,light+5)<<16|max(24,light+47)<<8|max(20,light+39));
        }
        return image;
    }
    void drawRelief(Graphics2D g){
        int x0=(int)floor((cx-getWidth()*.5/scale())/64)*64;
        int z0=(int)floor((cz-getHeight()*.5/scale())/64)*64;
        for(int i=x0;u(i)<getWidth();i+=64)for(int j=z0;v(j)<getHeight();j+=64)
            g.drawImage(relief.computeIfAbsent(new Point(i,j),this::tile),u(i),v(j),u(i+64)-u(i),v(j+64)-v(j),null);
    }
    void instrument(Graphics2D g){
        int bottom=getHeight()-12;
        g.setColor(new Color(0xee101e29,true));g.fillRoundRect(12,bottom-82,346,82,16,16);
        g.setColor(new Color(0x9ec5d1));g.drawString(Prospecting.Method.values()[station.method]+"    /    "+(local?"РАЗВЕДКА · Y "+y():"ПРОГНОЗ"),26,bottom-61);
        g.setColor(Color.WHITE);g.setFont(g.getFont().deriveFont(Font.BOLD,15f));g.drawString(local?signal():area(),26,bottom-39);
        g.setFont(g.getFont().deriveFont(Font.PLAIN,12f));
        if(local){
            g.setColor(new Color(0x304656));g.fillRect(26,bottom-25,308,7);
            g.setColor(new Color(0x59ffdd));g.fillRect(26,bottom-25,(int)(308*strength()),7);
            if(strength()>=.01&&reading!=null&&hypot(reading.east(),reading.south())>.001){
                g.translate(u(x),v(z));g.rotate(atan2(reading.south(),reading.east()));
                g.fillPolygon(new int[]{29,14,18,14},new int[]{0,-7,0,7},4);
            }
        }else g.drawString("Ячейка "+station.sheet().cell+" м    ·    "+(walking?"в пути":"ПКМ — идти к точке"),26,bottom-16);
    }
    protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics);var g=(Graphics2D)graphics.create();var a=station.sheet();
        int left=u(-a.radius),top=v(-a.radius),size=(int)round(2*a.radius*scale());
        boolean terrain=local&&span<=280&&getWidth()/scale()<720&&getHeight()/scale()<720;
        if(terrain)drawRelief(g);else g.drawImage(a.map,left,top,size,size,null);
        g.setColor(new Color(0x304656));int grid=16;while(grid*scale()<48)grid*=2;
        for(int i=-8192;i<=8192;i+=grid){g.drawLine(u(i),0,u(i),getHeight());g.drawLine(0,v(i),getWidth(),v(i));}
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0x86a8b8));g.drawOval(left,top,size,size);
        if(engineering)for(var p:pulses){
            // Illustrative motion only; consumers set their own detection model.
            double age=station.clock-p.seconds();int r=(int)round(220*age*scale());
            g.setColor(new Color(255,176,77,(int)(240*(1-age/6)*p.intensity())));
            g.drawOval(u(p.x())-r,v(p.z())-r,2*r,2*r);
        }
        if(engineering)for(var src:station.world.sources){
            var d=src.body();int px=u(d.x()),pz=v(d.z()),r=(int)(max(d.family().width(),d.family().length())*scale());
            if(px< -r||pz< -r||px>getWidth()+r||pz>getHeight()+r)continue;
            g.setColor(new Color(d.family().rgb()));
            if(r<6)g.fillOval(px-2,pz-2,5,5);else{
                var t=AffineTransform.getTranslateInstance(px,pz);t.scale(scale(),scale());g.draw(t.createTransformedShape(outlines.computeIfAbsent(d,this::contour)));
                if(r>22)g.drawString(String.join("/",d.family().ores().ids())+" "+d.x()+", "+d.z(),px+4,pz-5);
            }
        }
        g.setColor(Color.WHITE);g.drawRect(u(0)-5,v(0)-5,10,10);
        for(var p:probes)g.drawOval(u(p.x)-3,v(p.y)-3,6,6);
        if(target!=null){g.setColor(new Color(0xffcb74));g.drawLine(u(x),v(z),u(target.x),v(target.y));g.drawOval(u(target.x)-7,v(target.y)-7,14,14);}
        g.setColor(new Color(0x59ffdd));int r=(int)round(range*scale());
        if(local&&station.battery>0)g.drawOval(u(x)-r,v(z)-r,2*r,2*r);
        g.fillOval(u(x)-5,v(z)-5,11,11);
        g.setColor(new Color(0xe5101e29,true));g.fillRoundRect(10,10,350,48,12,12);g.setColor(Color.WHITE);
        g.drawString("С ↑    X "+bx()+"    Z "+bz()+"    ·    сетка "+grid+" м",20,30);
        g.drawString(engineering?"ИНЖЕНЕР   ·   двойной щелчок — разрез":terrain?"Рельеф   /   круг — дальность прибора":"Прогноз   /   тёмный — нет данных",20,48);
        instrument(g);g.dispose();
    }
}
