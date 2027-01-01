package com.zheng.fishagent.core.tool;

import java.util.List;

/**
 * 工具发现扩展点（SPI）。
 * <p>
 * 第三方 jar 只需实现本接口，并在
 * {@code META-INF/services/com.zheng.fishagent.core.tool.ToolProvider}
 * 中声明实现类的全限定名（或通过 JPMS 的 {@code provides} 声明），
 * 框架即可通过 {@link java.util.ServiceLoader} 自动发现它。
 *
 * <pre>{@code
 * public class MyToolsProvider implements ToolProvider {
 *     @Override
 *     public List<Object> provide() {
 *         return List.of(new MyTools());   // 含 @AgentTool 方法的 Bean
 *     }
 * }
 * }</pre>
 *
 * <p>提示：第三方 jar 对本 SDK 的依赖应声明为 {@code provided}（或 {@code compile}），
 * 运行时由宿主统一提供，不要把 SDK 重复打进自己的 jar。
 */
public interface ToolProvider {

    /**
     * 返回要注册进 {@link ToolRegistry} 的对象。
     * <p>
     * 元素可以是任意实现 {@link Tool} 的实例，也可以是含 {@code @AgentTool} 方法的
     * 普通 Bean；框架会按元素的实际类型分别走对应注册路径。
     * 返回 {@code null} 或含 {@code null} 元素时会被安全忽略。
     */
    List<Object> provide();
}
