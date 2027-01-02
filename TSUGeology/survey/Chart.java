package tsu.geology.mod;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import javax.swing.*;
import static tsu.geology.mod.Basin.Point;

final class Chart extends JPanel {
    final Basin world;Point center,chosen;int span=3584;
    Sheet sheet,prior;boolean smooth,lines,depth,truth;
    Runnable changed=()->{};java.util.function.Consumer<Graphics2D> markers=g->{};
    final JLabel readout=new JLabel("Клик — точка · колесо — масштаб · ПКМ — центр");
    Chart(Basin b){
        world=b;center=chosen=b.home;setBackground(new Color(0x101a24));
        var mouse=new MouseAdapter(){
            public void mousePressed(MouseEvent e){var p=point(e.getX(),e.getY());if(!world.inside(p))return;
                if(SwingUtilities.isRightMouseButton(e))center=p;else chosen=p;changed.run();repaint();}
            public void mouseWheelMoved(MouseWheelEvent e){var p=point(e.getX(),e.getY());span=Math.clamp((int)(span*Math.pow(1.3,e.getWheelRotation())),128,4096);var q=point(e.getX(),e.getY());center=center.move(p.x()-q.x(),p.z()-q.z());repaint();}
            public void mouseMoved(MouseEvent e){var p=point(e.getX(),e.getY());double v=value(p);
                readout.setText(" X: "+p.x()+"   Z: "+p.z()+"    "+(!b.inside(p)?"вне района":Double.isNaN(v)?(!b.allowed(p)?"старая геология":"нет данных"):String.format("%+.1f %s",v,depth?"м":""))+"    ·    "+span+" м по короткой стороне");}
        };addMouseListener(mouse);addMouseMotionListener(mouse);addMouseWheelListener(mouse);
    }
    double unit(){return span/(double)Math.max(1,Math.min(getWidth(),getHeight()));}
    Point point(int x,int y){return center.move((int)Math.round((x-getWidth()/2)*unit()),(int)Math.round((y-getHeight()/2)*unit()));}
    int x(Point p){return getWidth()/2+(int)Math.round((p.x()-center.x())/unit());}
    int z(Point p){return getHeight()/2+(int)Math.round((p.z()-center.z())/unit());}
    double value(Point p){return sheet==null?Double.NaN:sheet.value(p,smooth,depth,prior);}
    static int color(double v){int a=(int)Math.round(210*Math.sqrt(Math.min(1,Math.abs(v)/100)));
        return new Color(28+(v<0?0:a),48+(v<0?a*9/10:a/2),62+(v<0?a*4/5:0)).getRGB();}
    protected void paintComponent(Graphics g){
        super.paintComponent(g);int w=getWidth(),h=getHeight(),d=3;
        var image=new BufferedImage((w+d-1)/d,(h+d-1)/d,BufferedImage.TYPE_INT_RGB);
        int[] last=new int[image.getWidth()];java.util.Arrays.fill(last,-999);
        for(int j=0;j<image.getHeight();j++){
            int left=-999;
            for(int i=0;i<image.getWidth();i++){
                Point p=point(i*d,j*d);int c=0x101a24,k=-999;
                if(world.inside(p)){
                    boolean masked=!world.allowed(p);
                    if(masked)c=0x303443;
                    if(!masked||sheet!=null&&sheet.setup.width()==0){double v=value(p);if(!Double.isNaN(v)){
                        k=(int)Math.floor(Math.abs(v)/20);c=color(v);
                        if(lines&&((left!=-999&&left!=k)||(last[i]!=-999&&last[i]!=k)))c=0xd6e6e9;
                    }}
                    if(masked&&(i+j)%6==0)c=0x495061;
                    if(truth){var l=world.at(p);if(l!=null){var b=l.body(p.x(),p.z());if(b.top()>=b.bottom())c=(c&0xfefefe)/2+0x615278;}}
                }
                image.setRGB(i,j,c);left=last[i]=k;
            }
        }
        g.drawImage(image,0,0,image.getWidth()*d,image.getHeight()*d,null);
        markers.accept((Graphics2D)g);g.setColor(Color.WHITE);int u=x(chosen),v=z(chosen);g.drawOval(u-7,v-7,14,14);g.drawLine(u-12,v,u+12,v);g.drawLine(u,v-12,u,v+12);
        g.drawString("↑ N     бирюзовый −    ·    сине-зелёный 0    ·    оранжевый +    |    штрих — вне DEEP",12,20);
        if(truth)g.drawString("КОНТРОЛЬ · исходные тела модели",12,40);
    }
}
