package com.zheng.fishagent.tool;

import com.zheng.fishagent.core.exception.FishAgentException;
import com.zheng.fishagent.core.message.ToolCall;
import com.zheng.fishagent.core.tool.Tool;
import com.zheng.fishagent.core.tool.ToolProvider;
import com.zheng.fishagent.core.tool.ToolRegistry;
import com.zheng.fishagent.core.tool.annotation.AgentTool;
import com.zheng.fishagent.core.tool.annotation.ToolParam;
import com.zheng.fishagent.agent.FakeChatModel;
import com.zheng.fishagent.core.agent.Agent;
import com.zheng.fishagent.core.agent.AgentResult;
import com.zheng.fishagent.core.agent.ReActAgent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证 jar 级 SPI 工具自动发现：{@link ToolProvider} + {@link ToolRegistry#registerSpi()}。
 * <p>
 * 不依赖真实 jar：在临时目录里造一份
 * {@code META-INF/services/...ToolProvider} 声明文件，再用独立
 * {@link URLClassLoader} 交给 {@code registerSpi(ClassLoader)}。
 */
class ToolSpiTest {

    /** 直接实现 Tool 的 SPI 工具。 */
    public static class DirectTool implements Tool {
        @Override
        public String name() {
            return "spi_direct";
        }

        @Override
        public String description() {
            return "直接实现 Tool 的 SPI 工具";
        }

        @Override
        public Map<String, Object> parameters() {
            return Map.of("type", "object", "properties", Map.of("query", Map.of("type", "string")));
        }

        @Override
        public String execute(Map<String, Object> arguments) {
            return "direct:" + arguments.get("query");
        }
    }

    /** 含 @AgentTool 方法的普通 Bean，验证注解 Bean 也能经 SPI 注册。 */
    public static class AnnotatedBean {
        @AgentTool("SPI 注解工具，两数相加")
        public int spiAdd(@ToolParam("a") int a, @ToolParam("b") int b) {
            return a + b;
        }
    }

    /** 同时提供 Tool 与注解 Bean 的 provider。 */
    public static class MixedProvider implements ToolProvider {
        @Override
        public List<Object> provide() {
            return List.of(new DirectTool(), new AnnotatedBean());
        }
    }

    /** 返回 null 列表的 provider，验证健壮性。 */
    public static class NullProvider implements ToolProvider {
        @Override
        public List<Object> provide() {
            return null;
        }
    }

    /** 返回列表中含 null 元素的 provider。 */
    public static class NullElementProvider implements ToolProvider {
        @Override
        public List<Object> provide() {
            return Arrays.asList(null, new DirectTool());
        }
    }

    /** provider 内部抛异常，验证失败以 FishAgentException 暴露。 */
    public static class ExplodingProvider implements ToolProvider {
        @Override
        public List<Object> provide() {
            throw new IllegalStateException("provider 炸了");
        }
    }

    private static Path serviceDir;
    private static URLClassLoader loader;

    @BeforeAll
    static void setup() throws IOException {
        serviceDir = Files.createTempDirectory("fishagent-spi-test");
        Path services = serviceDir.resolve("META-INF/services");
        Files.createDirectories(services);
        Files.writeString(services.resolve(ToolProvider.class.getName()), String.join("\n",
                MixedProvider.class.getName(),
                NullProvider.class.getName()), StandardCharsets.UTF_8);
        loader = new URLClassLoader(new URL[]{serviceDir.toUri().toURL()},
                ToolSpiTest.class.getClassLoader());
    }

    @AfterAll
    static void teardown() throws IOException {
        if (loader != null) {
            loader.close();
        }
        deleteRecursively(serviceDir);
    }

    @Test
    void spi声明的工具应被自动注册且两种形态都可用() {
        ToolRegistry registry = new ToolRegistry().registerSpi(loader);

        assertEquals(2, registry.size());
        assertTrue(registry.contains("spi_direct"));
        assertTrue(registry.contains("spiAdd"));
        assertEquals("direct:鱼", registry.execute(
                ToolCall.of("spi_direct", Map.of("query", "鱼"))));
        assertEquals("3", registry.execute(
                ToolCall.of("spiAdd", Map.of("a", 1, "b", 2))));
    }

    @Test
    void 返回null列表或含null元素的provider应被安全忽略() throws IOException {
        Path dir = Files.createTempDirectory("fishagent-spi-null");
        Path services = dir.resolve("META-INF/services");
        Files.createDirectories(services);
        Files.writeString(services.resolve(ToolProvider.class.getName()), String.join("\n",
                NullProvider.class.getName(),
                NullElementProvider.class.getName()), StandardCharsets.UTF_8);
        try (URLClassLoader nullLoader = new URLClassLoader(new URL[]{dir.toUri().toURL()},
                ToolSpiTest.class.getClassLoader())) {
            ToolRegistry registry = new ToolRegistry().registerSpi(nullLoader);
            assertEquals(1, registry.size());
            assertTrue(registry.contains("spi_direct"));
        } finally {
            deleteRecursively(dir);
        }
    }

    @Test
    void provider提供的结果与手动注册一致() {
        ToolRegistry fromSpi = new ToolRegistry().registerSpi(loader);
        ToolRegistry manual = new ToolRegistry()
                .register(new DirectTool())
                .register(new AnnotatedBean());
        assertEquals(manual.size(), fromSpi.size());
        assertEquals(manual.specs(), fromSpi.specs());
    }

    @Test
    void provider内部抛异常应以FishAgentException暴露() throws IOException {
        Path dir = Files.createTempDirectory("fishagent-spi-bad");
        Path services = dir.resolve("META-INF/services");
        Files.createDirectories(services);
        Files.writeString(services.resolve(ToolProvider.class.getName()),
                ExplodingProvider.class.getName(), StandardCharsets.UTF_8);
        try (URLClassLoader badLoader = new URLClassLoader(new URL[]{dir.toUri().toURL()},
                ToolSpiTest.class.getClassLoader())) {
            assertThrows(FishAgentException.class, () -> new ToolRegistry().registerSpi(badLoader));
        } finally {
            deleteRecursively(dir);
        }
    }

    @Test
    void 未声明任何SPI时registerSpi为空操作() throws IOException {
        Path empty = Files.createTempDirectory("fishagent-spi-empty");
        try (URLClassLoader emptyLoader = new URLClassLoader(new URL[]{empty.toUri().toURL()},
                ToolSpiTest.class.getClassLoader())) {
            ToolRegistry registry = new ToolRegistry().registerSpi(emptyLoader);
            assertTrue(registry.isEmpty());
        } finally {
            deleteRecursively(empty);
        }
    }

    @Test
    void 构建Agent时默认自动扫描SPI工具() {
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(loader);
        try {
            FakeChatModel model = new FakeChatModel().thenText("ok");
            Agent agent = ReActAgent.builder()
                    .model(model)
                    .streaming(false)
                    .build();

            assertTrue(agent.tools().stream().anyMatch(t -> t.name().equals("spi_direct")));
            assertTrue(agent.tools().stream().anyMatch(t -> t.name().equals("spiAdd")));
        } finally {
            Thread.currentThread().setContextClassLoader(original);
        }
    }

    @Test
    void spiTools为false时关闭自动扫描() {
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(loader);
        try {
            Agent agent = ReActAgent.builder()
                    .model(new FakeChatModel().thenText("ok"))
                    .streaming(false)
                    .spiTools(false)
                    .build();

            assertTrue(agent.tools().isEmpty());
        } finally {
            Thread.currentThread().setContextClassLoader(original);
        }
    }

    @Test
    void 同一注册表重复调用registerSpi不会因重名报错() {
        ToolRegistry registry = new ToolRegistry().registerSpi(loader);
        // 幂等：再扫一次不应抛重复注册异常
        registry.registerSpi(loader);
        assertEquals(2, registry.size());
    }

    @Test
    void 默认扫描后门面构建Agent也能看到SPI工具() {
        ClassLoader original = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(loader);
        try {
            Agent agent = com.zheng.fishagent.FishAgent.builder()
                    .model(new FakeChatModel().thenText("ok"))
                    .streaming(false)
                    .build();

            assertTrue(agent.tools().stream().anyMatch(t -> t.name().equals("spi_direct")));
        } finally {
            Thread.currentThread().setContextClassLoader(original);
        }
    }

    private static void deleteRecursively(Path dir) throws IOException {
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }
}
