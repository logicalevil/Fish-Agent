package com.zheng.fishagent;

import com.zheng.fishagent.core.agent.Agent;
import com.zheng.fishagent.core.agent.AgentResult;
import com.zheng.fishagent.agent.FakeChatModel;
import com.zheng.fishagent.core.exception.FishAgentException;
import com.zheng.fishagent.core.llm.ChatResponse;
import com.zheng.fishagent.core.llm.TokenUsage;
import com.zheng.fishagent.core.message.ToolCall;
import com.zheng.fishagent.core.tool.annotation.AgentTool;
import com.zheng.fishagent.core.tool.annotation.ToolParam;
import com.zheng.fishagent.testkit.Messages;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;


import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证对外入口门面 {@link FishAgent} 的组装行为。
 */
class FishAgentTest {

    static class MathTools {
        @AgentTool("计算两个整数之和")
        public int add(@ToolParam("第一个加数") int a, @ToolParam("第二个加数") int b) {
            return a + b;
        }
    }

    @Test
    void 门面应组装模型工具与记忆并完成一轮工具调用() {
        FakeChatModel model = new FakeChatModel()
                .then(new ChatResponse(
                        Messages.assistant("", List.of(ToolCall.of("add", Map.of("a", 1, "b", 2)))),
                        new TokenUsage(10, 5),
                        "stop"))
                .thenText("答案是 3");

        Agent agent = FishAgent.builder()
                .model(model)
                .toolBean(new MathTools())
                .session("facade-test")
                .streaming(false)
                .build();

        AgentResult result = agent.run("1+2 等于几");

        assertTrue(result.success());
        assertEquals("答案是 3", result.text());
        assertEquals(2, result.iterations());
        // 视图是读写记忆的唯一入口：一轮工具调用应留下 user / assistant / tool / assistant 四条
        assertEquals(4, agent.memoryView().history().size());
    }

    @Test
    void 未指定模型时应快速失败() {
        FishAgentException error = assertThrows(FishAgentException.class, () -> FishAgent.builder().build());
        assertTrue(error.getMessage().contains("未指定模型"));
    }

    @Test
    void 门面应能通过SPI自动注册工具() {
        FakeChatModel model = new FakeChatModel().thenText("ok");
        // 本模块测试 classpath 上没有 META-INF/services 声明，toolsFromSpi() 应为空操作而非抛异常
        Agent agent = FishAgent.builder()
                .model(model)
                .toolsFromSpi()
                .session("spi-facade-test")
                .streaming(false)
                .build();

        assertTrue(agent.tools().isEmpty());
        assertTrue(agent.run("hi").success());
    }
}
