package com.github.mictaege.jitter.plugin;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;

public class GateRemoverTest {

    private static final String FLAVOUR_PROP = "jitter.active.flavour";

    @TempDir
    Path workDir;

    @BeforeEach
    void selectEsaFlavour() {
        System.setProperty(FLAVOUR_PROP, "ESA");
    }

    @AfterEach
    void resetFlavour() {
        System.clearProperty(FLAVOUR_PROP);
    }

    @Test
    void removesGateBlockOfInactiveFlavour() throws Exception {
        final Path classes = compile("test/Gated.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.Gate;\n"
                        + "public class Gated {\n"
                        + "  public int value = 1;\n"
                        + "  public void apply() {\n"
                        + "    Gate.onlyIf(java.util.List.of(\"NASA\"), () -> value = 2);\n"
                        + "  }\n"
                        + "}\n");

        final StripResult result = new BytecodeStripper().strip(classes);

        final ClassNode gated = read(classes, "test/Gated");
        assertThat("gate lambda removed",
                method(gated, "lambda$apply$0", null), is(nullValue()));
        assertThat("no gate call remains",
                callsGate(gated, "apply"), is(false));
        assertThat("removed lambda recorded in manifest",
                result.getRemovedMembers().stream()
                        .anyMatch(k -> k.startsWith("test/Gated.lambda$apply$0")), is(true));
    }

    @Test
    void keepsGateBlockOfActiveFlavour() throws Exception {
        final Path classes = compile("test/Gated.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.Gate;\n"
                        + "public class Gated {\n"
                        + "  public int value = 1;\n"
                        + "  public void apply() {\n"
                        + "    Gate.onlyIf(java.util.List.of(\"ESA\"), () -> value = 2);\n"
                        + "  }\n"
                        + "}\n");

        new BytecodeStripper().strip(classes);

        final ClassNode gated = read(classes, "test/Gated");
        assertThat(method(gated, "lambda$apply$0", null), is(not(nullValue())));
        assertThat(callsGate(gated, "apply"), is(true));
    }

    @Test
    void verificationToleratesReferencesInsideRemovedGateBlocks() throws Exception {
        final Path classes = compile(
                "test/NasaOnly.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.OnlyIf;\n"
                        + "@OnlyIf(\"NASA\")\n"
                        + "public class NasaOnly { }\n",
                "test/Gated.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.Gate;\n"
                        + "public class Gated {\n"
                        + "  public void apply() {\n"
                        + "    Gate.onlyIf(java.util.List.of(\"NASA\"), () -> new NasaOnly());\n"
                        + "  }\n"
                        + "}\n");

        final StripResult result = new BytecodeStripper().strip(classes);

        final List<String> dangling = ReferenceVerifier.findDanglingReferences(
                java.util.Set.of(classes.toFile()), result.getRemovedClasses(),
                result.getRemovedMembers());
        assertThat("no dangling references from the removed gate block",
                dangling.isEmpty(), is(true));
    }

    @Test
    void nestedLambdaInsideRemovedGateLeavesNoDanglingReferences() throws Exception {
        final Path classes = compile(
                "test/NasaOnly.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.OnlyIf;\n"
                        + "@OnlyIf(\"NASA\")\n"
                        + "public class NasaOnly { }\n",
                "test/Gated.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.Gate;\n"
                        + "public class Gated {\n"
                        + "  public void apply() {\n"
                        + "    Gate.onlyIf(java.util.List.of(\"NASA\"), () -> {\n"
                        + "      Runnable nested = () -> new NasaOnly();\n"
                        + "      nested.run();\n"
                        + "    });\n"
                        + "  }\n"
                        + "}\n");

        final StripResult result = new BytecodeStripper().strip(classes);

        final ClassNode gated = read(classes, "test/Gated");
        assertThat("outer gate lambda removed",
                method(gated, "lambda$apply$0", null), is(nullValue()));
        assertThat("nested lambda removed",
                method(gated, "lambda$lambda$apply$0$0", null), is(nullValue()));
        final List<String> dangling = ReferenceVerifier.findDanglingReferences(
                java.util.Set.of(classes.toFile()), result.getRemovedClasses(),
                result.getRemovedMembers());
        assertThat("no dangling references from the nested lambda",
                dangling.isEmpty(), is(true));
    }

