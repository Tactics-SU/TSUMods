package su.tactics.creative;

import java.io.*;
import java.util.*;
import java.util.zip.ZipFile;
import com.electronwill.nightconfig.toml.TomlParser;
import net.neoforged.jarjar.selection.JarSelector;

/** Run against the nested library, not a local reimplementation of its ordering. */
public class CreativeCheck {
    public static void main(String[] args) throws IOException {
        try (var jar=new ZipFile(args[0])) {
            var toml=new TomlParser().parse(new InputStreamReader(jar.getInputStream(jar.getEntry("META-INF/neoforge.mods.toml"))));
            Map<String,Object> mods=new LinkedHashMap<>();
            mods.put("tsuengineering",toml.get("modproperties.tsuengineering.tsucreative"));
            var alone=Creative.order(mods);
            assert alone.size()==9 && alone.get(4).toString().equals("tsuengineering:energy_input") && alone.get(3).toString().equals("tsuengineering:electric_drive");
            mods.put("tsuresearch",List.of("research:desk"));
            mods.put("tsuengqa",null);
            var together=Creative.order(mods);
            assert together.size()==10 && together.getFirst().toString().equals("tsuresearch:desk");
            assert together.subList(1,10).equals(alone) && together.equals(Creative.order(new TreeMap<>(mods)));
            for(var parents:List.of(List.of("eng"),List.of("eng","second"))){
                var selected=JarSelector.detectAndSelect(parents,(source,path)->{
                    if(source.endsWith(".jar"))return Optional.empty();
                    var entry=jar.getEntry(path.toString());
                    try{return entry==null?Optional.<InputStream>empty():Optional.of(jar.getInputStream(entry));}
                    catch(IOException e){throw new UncheckedIOException(e);}
                },(source,path)->Optional.of(source+"/"+path),s->s,errors->new IllegalStateException(errors.toString()));
                assert selected.size()==1 && selected.getFirst().endsWith("/tsucreative-0.1.0.jar");
            }
            System.out.println("Creative PASS: 9 items, solo + combined, 1 library with 1 or 2 parents");
        }
    }
}
