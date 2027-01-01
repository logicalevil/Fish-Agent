package com.zheng.fishagent.memory;

import com.zheng.fishagent.core.constant.Role;
import com.zheng.fishagent.core.memory.DefaultAgentRunScope;
import com.zheng.fishagent.core.memory.AgentRunScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class DefaultAgentRunScopeTest {

    @Test
    void 键由用户与会话组成() {
        DefaultAgentRunScope scope = new DefaultAgentRunScope("s1", Role.USER, "a-run", "u1");

        assertEquals("u1_s1", scope.toKey());
    }

    @Test
    void 键不包含运行标识() {
        DefaultAgentRunScope first = new DefaultAgentRunScope("s1", Role.USER, "run-1", "u1");
        DefaultAgentRunScope second = new DefaultAgentRunScope("s1", Role.USER, "run-2", "u1");

        assertEquals(first.toKey(), second.toKey(), "runId 不应影响分区键");
    }

    @Test
    void 空白会话标识归一为默认值() {
        AgentRunScope fromNull = new DefaultAgentRunScope(null, Role.USER, "r", "u1");
        AgentRunScope fromBlank = new DefaultAgentRunScope("   ", Role.USER, "r", "u1");

        assertEquals("u1_default", fromNull.toKey());
        assertEquals(fromNull.toKey(), fromBlank.toKey());
    }

    @Test
    void 缺失用户维度时键带前导下划线() {
        AgentRunScope scope = new DefaultAgentRunScope("s1", Role.USER, "r", null);

        assertEquals("_s1", scope.toKey());
    }

    @Test
    void 用户维度缺失时不影响会话区分() {
        AgentRunScope a = new DefaultAgentRunScope("s1", Role.USER, "r", null);
        AgentRunScope b = new DefaultAgentRunScope("s2", Role.USER, "r", null);

        assertNotEquals(a.toKey(), b.toKey());
    }

    @Test
    void 不同用户的同名会话互不冲突() {
        AgentRunScope a = new DefaultAgentRunScope("s1", Role.USER, "r", "u1");
        AgentRunScope b = new DefaultAgentRunScope("s1", Role.USER, "r", "u2");

        assertNotEquals(a.toKey(), b.toKey());
    }

    @Test
    void 运行标识缺失时归一为空串() {
        DefaultAgentRunScope scope = new DefaultAgentRunScope("s1", Role.USER, null, "u1");

        assertEquals("", scope.runId());
        assertEquals("u1_s1", scope.toKey());
    }
}
