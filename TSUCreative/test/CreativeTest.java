package su.tactics.creative;

import com.electronwill.nightconfig.toml.TomlParser;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import net.neoforged.jarjar.selection.JarSelector;

public final class CreativeTest {
    public static void main(String[] args) throws Exception {
        Path parent=Path.of(args[0]);
        try (var jar=new ZipFile(parent.toFile())) {
            var config=new TomlParser().parse(new InputStreamReader(jar.getInputStream(jar.getEntry("META-INF/neoforge.mods.toml"))));
            Map<String,Object> mods=new LinkedHashMap<>();
            mods.put("tsuresearch", config.get("modproperties.tsuresearch.tsucreative"));
            var science=Creative.order(mods);
            assert science.size()>=3 && science.getFirst().toString().equals("tsuresearch:desk");
            assert Creative.order(Map.of()).isEmpty();
            mods.put("tsuwrench", null);
            mods.put("tsuengineering", null);
            mods.put("tsugateqa", null);
            var all=Creative.order(mods);
            assert all.size()==science.size()+8 && all.subList(0,science.size()).equals(science);
            assert all.getLast().toString().equals("tsuwrench:wrench");
            mods.put("tsuengineering",List.of("engineering:casing","other:casing","bad:bad","arms:minecraft:air"));
            mods.put("tsuwrench",List.of());
            assert Creative.order(mods).size()==science.size()+1;
            assert Creative.order(mods).equals(Creative.order(new TreeMap<>(mods).descendingMap()));
            // The second parent models another mod carrying the same embedded component.
            for (var parents : List.of(List.of("research"),List.of("other","research"))) {
                var chosen=JarSelector.detectAndSelect(parents,(source,path)->{
                    if(source.endsWith(".jar")) return Optional.empty();
                    try {
                        var e=jar.getEntry(path.toString());
                        return e==null ? Optional.<InputStream>empty() : Optional.of(jar.getInputStream(e));
                    } catch(IOException e){ throw new UncheckedIOException(e); }
                },(source,path)->Optional.of(source+"/"+path),s->s,
                    failures->new IllegalStateException(failures.toString()));
                assert chosen.size()==1 && chosen.getFirst().endsWith("/tsucreative-0.1.0.jar") : chosen;
            }
            System.out.println("CreativeTest PASS JarSelector 1/2, TOML, groups, omissions, dedup "+all);
        }
    }
}
