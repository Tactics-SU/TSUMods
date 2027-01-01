package tsu.geology.sim;

import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import static java.lang.Math.*;
import java.util.function.Consumer;
import tsu.geology.sim.api.GroundVibrations;

final class Station implements GroundVibrations {
    // Keep indices 0..4 compatible with the 0.9.0 field sheets.
    static final String[] SECTORS={"Полный круг","Северо-восток","Юго-восток","Юго-запад","Северо-запад",
        "Северная половина","Восточная половина","Южная половина","Западная половина"};
    private final List<Consumer<Pulse>> receivers=new ArrayList<>();
    public Runnable subscribe(Consumer<Pulse> receiver){
        Consumer<Pulse> entry=Objects.requireNonNull(receiver)::accept;
        receivers.add(entry);return ()->receivers.remove(entry);
    }
    private final int groundY;
    private double nextPulse;
    double clock;
    double intensity(){return (level+1)/3.0;}
    boolean active(){return scanning&&power&&energy>=price();}
    int duration(){return sector==0?300:sector<=4?120:180;}
    double remaining(){return started?(queue.size()-credit)/rate:duration();}
    final Prospecting world;
    final Sheet[] sheets=new Sheet[9];
    int level,method,sector;
    double energy=100000,battery=100,credit;
    boolean power=true,radio=true,scanning,started;
    double rate=1;
    int speedup=1,cost=10;
    final ArrayDeque<Integer> queue=new ArrayDeque<>();
    int total;
    Station(Prospecting world){this.world=world;groundY=world.surface(0,0);for(int i=0;i<9;i++)sheets[i]=new Sheet(i/3);}
    Sheet sheet(){return sheets[level*3+method];}
    static final class Sheet {
        final int cell,radius,n;
        final float[] data,received;
        final BufferedImage map;
        Sheet(int level){
            cell=128>>level;radius=2048<<level;n=2*radius/cell;
            data=new float[n*n];received=new float[n*n];
            Arrays.fill(data,Float.NaN);Arrays.fill(received,Float.NaN);
            map=new BufferedImage(n,n,BufferedImage.TYPE_INT_ARGB);
        }
        int x(int i){return (i%n)*cell-radius+cell/2;}
        int z(int i){return (i/n)*cell-radius+cell/2;}
        int index(double x,double z){return x< -radius||x>=radius||z< -radius||z>=radius?-1:(int)((z+radius)/cell)*n+(int)((x+radius)/cell);}
        double distance(int i){return hypot(x(i),z(i));}
        int quadrant(int i){return x(i)>0?(z(i)<0?1:2):(z(i)<0?4:3);}
        void publish(int i){
            float v=received[i]=data[i];
            if(Float.isNaN(v)){map.setRGB(i%n,i/n,0);return;}
            double a=sqrt(abs(v));int r=(int)(29+210*a),g=(int)(66+128*a),b=(int)(74+44*a);
            map.setRGB(i%n,i/n,0xff000000|(v<0?b:r)<<16|g<<8|(v<0?r:b));
        }
        void sync(){for(int i=0;i<data.length;i++)if(!Float.isNaN(data[i]))publish(i);}
    }
    void select(int l,int m,int s){level=l;method=m;sector=s;queue.clear();scanning=false;started=false;total=0;credit=0;}
    void start(){
        if(started){scanning=!queue.isEmpty();return;}
        started=true;credit=0;
        var a=sheet();var cells=new ArrayList<Integer>();queue.clear();int footprint=0;
        for(int i=0;i<a.data.length;i++){
            boolean inside=switch(sector){
                case 0->true;case 5->a.z(i)<0;case 6->a.x(i)>0;
                case 7->a.z(i)>0;case 8->a.x(i)<0;default->a.quadrant(i)==sector;
            };
            if(!inside||a.distance(i)>a.radius)continue;
            footprint++;
            if(Float.isNaN(a.data[i]))cells.add(i);
        }
        rate=(double)footprint/duration();
        cells.sort(Comparator.comparingDouble(a::distance));queue.addAll(cells);total=cells.size();scanning=total>0;
    }
    void sync(){if(power&&radio)for(var a:sheets)a.sync();}
    int capacity(){return 100000<<(level*4);}
    int price(){return cost*(method+1);}
    void tick(double dt){
        if(!(dt>0)||!Double.isFinite(dt))return;
        double begin=clock;clock+=dt*speedup;
        if(!active())return;
        // Bound both time and pulse production by cells that can actually be paid for.
        int payable=min(queue.size(),(int)(energy/price()));
        double work=min(dt*speedup,(payable-credit)/rate);
        double end=begin+work;
        for(double at=max(begin,nextPulse);at<end-1e-8;at=nextPulse){
            nextPulse=at+2;
            var pulse=new Pulse(0,groundY,0,at,intensity());
            for(var receiver:List.copyOf(receivers))receiver.accept(pulse);
        }
        var a=sheet();credit+=rate*work;
        int completed=min(payable,(int)floor(credit+1e-7));
        credit=max(0,credit-completed);
        for(int j=0;j<completed;j++){
            int i=queue.remove();energy-=price();
            a.data[i]=(float)world.forecast(method,a.x(i),a.z(i),a.cell);
            if(radio)a.publish(i);
        }
        scanning=!queue.isEmpty();
    }
    // Both maps are needed: the station may have continued after radio contact was lost.
    void save(OutputStream out)throws IOException{
        var d=new DataOutputStream(out);d.writeInt(sector>4?0x47530901:0x47530900);d.writeLong(world.seed);
        d.writeInt(world.signature());d.writeInt(level);d.writeInt(method);d.writeInt(sector);d.writeDouble(energy);d.writeDouble(battery);
        d.writeBoolean(power);d.writeBoolean(radio);
        for(var a:sheets)for(int i=0;i<a.data.length;i++){d.writeFloat(a.data[i]);d.writeFloat(a.received[i]);}
        d.flush();
    }
    static Station load(InputStream in,java.nio.file.Path profile)throws IOException{
        var d=new DataInputStream(in);int version=d.readInt();if(version!=0x47530900&&version!=0x47530901)throw new IOException("Не полевой лист 0.9");
        var s=new Station(new Prospecting(d.readLong(),profile));
        if(d.readInt()!=s.world.signature())throw new IOException("Изменены контрасты пород. Верни профиль этой карты.");
        s.select(d.readInt(),d.readInt(),d.readInt());
        s.energy=d.readDouble();s.battery=d.readDouble();s.power=d.readBoolean();s.radio=d.readBoolean();
        if(s.level<0||s.level>2||s.method<0||s.method>2||s.sector<0||s.sector>(version==0x47530900?4:8)||!(s.energy>=0&&s.energy<=25600000)||!(s.battery>=0&&s.battery<=100))throw new IOException("Повреждён заголовок");
        for(var a:s.sheets)for(int i=0;i<a.data.length;i++){
            float v=a.data[i]=d.readFloat(),r=d.readFloat();
            if(!Float.isNaN(v)&&!(abs(v)<=1)||!Float.isNaN(r)&&r!=v)throw new IOException("Повреждена карта");
            if(!Float.isNaN(r))a.publish(i);
        }
        return s;
    }
}
