package com.zheng.fishagent.memory;

import com.zheng.fishagent.core.constant.Role;
import com.zheng.fishagent.core.memory.ContextTrimmer;
import com.zheng.fishagent.core.memory.DefaultContextTrimmer;
import com.zheng.fishagent.core.message.ToolCall;
import com.zheng.fishagent.core.message.content.Content;
import com.zheng.fishagent.core.message.content.TextContent;
import com.zheng.fishagent.core.message.message.AssistantMessage;
import com.zheng.fishagent.core.message.message.Message;
import com.zheng.fishagent.core.message.message.SystemMessage;
import com.zheng.fishagent.core.message.message.ToolMessage;
import com.zheng.fishagent.core.message.message.UserMessage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultContextTrimmerTest {

    private static List<Content> text(String value) {
        return List.of((Content) new TextContent(value));
    }

    private static UserMessage user(String value) {
        return new UserMessage(text(value));
    }

    private static AssistantMessage assistant(String value) {
        return new AssistantMessage(text(value), List.of());
    }

    private static AssistantMessage assistantWithTool(String value) {
        return new AssistantMessage(text(value), List.of(ToolCall.of("call-1", Map.of())));
    }

    private static ToolMessage tool(String name) {
        return new ToolMessage(text("ok"), "call-1", name);
    }

    private static SystemMessage system(String value) {
        return new SystemMessage(text(value));
    }

    private static String textOf(Message message) {
        return message.contentList().get(0).text();
    }

    private static List<Message> messages(Message... items) {
        List<Message> list = new ArrayList<>();
        for (Message item : items) {
            list.add(item);
        }
        return list;
    }

    @Test
    void 默认窗口大小应为三十() {
        assertEquals(30, new DefaultContextTrimmer().maxMessages());
    }

    @Test
    void 窗口大小不低于一() {
        assertEquals(1, new DefaultContextTrimmer(0).maxMessages());
        assertEquals(1, new DefaultContextTrimmer(-5).maxMessages());
    }

    @Test
    void 空输入返回空列表() {
        ContextTrimmer trimmer = new DefaultContextTrimmer(5);

        assertTrue(trimmer.trim(null).isEmpty());
        assertTrue(trimmer.trim(List.of()).isEmpty());
    }

    @Test
    void 历史短于窗口时全部返回() {
        ContextTrimmer trimmer = new DefaultContextTrimmer(5);
        List<Message> source = messages(user("m0"), user("m1"), user("m2"));

        List<? extends Message> result = trimmer.trim(source);

        assertEquals(3, result.size());
        assertSame(source.get(0), result.get(0));
    }

    @Test
    void 窗口只保留最近的非系统消息() {
        ContextTrimmer trimmer = new DefaultContextTrimmer(3);
        List<Message> source = new ArrayList<>();
        source.add(system("sys"));
        for (int i = 0; i < 6; i++) {
            source.add(user("m" + i));
        }

        List<? extends Message> result = trimmer.trim(source);

        assertEquals(4, result.size());
        assertEquals(Role.SYSTEM, result.get(0).role());
        assertEquals("m3", textOf(result.get(1)));
        assertEquals("m5", textOf(result.get(3)));
    }

    @Test
    void 系统消息保留且位于最前() {
        ContextTrimmer trimmer = new DefaultContextTrimmer(2);
        List<Message> source = messages(
                system("s1"), user("u1"), system("s2"), user("u2"), user("u3"));

        List<? extends Message> result = trimmer.trim(source);

        assertEquals(4, result.size());
        assertEquals(Role.SYSTEM, result.get(0).role());
        assertEquals(Role.SYSTEM, result.get(1).role());
        assertEquals("s1", textOf(result.get(0)));
        assertEquals("s2", textOf(result.get(1)));
        assertEquals("u2", textOf(result.get(2)));
        assertEquals("u3", textOf(result.get(3)));
    }

    @Test
    void 窗口起点落在工具结果时向前补齐助手消息() {
        ContextTrimmer trimmer = new DefaultContextTrimmer(1);
        List<Message> source = messages(user("q"), assistantWithTool("call"), tool("t"));

        List<? extends Message> result = trimmer.trim(source);

        assertEquals(2, result.size());
        assertEquals(Role.ASSISTANT, result.get(0).role());
        assertEquals(Role.TOOL, result.get(1).role());
    }

    @Test
    void 工具结果连续超出窗口时停在上一个非工具消息处() {
        ContextTrimmer trimmer = new DefaultContextTrimmer(1);
        List<Message> source = messages(
                user("u0"), user("u1"), user("u2"), tool("t1"), tool("t2"));

        List<? extends Message> result = trimmer.trim(source);

        // 连续 TOOL 会退到最近的非 TOOL 消息（u2），实际返回 3 条
        assertEquals(3, result.size());
        assertEquals(Role.USER, result.get(0).role());
        assertEquals("u2", textOf(result.get(0)));
        assertEquals(Role.TOOL, result.get(1).role());
        assertEquals(Role.TOOL, result.get(2).role());
    }

    @Test
    void 工具结果后存在助手消息时回退到最近的助手消息() {
        ContextTrimmer trimmer = new DefaultContextTrimmer(1);
        List<Message> source = messages(
                user("u0"), assistant("a1"), user("u1"), assistant("a2"), tool("t1"), tool("t2"));

        List<? extends Message> result = trimmer.trim(source);

        assertEquals(3, result.size());
        assertEquals(Role.ASSISTANT, result.get(0).role());
        assertEquals("a2", textOf(result.get(0)));
        assertEquals(Role.TOOL, result.get(1).role());
        assertEquals(Role.TOOL, result.get(2).role());
    }

    @Test
    void 裁剪结果是不可变列表且不修改入参() {
        ContextTrimmer trimmer = new DefaultContextTrimmer(2);
        List<Message> source = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            source.add(user("m" + i));
        }
        List<Message> snapshot = List.copyOf(source);

        List<? extends Message> result = trimmer.trim(source);

        assertEquals(snapshot, source, "trim 不应修改入参");
        assertNotSame(source, result);
        assertThrows(UnsupportedOperationException.class, () -> {
            @SuppressWarnings("unchecked")
            List<Message> writable = (List<Message>) result;
            writable.add(user("x"));
        });
    }

    @Test
    void 返回列表中的消息保持原始引用() {
        ContextTrimmer trimmer = new DefaultContextTrimmer(5);
        List<Message> source = messages(user("a"), user("b"));

        List<? extends Message> result = trimmer.trim(source);

        assertEquals(2, result.size());
        assertSame(source.get(0), result.get(0));
        assertSame(source.get(1), result.get(1));
    }

    @Test
    void 输入中的空消息被跳过() {
        ContextTrimmer trimmer = new DefaultContextTrimmer(3);
        List<Message> source = new ArrayList<>();
        source.add(user("a"));
        source.add(null);
        source.add(user("b"));

        List<? extends Message> result = trimmer.trim(source);

        assertEquals(2, result.size());
    }
}
