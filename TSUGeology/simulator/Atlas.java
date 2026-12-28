package tsu.geology.sim;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import static tsu.geology.sim.Scene.*;

final class Atlas extends JPanel {
    static final Color BG=new Color(0x101b23), INK=new Color(0xe4eeed), TEAL=new Color(0x72dec9);
    static final int[] COLORS={0x203a4b,0x546471,0x08121b,0x303142,0xff9754,0x55ead2};
    final BufferedImage map=new BufferedImage(SIZE,SIZE,BufferedImage.TYPE_INT_RGB);
    BufferedImage section;
    final JLabel status;
    Scene scene;
    int mode, y=8;
    boolean grid=true;
    Point a=new Point(16,HALF), b=new Point(SIZE-17,HALF), grab;
    double zoom=1, panX,panZ;
    int left,top,side;
    static int reserveColor(int v) {
        return Color.HSBtoRGB(.49f-.44f*v/Scene.HEIGHT,.68f,.95f);
    }
    Atlas(JLabel status) {
        this.status=status;
        setBackground(BG);
        MouseAdapter mouse=new MouseAdapter() {
            public void mousePressed(MouseEvent e) {
                if (!inside(e)) return;
                if (SwingUtilities.isRightMouseButton(e)) { a=cell(e); b=a; updateSection(); }
                else grab=e.getPoint();
            }
            public void mouseReleased(MouseEvent e) { grab=null; }
            public void mouseDragged(MouseEvent e) {
                if (SwingUtilities.isRightMouseButton(e)) { b=cell(e); updateSection(); }
                else if (grab!=null) {
                    panX+=e.getX()-grab.x; panZ+=e.getY()-grab.y; grab=e.getPoint(); clamp();
                }
                mouseMoved(e);
            }
            public void mouseMoved(MouseEvent e) {
                if (!inside(e) || scene==null) return;
                Point p=cell(e);
                int k=p.y*SIZE+p.x;
                int h=scene.ground[k].surface();
                String material=scene.label(scene.at(p.x-HALF,y,p.y-HALF));
                status.setText(" X %d   Z %d    /    поверхность %d    /    в колонке %d руды    /    Y %d: %s"
                    .formatted(p.x-HALF+scene.centerX,p.y-HALF+scene.centerZ,h,scene.reserves[k],y,material));
            }
            public void mouseWheelMoved(MouseWheelEvent e) {
                if (!inside(e)) return;
                double old=zoom;
                zoom=Math.clamp(zoom*Math.pow(1.18,-e.getWheelRotation()),1,16);
                panX+=(e.getX()-left-side*.5-panX)*(1-zoom/old);
                panZ+=(e.getY()-top-side*.5-panZ)*(1-zoom/old);
                clamp();
            }
        };
        addMouseListener(mouse); addMouseMotionListener(mouse); addMouseWheelListener(mouse);
    }
    void clamp() {
        double bound=(zoom-1)*side*.5;
        panX=Math.clamp(panX,-bound,bound); panZ=Math.clamp(panZ,-bound,bound); repaint();
    }
    boolean inside(MouseEvent e) { return new Rectangle(left,top,side,side).contains(e.getPoint()); }
    double scale() { return side*zoom/SIZE; }
    double originX() { return left+panX+side*(1-zoom)*.5; }
    double originZ() { return top+panZ+side*(1-zoom)*.5; }
    Point cell(MouseEvent e) {
        return new Point(Math.clamp((int)((e.getX()-originX())/scale()),0,SIZE-1),
                         Math.clamp((int)((e.getY()-originZ())/scale()),0,SIZE-1));
    }
    void updateMap() {
        if (scene==null) return;
        for (int k=0;k<SIZE*SIZE;k++) {
            int v=scene.reserves[k], h=scene.ground[k].surface();
            int color=switch(mode) {
                case 0 -> v==0 ? 0x20303b+(h-48)*0x010101 :
                        reserveColor(v);
                case 1 -> scene.color(scene.blocks[k*Scene.HEIGHT+y-LOW]);
                default -> {
                    byte m=scene.blocks[k*Scene.HEIGHT+h-LOW];
                    yield m==ROCK ? 0x20303b+(h-48)*0x010101 : scene.color(m);
                }
            };
            map.setRGB(k%SIZE,k/SIZE,color);
        }
        repaint();
    }
    void updateSection() {
        if (scene==null) return;
        int n=(int)Math.round(a.distance(b));
        section=new BufferedImage(n+1,Scene.HEIGHT,BufferedImage.TYPE_INT_RGB);
        for (int i=0;i<=n;i++) {
            double t=i/(double)Math.max(1,n);
            int x=(int)Math.round(a.x+(b.x-a.x)*t)-HALF;
            int z=(int)Math.round(a.y+(b.y-a.y)*t)-HALF;
            for (int h=LOW;h<=HIGH;h++) section.setRGB(i,HIGH-h,scene.color(scene.at(x,h,z)));
        }
        repaint();
    }
    static void text(Graphics2D g,String s,int x,int y,Color color) { g.setColor(color);g.drawString(s,x,y); }
    @Override protected void paintComponent(Graphics original) {
        super.paintComponent(original);
        if (scene==null) return;
        Graphics2D g=(Graphics2D)original.create();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,13));
        left=16; top=48; side=Math.max(1,Math.min(getHeight()-114,(getWidth()-78)/2));
        int right=left+side+52, width=Math.max(1,getWidth()-right-16);
        text(g,"01    ПЛАН     /     192 × 192     /     ×%.1f".formatted(zoom),left,29,TEAL);
        text(g,"02    РАЗРЕЗ    A — B     /     %.1f бл.".formatted(a.distance(b)),right,29,TEAL);
        Graphics2D m=(Graphics2D)g.create();
        m.clipRect(left,top,side,side);
        m.translate(originX(),originZ()); m.scale(scale(),scale());
        m.drawImage(map,0,0,null);
        m.setStroke(new BasicStroke((float)(1/scale())));
        if (grid) for (int i=0;i<=SIZE;i+=16) {
            m.setColor(new Color(255,255,255,i==HALF?110:42));
            int u=i-(scene.centerX&15),v=i-(scene.centerZ&15);
            m.drawLine(u,0,u,SIZE);m.drawLine(0,v,SIZE,v);
        }
        m.setColor(Color.WHITE);
        m.draw(new java.awt.geom.Line2D.Double(a.x+.5,a.y+.5,b.x+.5,b.y+.5));m.dispose();
        for (Point p:new Point[]{a,b}) {
            int px=(int)(originX()+(p.x+.5)*scale()), pz=(int)(originZ()+(p.y+.5)*scale());
            if (new Rectangle(left,top,side,side).contains(px,pz)) {
                g.setColor(BG);g.fillOval(px-10,pz-10,21,21);text(g,p==a?"A":"B",px-4,pz+5,INK);
            }
        }
        double s=Math.min(width/(double)section.getWidth(),side/(double)Scene.HEIGHT);
        int w=Math.max(2,(int)(section.getWidth()*s)),h=(int)(Scene.HEIGHT*s);
        int x=right+(width-w)/2, z=top+(side-h)/2;
        g.drawImage(section,x,z,w,h,null);
        g.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,13));
        for (int level=80;level>=LOW;level-=16) {
            int row=z+(HIGH-level)*h/Scene.HEIGHT;
            if (grid) { g.setColor(new Color(255,255,255,38));g.drawLine(x,row,x+w,row); }
            text(g,""+level,x-30,row+5,INK);
        }
        int row=z+(int)((HIGH-y+.5)*h/Scene.HEIGHT);
        g.setColor(new Color(255,255,255,160));g.drawLine(x,row,x+w,row);
        text(g,"Y "+y,x+4,Math.clamp(row-4,z+14,z+h-2),INK);
        int base=top+side+22;
        if (mode==0) {
            text(g,"Блоков",left,base,INK);
            for(int i=1;i<=Scene.HEIGHT;i++) {
                g.setColor(new Color(reserveColor(i)));
                g.drawLine(left+70+i,base-11,left+70+i,base);
            }
            text(g,"1",left+57,base,INK);text(g,"160",left+236,base,INK);
        } else text(g,mode==1?"Слой Y = "+y:"Открытые выходы на рельефе",left,base,INK);
        text(g,"A (%d, %d)     →     B (%d, %d)".formatted(a.x-HALF+scene.centerX,a.y-HALF+scene.centerZ,b.x-HALF+scene.centerX,b.y-HALF+scene.centerZ),right,base,INK);
        int px=left;
        for (int i:new int[]{ROCK,CAVE,BED,AIR}) {
            g.setColor(new Color(COLORS[i]));g.fillRect(px,base+16,14,14);
            text(g,scene.label(i),px+21,base+28,INK);px+=106;
        }
        g.dispose();
    }
}
