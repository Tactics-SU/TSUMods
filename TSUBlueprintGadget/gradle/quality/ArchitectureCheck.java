import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.Trees;

import javax.lang.model.element.TypeElement;
import javax.tools.ToolProvider;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Resolve actual types, including qualified names, static imports and same-package references. */
public final class ArchitectureCheck extends TreePathScanner<Void, Void> {
    private static final Pattern LAYER = Pattern.compile(
            "^(.+?)\\.(domain|application|presentation|infrastructure)(?:\\..*)?$");
    private static final Set<String> VALUES = Set.of(
            "net.minecraft.core.BlockPos", "net.minecraft.core.Direction", "net.minecraft.world.phys.Vec3");
    private static final Path ROOT = Path.of("src/main/java").toAbsolutePath();
    private final Set<String> errors = new LinkedHashSet<>();
    private final Set<String> legacyClients = new LinkedHashSet<>();
    private boolean client;
    private Trees trees;
    private CompilationUnitTree unit;
    private String module;
    private String layer;
    private String file;

    public static void main(String[] args) throws Exception {
        new ArchitectureCheck().run(Path.of(args[0]), args[1]);
    }

    private void run(Path report, String group) throws Exception {
        Files.createDirectories(report.getParent());
        legacyClients.addAll(Files.readAllLines(Path.of("gradle/quality/legacy-client.txt")));
        var compiler = ToolProvider.getSystemJavaCompiler();
        try (var files = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8);
             var paths = Files.walk(ROOT)) {
            var sources = paths.filter(p -> p.toString().endsWith(".java")).sorted().toList();
            var diagnostics = new javax.tools.DiagnosticCollector<javax.tools.JavaFileObject>();
            var task = (JavacTask) compiler.getTask(null, files, diagnostics, List.of("-proc:none"), null,
                    files.getJavaFileObjectsFromPaths(sources));
            trees = Trees.instance(task);
            var units = task.parse();
            task.analyze();
            for (var diagnostic : diagnostics.getDiagnostics()) {
                if (diagnostic.getKind() == javax.tools.Diagnostic.Kind.ERROR) {
                    errors.add(diagnostic.toString());
                }
            }
            int layered = 0;
            for (var source : units) {
                unit = source;
                Path path = Path.of(source.getSourceFile().toUri());
                file = ROOT.relativize(path).toString().replace('\\', '/');
                String pkg = String.valueOf(source.getPackageName());
                if (!pkg.equals(pkg.toLowerCase(java.util.Locale.ROOT))) {
                    errors.add(path + ": lowercase-package expected");
                }
                if (!pkg.equals(group) && !pkg.startsWith(group + ".")) {
                    errors.add(path + ": expected package under " + group);
                }
                if (!path.getParent().equals(ROOT.resolve(pkg.replace('.', '/')))) {
                    errors.add(path + ": package does not match directory");
                }
                client = legacyClients.contains(file) || (pkg + ".").contains(".client.");
                var match = LAYER.matcher(pkg);
                layer = "legacy";
                module = group;
                if (match.matches()) {
                    module = match.group(1);
                    layer = match.group(2);
                    layered++;
                }
                scan(source, null);
            }
            System.out.println("Architecture: " + sources.size() + " production files, " + layered
                    + " in named layers");
        }
        Files.write(report, errors);
        if (!errors.isEmpty()) {
            errors.stream().limit(20).forEach(System.err::println);
            throw new IllegalStateException("Architecture violations: " + report);
        }
    }

    private boolean allowed(String name) {
        if (layer.equals("domain") || layer.equals("application")) {
            return name.startsWith("java.") || VALUES.contains(name)
                    || name.startsWith(module + ".domain.")
                    || layer.equals("application") && name.startsWith(module + ".application.");
        }
        if (!client && (name.startsWith("net.minecraft.client.") || name.startsWith("com.mojang.blaze3d.")
                || name.startsWith("net.neoforged.neoforge.client."))) {
            return false;
        }
        if (layer.equals("legacy")) {
            return true;
        }
        var target = LAYER.matcher(name);
        if (!target.matches()) {
            return true;
        }
        if (!target.group(1).equals(module)) {
            return layer.equals("infrastructure") && name.startsWith(target.group(1) + ".presentation.internal.");
        }
        return switch (layer) {
            case "presentation" -> !target.group(2).equals("infrastructure");
            case "infrastructure" -> !target.group(2).equals("presentation");
            default -> false;
        };
    }

    private void check(Tree node) {
        if (trees.getElement(getCurrentPath()) instanceof TypeElement type) {
            String name = type.getQualifiedName().toString();
            if (!name.isEmpty() && !allowed(name)) {
                long offset = trees.getSourcePositions().getStartPosition(unit, node);
                long line = unit.getLineMap().getLineNumber(offset);
                errors.add("src/main/java/" + file + ":" + line + ": " + module + "." + layer
                        + " cannot depend on " + name);
            }
        }
    }

    @Override
    public Void visitIdentifier(IdentifierTree node, Void unused) {
        check(node);
        return super.visitIdentifier(node, unused);
    }

    @Override
    public Void visitMemberSelect(MemberSelectTree node, Void unused) {
        check(node);
        return super.visitMemberSelect(node, unused);
    }
}
