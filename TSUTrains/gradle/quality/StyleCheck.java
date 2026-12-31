import com.sun.source.tree.BlockTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.DoWhileLoopTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.IfTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.WhileLoopTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;

import javax.tools.ToolProvider;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Parse without attribution so optional test dependencies are not needed. */
public final class StyleCheck extends TreeScanner<Void, Void> {
    private final Map<String, Integer> remaining = new HashMap<>();
    private final Map<String, List<String>> found = new TreeMap<>();
    private final MessageDigest digest = MessageDigest.getInstance("SHA-256");
    private CompilationUnitTree unit;
    private SourcePositions positions;
    private List<String> lines;
    private String file;

    private StyleCheck() throws Exception {
        for (String line : Files.readAllLines(Path.of("gradle/quality/style-baseline.txt"))) {
            if (!line.isBlank()) {
                remaining.merge(line, 1, Integer::sum);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        new StyleCheck().run(Path.of(args[0]));
    }

    private void run(Path report) throws Exception {
        Files.createDirectories(report.getParent());
        var compiler = ToolProvider.getSystemJavaCompiler();
        try (var files = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8);
             var paths = Files.walk(Path.of("src"))) {
            var sources = paths.filter(p -> p.getNameCount() >= 4 && p.getName(2).toString().equals("java"))
                    .filter(p -> p.toString().endsWith(".java")).sorted().toList();
            var diagnostics = new javax.tools.DiagnosticCollector<javax.tools.JavaFileObject>();
            var task = (JavacTask) compiler.getTask(null, files, diagnostics, List.of("-proc:none"), null,
                    files.getJavaFileObjectsFromPaths(sources));
            positions = Trees.instance(task).getSourcePositions();
            for (var source : task.parse()) {
                unit = source;
                Path path = Path.of(source.getSourceFile().toUri());
                file = Path.of("").toAbsolutePath().relativize(path).toString().replace('\\', '/');
                lines = Files.readAllLines(path);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    if (line.indexOf('\t') >= 0) {
                        issue(i + 1, "tab");
                    }
                    if (line.codePointCount(0, line.length()) > 120) {
                        issue(i + 1, "line-length");
                    }
                }
                scan(source, null);
            }
            for (var diagnostic : diagnostics.getDiagnostics()) {
                if (diagnostic.getKind() == javax.tools.Diagnostic.Kind.ERROR) {
                    throw new IllegalStateException(diagnostic.toString());
                }
            }
            System.out.println("Style: " + sources.size() + " source files");
        }
        List<String> errors = new ArrayList<>();
        List<String> active = new ArrayList<>();
        found.forEach((key, locations) -> {
            int allowed = remaining.getOrDefault(key, 0);
            for (String location : locations) {
                if (allowed-- > 0) {
                    active.add(key);
                } else {
                    errors.add(location);
                }
            }
        });
        Files.write(report.resolveSibling("active-baseline.txt"), active);
        Files.write(report, errors);
        System.out.println("Legacy style issues: " + active.size() + ", new: " + errors.size());
        if (!errors.isEmpty()) {
            errors.stream().limit(20).forEach(System.err::println);
            throw new IllegalStateException("Style violations: " + report);
        }
    }

    private void issue(int line, String rule) {
        String text = lines.get(line - 1);
        byte[] hash = digest.digest(text.getBytes(StandardCharsets.UTF_8));
        String key = file + " " + rule + " " + HexFormat.of().formatHex(hash, 0, 12);
        found.computeIfAbsent(key, k -> new ArrayList<>()).add(file + ":" + line + ": " + rule);
    }

    private void issue(Tree node, String rule) {
        long offset = positions.getStartPosition(unit, node);
        issue((int) unit.getLineMap().getLineNumber(offset), rule);
    }

    private void braces(StatementTree body) {
        if (!(body instanceof BlockTree)) {
            issue(body, "braces");
        }
    }

    @Override
    public Void visitImport(ImportTree node, Void unused) {
        if (node.getQualifiedIdentifier().toString().endsWith(".*")) {
            issue(node, "wildcard-import");
        }
        return super.visitImport(node, unused);
    }

    @Override
    public Void visitClass(ClassTree node, Void unused) {
        String name = node.getSimpleName().toString();
        if (!name.isEmpty() && !Character.isUpperCase(name.codePointAt(0))) {
            issue(node, "type-name");
        }
        return super.visitClass(node, unused);
    }

    @Override
    public Void visitMethod(MethodTree node, Void unused) {
        if (node.getReturnType() != null && !Character.isLowerCase(node.getName().charAt(0))) {
            issue(node, "method-name");
        }
        return super.visitMethod(node, unused);
    }

    @Override
    public Void visitIf(IfTree node, Void unused) {
        braces(node.getThenStatement());
        var alternative = node.getElseStatement();
        if (alternative != null && !(alternative instanceof IfTree)) {
            braces(alternative);
        }
        return super.visitIf(node, unused);
    }

    @Override
    public Void visitForLoop(ForLoopTree node, Void unused) {
        braces(node.getStatement());
        return super.visitForLoop(node, unused);
    }

    @Override
    public Void visitEnhancedForLoop(EnhancedForLoopTree node, Void unused) {
        braces(node.getStatement());
        return super.visitEnhancedForLoop(node, unused);
    }

    @Override
    public Void visitWhileLoop(WhileLoopTree node, Void unused) {
        braces(node.getStatement());
        return super.visitWhileLoop(node, unused);
    }

    @Override
    public Void visitDoWhileLoop(DoWhileLoopTree node, Void unused) {
        braces(node.getStatement());
        return super.visitDoWhileLoop(node, unused);
    }
}