    @Test
    void anonymousClassInsideRemovedGateIsRemovedWhenUnreferenced() throws Exception {
        final Path classes = compile(
                "test/NasaOnly.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.OnlyIf;\n"
                        + "@OnlyIf(\"NASA\")\n"
                        + "public class NasaOnly { }\n",
                "test/Gated.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.Gate;\n"
                        + "public class Gated {\n"
                        + "  public void apply() {\n"
                        + "    Gate.onlyIf(java.util.List.of(\"NASA\"), () -> {\n"
                        + "      Runnable r = new Runnable() {\n"
                        + "        public void run() { new NasaOnly(); }\n"
                        + "      };\n"
                        + "      r.run();\n"
                        + "    });\n"
                        + "  }\n"
                        + "}\n");

        final StripResult result = new BytecodeStripper().strip(classes);

        assertThat("gate-local anonymous class removed",
                result.getRemovedClasses().contains("test/Gated$1"), is(true));
        final List<String> dangling = ReferenceVerifier.findDanglingReferences(
                java.util.Set.of(classes.toFile()), result.getRemovedClasses(),
                result.getRemovedMembers());
        assertThat("no dangling references from the anonymous class",
                dangling.isEmpty(), is(true));
    }

    @Test
    void anonymousClassReferencedFromSurvivingCodeIsKept() throws Exception {
        final Path classes = compile(
                "test/Gated.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.Gate;\n"
                        + "public class Gated {\n"
                        + "  private final Runnable kept = new Runnable() {\n"
                        + "    public void run() { }\n"
                        + "  };\n"
                        + "  public void apply() {\n"
                        + "    Gate.onlyIf(java.util.List.of(\"NASA\"), () -> kept.run());\n"
                        + "  }\n"
                        + "}\n");

        final StripResult result = new BytecodeStripper().strip(classes);

        assertThat("referenced anonymous class kept",
                result.getRemovedClasses().contains("test/Gated$1"), is(false));
    }

    @Test
    void namedNestedClassInsideDoubleNestedLambdaOfRemovedGateIsRemoved() throws Exception {
        final Path classes = compile(
                "test/NasaOnly.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.OnlyIf;\n"
                        + "@OnlyIf(\"NASA\")\n"
                        + "public class NasaOnly { }\n",
                "test/Gated.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.Gate;\n"
                        + "public class Gated {\n"
                        + "  static class Nested { NasaOnly n = new NasaOnly(); }\n"
                        + "  public void apply() {\n"
                        + "    Gate.onlyIf(java.util.List.of(\"NASA\"), () -> {\n"
                        + "      Runnable outer = () -> {\n"
                        + "        Runnable inner = () -> { Nested x = new Nested(); x.toString(); };\n"
                        + "        inner.run();\n"
                        + "      };\n"
                        + "      outer.run();\n"
                        + "    });\n"
                        + "  }\n"
                        + "}\n");

        final StripResult result = new BytecodeStripper().strip(classes);

        assertThat("gate-local nested class removed",
                result.getRemovedClasses().contains("test/Gated$Nested"), is(true));
        final List<String> dangling = ReferenceVerifier.findDanglingReferences(
                java.util.Set.of(classes.toFile()), result.getRemovedClasses(),
                result.getRemovedMembers());
        assertThat("no dangling references from the nested class",
                dangling.isEmpty(), is(true));
    }

    @Test
    void listedFlavourKeepsBlockBranchAndStripsOrElse() throws Exception {
        final Path classes = compile("test/Gated.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.Gate;\n"
                        + "public class Gated {\n"
                        + "  public String text() {\n"
                        + "    return Gate.getOnlyIf(java.util.List.of(\"ESA\"), () -> \"EU\", () -> \"NONE-EU\");\n"
                        + "  }\n"
                        + "}\n");

        new BytecodeStripper().strip(classes);

        final ClassNode gated = read(classes, "test/Gated");
        assertThat("block lambda kept", method(gated, "lambda$text$0", null), is(not(nullValue())));
        assertThat("orElse lambda removed", method(gated, "lambda$text$1", null), is(nullValue()));
        assertThat("no gate call remains", callsGate(gated, "text"), is(false));
        assertThat("value comes from Supplier.get", invokesSupplierGet(gated, "text"), is(true));
        assertThat("returns the block branch value", invoke(classes, "test.Gated", "text"), is("EU"));
    }

    @Test
    void nonListedFlavourKeepsOrElseBranchAndStripsBlock() throws Exception {
        final Path classes = compile("test/Gated.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.Gate;\n"
                        + "public class Gated {\n"
                        + "  public String text() {\n"
                        + "    return Gate.getOnlyIf(java.util.List.of(\"NASA\"), () -> \"EU\", () -> \"NONE-EU\");\n"
                        + "  }\n"
                        + "}\n");

        new BytecodeStripper().strip(classes);

        final ClassNode gated = read(classes, "test/Gated");
        assertThat("block lambda removed", method(gated, "lambda$text$0", null), is(nullValue()));
        assertThat("orElse lambda kept", method(gated, "lambda$text$1", null), is(not(nullValue())));
        assertThat("no gate call remains", callsGate(gated, "text"), is(false));
        assertThat("returns the orElse branch value", invoke(classes, "test.Gated", "text"), is("NONE-EU"));
    }

