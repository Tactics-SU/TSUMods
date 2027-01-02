package tsu.geology.mod;
import java.util.*;
import javax.swing.JComboBox;
import static tsu.geology.mod.Basin.Point;
import static tsu.geology.mod.Physics.*;

final class Station {
    final Physics field;final Sheet sheet;final ArrayList<Point> order=new ArrayList<>();
    final int az,angle,seconds;
    final double duration;final int rate,power,revision;int cursor;double elapsed;boolean paused;
    Station(Physics field,Point origin,Setup setup,int az,int angle,int seconds,int rate,int power,int date){
        this.az=az;this.angle=angle;this.seconds=seconds;
        this.field=field;this.rate=rate;this.power=power;revision=field.cuts.size();duration=seconds*angle/360.;
        sheet=new Sheet(setup,origin,"t"+date+" "+setup.method()+" / "+setup.step()+" #"+revision,0);
        int n=setup.radius()/setup.step();
        for(int i=-n;i<=n;i++)for(int j=-n;j<=n;j++){
            Point p=origin.move(i*setup.step(),j*setup.step());if(p.distance(origin)>setup.radius()||!field.world.inside(p))continue;
            double bearing=Math.toDegrees(Math.atan2(i,-j));
            if((i==0&&j==0)||Math.abs(Math.IEEEremainder(bearing-az,360))<=angle/2.)order.add(p);
        }
        order.sort(Comparator.comparingDouble(origin::distance));
    }
    boolean done(){return cursor==order.size();}
    long cost(){return Math.round(rate*elapsed);}
    void advance(double dt){
        if(paused||done())return;
        if(revision!=field.cuts.size()){paused=true;return;}
        elapsed=Math.min(duration,elapsed+dt);
        int end=elapsed>=duration?order.size():(int)(order.size()*elapsed/duration);
        while(cursor<end){var p=order.get(cursor++);var v=field.measure(p,sheet.setup);if(v!=null)sheet.samples.put(p,v);}
    }
    public String toString(){return sheet+" @"+sheet.origin.x()+","+sheet.origin.z();}
    static void install(Desk ui){
        var jobs=new JComboBox<Station>();var speed=new JComboBox<>(new Integer[]{1,10,60,300,1200});speed.setSelectedItem(60);
        var angle=new JComboBox<>(new Integer[]{360,180,90,45});var az=Desk.number(0,0,359,15);
        var seconds=Desk.number(1080,1,10000,30);var rate=Desk.number(320,0,1000000,80);var power=Desk.number(10,0,100,5);
        ui.local.addActionListener(e->seconds.setValue(ui.local.isSelected()?240:1080));
        ui.method.addActionListener(e->{int m=ui.method.getSelectedIndex();rate.setValue(new int[]{320,960,640,2400}[m]);power.setValue(new int[]{10,45,20,95}[m]);});
        jobs.setPreferredSize(new java.awt.Dimension(155,24));
        ui.row("Сектор °",angle);ui.row("Азимут от N °",az);ui.row("Круг, с",seconds);ui.row("FE/с",rate);ui.row("Воздействие /с",power);ui.row("Время ×",speed);ui.row("Станция",jobs);
        ui.panel.add(ui.button("Начать в точке",()->{
            var a=ui.setup();if(a.step()>a.radius()||a.radius()/a.step()>32){ui.note("Радиус: от 1 до 32 шагов");return;}
            var j=new Station(ui.field,ui.chart.chosen,a,Desk.val(az),(int)angle.getSelectedItem(),Desk.val(seconds),Desk.val(rate),Desk.val(power),(int)ui.time);
            jobs.addItem(j);jobs.setSelectedItem(j);ui.addSheet(j.sheet);ui.note(j+" · "+a.band()+" · R"+a.radius()+" σ"+a.width()+" · "+j.duration+" с");
        }));
        ui.panel.add(ui.button("Пауза / дальше",()->{var j=(Station)jobs.getSelectedItem();if(j!=null)j.paused=!j.paused;}));
        jobs.addActionListener(e->{var j=(Station)jobs.getSelectedItem();if(j!=null&&ui.pages.getItemCount()>0)ui.pages.setSelectedItem(j.sheet);});
        ui.repeat=()->{
            for(int i=0;i<jobs.getItemCount();i++){
                var old=jobs.getItemAt(i);if(old.sheet!=ui.chart.sheet)continue;
                var j=new Station(ui.field,old.sheet.origin,old.sheet.setup,old.az,old.angle,old.seconds,old.rate,old.power,(int)ui.time);
                jobs.addItem(j);jobs.setSelectedItem(j);ui.addSheet(j.sheet);ui.compare.setSelectedItem(old.sheet);return;
            }
            ui.note("Повтор доступен для новых съёмок, не игрового архива");
        };
        ui.chart.markers=g->{g.setColor(java.awt.Color.YELLOW);for(int i=0;i<jobs.getItemCount();i++){var p=jobs.getItemAt(i).sheet.origin;g.drawRect(ui.chart.x(p)-5,ui.chart.z(p)-5,10,10);}};
        var clock=new javax.swing.Timer(100,e->{double dt=.1*(int)speed.getSelectedItem();boolean active=false;long fe=0;int impact=0;
            for(int i=0;i<jobs.getItemCount();i++){var j=jobs.getItemAt(i);if(!j.done()&&!j.paused){j.advance(dt);active=true;if(!j.done()&&!j.paused)impact+=j.power;}fe+=j.cost();}
            if(active){ui.time+=dt;ui.chart.repaint();}
            var j=(Station)jobs.getSelectedItem();if(j!=null)ui.status.setText((j.done()?"Готово":j.paused?"Пауза":"Идёт")+" "+j.cursor+"/"+j.order.size()+" · Σ "+fe+" FE · шум "+impact+" · t"+(int)ui.time);
        });
        ui.addHierarchyListener(e->{if(ui.isShowing())clock.start();else clock.stop();});
    }
}
