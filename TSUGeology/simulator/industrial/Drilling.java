package tsu.geology.sim;

import java.util.*;

/** One rig per expedition. A tick is 0.1 model second; a rod covers one metre. */
final class Drilling {
    enum Material {
        ROCK("порода",10,10), HARD("глубинная порода",15,12), ORE("руда",18,15),
        VOID("полость",2,2), WATER("жидкость",4,4), LOST("потеря керна",10,10), BED("бедрок",0,0);
        final String label; final int ticks,fe;
        Material(String label,int ticks,int fe){this.label=label;this.ticks=ticks;this.fe=fe;}
    }
    record Block(Material type,String ore){
        Block(Material type){this(type,"");}
        String label(){return type==Material.ORE?ore:type.label;}
    }
    record Site(int x,int z) {public String toString(){return x+" / "+z;}}
    interface Ground {
        int surface(Site site);
        Block read(Site site,int y); // null = unavailable, not barren
    }
    static Ground scene(Industrial world){return new Ground(){
        public int surface(Site p){return world.surface(p.x,p.z);}
        public Block read(Site p,int y){
            int x=p.x,z=p.z;
            return switch(Scene.terrain(x,z,world.seed).material(y)){
                case Scene.BED -> new Block(Material.BED);
                case Scene.CAVE,Scene.AIR -> new Block(Material.VOID);
                default -> {
                    for(var b:world.chunk(x>>4,z>>4))if(b.x()==x&&b.z()==z&&b.y()==y)yield new Block(Material.ORE,b.id());
                    yield new Block(y<0?Material.HARD:Material.ROCK);
                }
            };
        }
    };}
    enum State {
        READY("готова"), RUN("проходка"), PAUSE("пауза"), LIMIT("заданная глубина"), BOTTOM("упор в бедрок"),
        POWER("нет энергии"), RODS("не хватает штанг"), UNKNOWN("нет доступа");
        final String label; State(String label){this.label=label;}
    }
    record Interval(int from,int to,int top,int bottom,Block block){}
    record Core(int version,UUID sample,UUID well,String dimension,Site site,int collar,String direction,
                long tick,int metres,State state,List<Interval> intervals){
        Core { intervals=List.copyOf(intervals); }
        boolean positive(){return intervals.stream().anyMatch(i->i.block.type==Material.ORE);}
    }
    static final class Hole {
        final UUID id=UUID.randomUUID(); final Site site; final int collar;
        final List<Interval> log=new ArrayList<>();
        State state=State.READY; int metres,credit; long energy,ticks;
        Hole(Site p,int y){site=p;collar=y;}
        void append(Block block){
            int from=metres;
            if(!log.isEmpty()&&log.getLast().block.equals(block))from=log.removeLast().from;
            log.add(new Interval(from,metres,collar-from,collar-metres,block));metres++;credit=0;
        }
        Core snapshot(long tick){return new Core(1,UUID.randomUUID(),id,"Scene",site,collar,"down",tick,metres,state,log);}
        public String toString(){return site+"  Y"+collar+"  •  "+(metres==0?"нет проб":(metres-1)+" м");}
    }
    final Ground ground;
    final Map<Site,Hole> holes=new LinkedHashMap<>();
    final List<Core> history=new ArrayList<>();
    Hole current; long ticks,spent; int moves,limit,rods=161,power=40000;
    Drilling(Ground ground){this.ground=ground;}
    Hole install(Site p){
        if(current!=null&&current.site.equals(p))return current;
        pause();if(current!=null)moves++;
        current=holes.computeIfAbsent(p,s->new Hole(s,ground.surface(s)));return current;
    }
    void start(int depth){
        if(depth<0||depth>160)throw new IllegalArgumentException();
        if(current.state==State.BOTTOM||current.state==State.RUN)return;
        limit=depth;current.state=current.metres>limit?State.LIMIT:State.RUN;
    }
    void pause(){if(current!=null&&current.state==State.RUN)stop(State.PAUSE);}
    private void stop(State reason){current.state=reason;history.add(current.snapshot(ticks));}
    void advance(int budget){
        Hole h=current;
        while(budget>0&&h.state==State.RUN){
            if(h.metres>=rods){stop(State.RODS);break;}
            var block=ground.read(h.site,h.collar-h.metres);
            if(block==null){stop(State.UNKNOWN);break;}
            var m=block.type;
            if(m==Material.BED){stop(State.BOTTOM);break;}
            int n=Math.min(budget,Math.min(power/m.fe,m.ticks-h.credit));
            if(n==0){stop(State.POWER);break;}
            budget-=n;h.credit+=n;ticks+=n;h.ticks+=n;
            int cost=n*m.fe;power-=cost;spent+=cost;h.energy+=cost;
            if(h.credit==m.ticks){h.append(block);if(h.metres>limit)stop(State.LIMIT);}
        }
    }
}