    @Test
    void constructorReferenceBranchStrippedWithItsClassAndVerifies() throws Exception {
        final Path classes = compile(
                "test/Gated.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.Gate;\n"
                        + "import com.github.mictaege.jitter.api.OnlyIf;\n"
                        + "public class Gated {\n"
                        + "  interface Policy { }\n"
                        + "  @OnlyIf(\"ESA\") static class EsaPolicy implements Policy { }\n"
                        + "  @OnlyIf(\"NASA\") static class OtherPolicy implements Policy { }\n"
                        + "  public Policy policy() {\n"
                        + "    return Gate.getOnlyIf(java.util.List.of(\"ESA\"), EsaPolicy::new, OtherPolicy::new);\n"
                        + "  }\n"
                        + "}\n");

        final StripResult result = new BytecodeStripper().strip(classes);

        final ClassNode gated = read(classes, "test/Gated");
        assertThat("no gate call remains", callsGate(gated, "policy"), is(false));
        assertThat("no synthetic lambda methods (constructor references)",
                gated.methods.stream().noneMatch(m -> m.name.contains("lambda$")), is(true));
        assertThat("orElse policy class stripped",
                result.getRemovedClasses().contains("test/Gated$OtherPolicy"), is(true));
        final List<String> dangling = ReferenceVerifier.findDanglingReferences(
                java.util.Set.of(classes.toFile()), result.getRemovedClasses(),
                result.getRemovedMembers());
        assertThat("no dangling references from the stripped branch", dangling.isEmpty(), is(true));
        final Object policy = invoke(classes, "test.Gated", "policy");
        assertThat("returns the block branch policy",
                policy.getClass().getSimpleName(), is("EsaPolicy"));
    }

    @Test
    void nestedValueGateInOrElseBranchResolvesPerFlavour() throws Exception {
        final Path classes = compile("test/Gated.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.Gate;\n"
                        + "public class Gated {\n"
                        + "  public String text() {\n"
                        + "    return Gate.getOnlyIf(java.util.List.of(\"ESA\"), () -> \"EU\",\n"
                        + "        () -> Gate.getOnlyIf(java.util.List.of(\"NASA\"), () -> \"NASA\", () -> \"OTHER\"));\n"
                        + "  }\n"
                        + "}\n");

        new BytecodeStripper().strip(classes);

        final ClassNode gated = read(classes, "test/Gated");
        assertThat("outer orElse lambda removed with the nested gate",
                method(gated, "lambda$text$1", null), is(nullValue()));
        assertThat("returns the outer block branch value",
                invoke(classes, "test.Gated", "text"), is("EU"));
    }

    @Test
    void valueGateAsEnumConstantArgumentKeepsNameAndOrdinal() throws Exception {
        final Path classes = compile("test/Gated.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.Gate;\n"
                        + "public class Gated {\n"
                        + "  public enum GatedEnum {\n"
                        + "    REGION(Gate.getOnlyIf(java.util.List.of(\"ESA\"), () -> \"EU\", () -> \"NONE-EU\"));\n"
                        + "    private final String region;\n"
                        + "    GatedEnum(String region) { this.region = region; }\n"
                        + "    public String region() { return region; }\n"
                        + "  }\n"
                        + "  public static String region() { return GatedEnum.REGION.region(); }\n"
                        + "}\n");

        new BytecodeStripper().strip(classes);

        assertThat("enum constant keeps name and ordinal, returns block branch",
                invoke(classes, "test.Gated", "region"), is("EU"));
    }

