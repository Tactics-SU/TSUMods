package tsu.geology.mod;

import java.util.Properties;
import org.slf4j.LoggerFactory;

/** Server only. No NBT, player identity, seed or per-air-cell logging. */
final class QuarryTrace {
    static boolean enabled;
    static void configure(Properties p){
        enabled=Boolean.parseBoolean(p.getProperty("quarry","false").trim());
        if(enabled)log("enabled");
    }
    static void log(String format,Object... args){if(enabled)LoggerFactory.getLogger("tsugeology.quarry").info("GEO_QUARRY "+format,args);}
    private int mined,skips,air,pass=-1,depth=-1,round=-1;
    void air(){air++;}
    void track(QuarryDrive d,int y,int line){
        int n=d.settling.active()?d.settling.round+1:0;
        if(pass==line&&depth==y&&round==n)return;
        finish(d);pass=line;depth=y;round=n;mined=d.mined;skips=d.skipped;air=0;
        event(d,"pass");
    }
    void finish(QuarryDrive d){
        if(pass>=0)log("at={} end depth={} pass={} cleanup={} mined={} skipped={} air={} FE={} wear={}",d.q.getBlockPos().toShortString(),depth,pass,round,d.mined-mined,d.skipped-skips,air,d.energy,d.mount.getItem(0).getDamageValue());
        pass=-1;
    }
    void event(QuarryDrive d,String action){
        if(!enabled)return;
        var s=d.settling;int at=s.active()?s.depth:d.layer;var c=s.active()?s.cell(d.profile()):d.nextCell();
        log("at={} {} {} head={} face={} R={}/{} bottom={} layer={} index={} pass={} cleanup={} target={} angle={} reach={} phase={} status={} obstacle={} mined={} residual={} FE={} wear={}",
            d.q.getBlockPos().toShortString(),d.q.getBlockState().getBlock(),action,d.head(),d.q.front(),d.radius,d.lower,d.floor,at,s.active()?s.index:d.index,pass,s.active()?s.round+1:0,
            d.q.target(c,at).toShortString(),Math.round(Math.toDegrees(c.angle())*10)*.1,Math.hypot(c.right(),c.forward()),d.phase,d.status,d.obstacle,d.mined,s.active()?s.residual:d.residual,d.energy,d.mount.getItem(0).getDamageValue());
    }
}
