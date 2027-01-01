package su.tactics.tsupollution.observe.client;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.toml.TomlParser;
import com.electronwill.nightconfig.toml.TomlWriter;
import java.nio.file.Path;
import java.util.ArrayList;
import net.neoforged.fml.config.IConfigSpec;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
import su.tactics.tsupollution.observe.AirDisplay;

public final class DisplayCheck {
    private static CommentedConfig attach(ModConfigSpec spec,String toml) throws Exception {
        var data=new TomlParser().parse(toml);
        spec.correct(data);
        var ctor=Class.forName("net.neoforged.fml.config.LoadedConfig")
                .getDeclaredConstructor(CommentedConfig.class,Path.class,ModConfig.class);
        ctor.setAccessible(true);
        spec.acceptConfig((IConfigSpec.ILoadedConfig)ctor.newInstance(data,null,null));
        return data;
    }
    // Studio 09 field, loaded flat ground, fixed camera. Count work, not GPU time or FPS.
    private static void scene(AirPrefs p){
        var cells=new ArrayList<su.tactics.tsupollution.observe.Cloud.Cell>();
        for(int x=-3;x<=3;x++)for(int z=-1;z<=6;z++)
            cells.add(new su.tactics.tsupollution.observe.Cloud.Cell(x,z,z<2?60f:x<0?15f:35f));
        var grid=new AirGrid();grid.accept(new su.tactics.tsupollution.observe.Cloud("test",40,cells));
        var random=new java.util.Random(9090505);var expiry=new ArrayList<Integer>();
        int samples=0,puffTicks=0,peak=0,created=0;
        for(int t=0;t<1200;t++){
            int now=t;expiry.removeIf(end->end<=now);
            grid.tick();
            if(p.haze()){assert AirGrid.strength(grid.sample(8.5,8.5))>0;samples++;}
            for(int i=0,added=0;i<16 && added<4 && expiry.size()<p.budget();i++){
                var c=cells.get(random.nextInt(cells.size()));samples++;
                double value=grid.sample(16*(c.x()+random.nextDouble()),16*(c.z()+random.nextDouble()));
                if(random.nextDouble()<AirGrid.coverage(value)*.55){
                    expiry.add(t+80+random.nextInt(61));created++;added++;
                }
            }
            peak=Math.max(peak,expiry.size());puffTicks+=expiry.size();
        }
        assert peak==p.budget();
        System.out.printf("Studio09 model %s cap=%d samples=%d created=%d puffTicks=%d%n",p.mode(),peak,samples,created,puffTicks);
    }
    public static void main(String[] args) throws Exception {
        var spec=AirDisplay.CONFIG;
        attach(spec,"");
        assert !AirDisplay.ECO.get()&&AirDisplay.WATER.get()&&AirDisplay.PLANTS.get();
        for(int i=0;i<8;i++){
            boolean on=(i&4)!=0,plants=(i&2)!=0,map=(i&1)!=0;
            assert Terrain.wantsLand(on,plants,map)==(i>=5);
            var cfg=attach(spec,"showSmog=false\nshowHaze=false\n");
            AirDisplay.ECO.set(on);AirDisplay.PLANTS.set(plants);AirDisplay.WATER.set(!plants);
            attach(spec,new TomlWriter().writeToString(cfg));
            assert AirDisplay.ECO.get()==on&&AirDisplay.PLANTS.get()==plants&&AirDisplay.WATER.get()!=plants;
            assert AirPrefs.read().mode()==AirPrefs.Mode.OFF;
        }
        System.out.println("PASS land demand all 8 combinations, legacy defaults off, independent TOML");
        attach(spec,"");
        var full=AirPrefs.read();assert full.equals(new AirPrefs(true,true,180,1));
        var light=full.next();var off=light.next();assert off.next().equals(full);
        assert !light.clouds() && light.haze() && !off.clouds() && !off.haze();
        for(var p:new AirPrefs[]{light,off,full,new AirPrefs(true,false,37,.375),new AirPrefs(true,true,0,2),new AirPrefs(true,true,500,0)}){
            var data=attach(spec,"showSmog=true\nshowHaze=false\nsmogLimit=23\nairIntensity=0.25\n");
            assert AirPrefs.read().equals(new AirPrefs(true,false,23,.25));
            p.update();String saved=new TomlWriter().writeToString(data);
            spec.acceptConfig(null);attach(spec,saved);assert AirPrefs.read().equals(p):saved;
            if(!p.clouds() || p.intensity()==0 || p.limit()==0)assert p.budget()==0;
        }
        var live=new ArrayList<Integer>();var removed=new ArrayList<Integer>();
        for(int i=0;i<180;i++)live.add(i);
        AirPrefs.trim(live,37,removed::add);assert live.size()==37 && removed.size()==143;
        AirPrefs.trim(live,light.budget(),removed::add);AirPrefs.trim(live,off.budget(),removed::add);
        assert live.isEmpty() && removed.stream().distinct().count()==180 && removed.size()==180;
        for(var p:new AirPrefs[]{full,new AirPrefs(true,true,32,1),light,off})scene(p);
        System.out.println("PASS display: NeoForge defaults, legacy, modes, TOML reload, trim 180 -> 37 -> 0");
    }
}
