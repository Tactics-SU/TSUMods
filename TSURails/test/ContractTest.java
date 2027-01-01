package su.tactics.tsurails.compat;

import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

/** Test real class descriptors without initializing Minecraft or transforming targets. */
public class ContractTest {
    public static void main(String[] args) throws Exception {
        try (var jar = new ZipFile(args[0])) {
            ColonyPlugin.Source source = name -> {
                var entry = jar.getEntry(name+".class");
                if (entry == null) throw new ClassNotFoundException(name);
                var node = new ClassNode();
                try (var in = jar.getInputStream(entry)) {
                    new ClassReader(in).accept(node, ClassReader.SKIP_CODE);
                }
                return node;
            };
            String base = "com/minecolonies/core/entity/pathfinding/";
            var job = source.read(base+"pathjobs/AbstractPathJob");
            var nav = source.read(base+"navigation/MinecoloniesAdvancedPathNavigate");
            assert ColonyPlugin.compatible(source,job,"test.RailEdges");
            assert ColonyPlugin.compatible(source,nav,"test.SignalWait");
            job.fields.removeIf(f -> f.name.equals("pathingOptions"));
            nav.methods.removeIf(m -> m.name.equals("tick"));
            assert !ColonyPlugin.compatible(source,job,"test.RailEdges");
            assert !ColonyPlugin.compatible(source,nav,"test.SignalWait");
            System.out.println("MineColonies: 2 matching, 2 incompatible contracts passed");
        }
    }
}
