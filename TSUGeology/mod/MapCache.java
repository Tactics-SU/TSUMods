package tsu.geology.mod;

/** Client thread, one connection and one sheet. Retry dropped requests without a per-frame query. */
final class MapCache {
    MapSheet sheet;
    private MapSheet.View pending;
    private long sent;
    void reset(){sheet=null;pending=null;sent=0;}
    MapSheet.View request(MapSheet.View view,long now){
        if(sheet!=null && sheet.view().covers(view) && sheet.view().rx()<=3*(view.rx()+512) && sheet.view().rz()<=3*(view.rz()+512))return null;
        if(sent!=0 && now-sent<(pending!=null && pending.covers(view)?2_000_000_000L:300_000_000L))return null;
        sent=now;return pending=view.padded();
    }
    void accept(MapSheet next){if(next.view().equals(pending)){sheet=next;pending=null;}}
    static int pixel(double block,double center,double scale,int span){return (int)Math.round(span*.5+(block-center)*scale);}
    static double panelScale(int width){return Math.min(1,(width*.44-8)/164);}
    static int radius(int span,double scale){return (int)Math.min(8000,Math.ceil(span/(2*scale))+1);}
}
