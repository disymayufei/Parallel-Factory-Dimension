package cn.disy920.dimparallel_factory.style;

import com.sun.source.tree.BlockTree;
import com.sun.source.tree.IfTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class IfBracesTest {
    @Test
    void everyConditionalBranchUsesBraces() throws Exception {
        var compiler = ToolProvider.getSystemJavaCompiler();
        Path root = Path.of("src").toAbsolutePath().normalize();
        var violations = new ArrayList<String>();
        try (var paths = Files.walk(root);
             var files = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            var sources = paths.filter(path -> path.toString().endsWith(".java")).sorted().toList();
            var task = (JavacTask) compiler.getTask(null, files, null, List.of("-proc:none"), null,
                    files.getJavaFileObjectsFromPaths(sources));
            var positions = Trees.instance(task).getSourcePositions();
            for (var unit : task.parse()) {
                new TreeScanner<Void, Void>() {
                    @Override
                    public Void visitIf(IfTree node, Void unused) {
                        checkBlock(node.getThenStatement(), "if");
                        var alternative = node.getElseStatement();
                        if (alternative != null && !(alternative instanceof IfTree)) {
                            checkBlock(alternative, "else");
                        }
                        return super.visitIf(node, unused);
                    }

                    private void checkBlock(StatementTree branch, String keyword) {
                        if (!(branch instanceof BlockTree)) {
                            long line = unit.getLineMap().getLineNumber(positions.getStartPosition(unit, branch));
                            Path file = root.relativize(Path.of(unit.getSourceFile().toUri()));
                            violations.add(file + ":" + line + " " + keyword + " requires braces");
                        }
                    }
                }.scan(unit, null);
            }
        }
        assertTrue(violations.isEmpty(), () -> String.join(System.lineSeparator(), violations));
    }
}