    @Test
    void valueGateInSwitchTryCatchAndTernaryPositions() throws Exception {
        final Path classes = compile("test/Gated.java",
                "package test;\n"
                        + "import com.github.mictaege.jitter.api.Gate;\n"
                        + "public class Gated {\n"
                        + "  public String inSwitch(int code) {\n"
                        + "    return switch (code) {\n"
                        + "      case 1 -> Gate.getOnlyIf(java.util.List.of(\"ESA\"), () -> \"EU\", () -> \"NONE-EU\");\n"
                        + "      default -> \"OTHER\";\n"
                        + "    };\n"
                        + "  }\n"
                        + "  public String inTryCatch() {\n"
                        + "    try {\n"
                        + "      return Gate.getOnlyIf(java.util.List.of(\"ESA\"), () -> \"EU\", () -> \"NONE-EU\");\n"
                        + "    } catch (RuntimeException e) {\n"
                        + "      return \"ERR\";\n"
                        + "    }\n"
                        + "  }\n"
                        + "  public String inTernary(boolean flag) {\n"
                        + "    return flag\n"
                        + "        ? Gate.getOnlyIf(java.util.List.of(\"ESA\"), () -> \"EU\", () -> \"NONE-EU\")\n"
                        + "        : \"NO\";\n"
                        + "  }\n"
                        + "  public void blockGateInLoop() {\n"
                        + "    for (int i = 0; i < 2; i++) {\n"
                        + "      final int j = i;\n"
                        + "      Gate.onlyIf(java.util.List.of(\"NASA\"), () -> System.out.println(j));\n"
                        + "    }\n"
                        + "  }\n"
                        + "}\n");

        new BytecodeStripper().strip(classes);

        assertThat("switch case branch",
                invoke(classes, "test.Gated", "inSwitch", new Class<?>[]{int.class}, 1), is("EU"));
        assertThat("try body branch", invoke(classes, "test.Gated", "inTryCatch"), is("EU"));
        assertThat("ternary branch",
                invoke(classes, "test.Gated", "inTernary", new Class<?>[]{boolean.class}, true),
                is("EU"));
        invoke(classes, "test.Gated", "blockGateInLoop");
    }

    private static boolean invokesSupplierGet(final ClassNode node, final String methodName) {
        final MethodNode method = method(node, methodName, null);
        if (method == null) {
            return false;
        }
        for (int i = 0; i < method.instructions.size(); i++) {
            final org.objectweb.asm.tree.AbstractInsnNode insn = method.instructions.get(i);
            if (insn instanceof org.objectweb.asm.tree.MethodInsnNode
                    && "java/util/function/Supplier".equals(
                            ((org.objectweb.asm.tree.MethodInsnNode) insn).owner)
                    && "get".equals(((org.objectweb.asm.tree.MethodInsnNode) insn).name)) {
                return true;
            }
        }
        return false;
    }

    private static Object invoke(final Path classes, final String className,
                                 final String methodName) throws Exception {
        return invoke(classes, className, methodName, new Class<?>[0], new Object[0]);
    }

    private static Object invoke(final Path classes, final String className,
                                 final String methodName, final Class<?>[] paramTypes,
                                 final Object... args) throws Exception {
        try (java.net.URLClassLoader loader = new java.net.URLClassLoader(
                new java.net.URL[]{classes.toUri().toURL()},
                GateRemoverTest.class.getClassLoader())) {
            final Class<?> cls = Class.forName(className, true, loader);
            return cls.getMethod(methodName, paramTypes)
                    .invoke(cls.getDeclaredConstructor().newInstance(), args);
        }
    }

    private static boolean callsGate(final ClassNode node, final String methodName) {
        final MethodNode method = method(node, methodName, null);
        if (method == null) {
            return false;
        }
        for (int i = 0; i < method.instructions.size(); i++) {
            final org.objectweb.asm.tree.AbstractInsnNode insn = method.instructions.get(i);
            if (insn instanceof org.objectweb.asm.tree.MethodInsnNode
                    && "com/github/mictaege/jitter/api/Gate"
                            .equals(((org.objectweb.asm.tree.MethodInsnNode) insn).owner)) {
                return true;
            }
        }
        return false;
    }

    private static MethodNode method(final ClassNode node, final String name, final String desc) {
        return node.methods.stream()
                .filter(m -> m.name.equals(name) && (desc == null || m.desc.equals(desc)))
                .findFirst().orElse(null);
    }

    private ClassNode read(final Path classesDir, final String internalName) throws IOException {
        final Path file = classesDir.resolve(internalName + ".class");
        final ClassNode node = new ClassNode();
        new ClassReader(Files.readAllBytes(file)).accept(node, 0);
        return node;
    }

    private Path compile(final String... nameAndSourcePairs) throws IOException {
        final Path sources = Files.createDirectories(workDir.resolve("sources"));
        final Path classes = Files.createDirectories(workDir.resolve("classes"));
        for (int i = 0; i < nameAndSourcePairs.length; i += 2) {
            final Path file = sources.resolve(nameAndSourcePairs[i]);
            Files.createDirectories(file.getParent());
            Files.write(file, nameAndSourcePairs[i + 1].getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        final List<String> javaFiles;
        try (final Stream<Path> files = Files.walk(sources)) {
            javaFiles = files.filter(f -> f.toString().endsWith(".java"))
                    .map(Path::toString).collect(Collectors.toList());
        }
        final List<String> options = new java.util.ArrayList<>();
        options.add("-cp");
        options.add(System.getProperty("java.class.path"));
        options.add("-d");
        options.add(classes.toString());
        options.addAll(javaFiles);
        final int result = compiler.run(null, null, null, options.toArray(new String[0]));
        assertThat("fixture compilation failed", result, is(0));
        return classes;
    }

}
