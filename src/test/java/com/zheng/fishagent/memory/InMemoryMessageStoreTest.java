package com.zheng.fishagent.memory;

import com.zheng.fishagent.core.memory.DefaultAgentRunScope;
import com.zheng.fishagent.core.memory.InMemoryMessageStore;
import com.zheng.fishagent.core.memory.MessageStore;
import com.zheng.fishagent.core.memory.StoredMessage;
import com.zheng.fishagent.core.message.content.Content;
import com.zheng.fishagent.core.message.content.TextContent;
import com.zheng.fishagent.core.message.message.Message;
import com.zheng.fishagent.core.message.message.UserMessage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InMemoryMessageStoreTest {

    private static UserMessage user(String text) {
        return new UserMessage(List.of((Content) new TextContent(text)));
    }

    private static DefaultAgentRunScope scope(String sessionId) {
        return new DefaultAgentRunScope(sessionId, null, null, "u1");
    }

    @Test
    void 空会话加载返回空列表() {
        MessageStore store = new InMemoryMessageStore();

        assertTrue(store.load(scope("s1"), 0, 0).isEmpty());
    }

    @Test
    void 追加后可按会话加载() {
        MessageStore store = new InMemoryMessageStore();
        DefaultAgentRunScope s1 = scope("s1");

        Long seq1 = store.append(s1, user("a"));
        Long seq2 = store.append(s1, user("b"));

        assertNotNull(seq1);
        assertNotNull(seq2);
        assertEquals(seq1 + 1, seq2, "同一会话内序号严格递增");

        List<StoredMessage> loaded = store.load(s1, 0, 0);
        assertEquals(2, loaded.size());
        assertEquals("a", loaded.get(0).message().contentList().get(0).text());
        assertEquals(seq1, loaded.get(0).seq());
    }

    @Test
    void 不同会话互相隔离() {
        MessageStore store = new InMemoryMessageStore();
        store.append(scope("s1"), user("one"));
        store.append(scope("s2"), user("two"));

        List<StoredMessage> s1 = store.load(scope("s1"), 0, 0);
        List<StoredMessage> s2 = store.load(scope("s2"), 0, 0);

        assertEquals(1, s1.size());
        assertEquals("one", s1.get(0).message().contentList().get(0).text());
        assertEquals(1, s2.size());
        assertEquals("two", s2.get(0).message().contentList().get(0).text());
    }

    @Test
    void 清空只影响指定会话() {
        MessageStore store = new InMemoryMessageStore();
        store.append(scope("s1"), user("one"));
        store.append(scope("s2"), user("two"));

        store.clear(scope("s1"));

        assertTrue(store.load(scope("s1"), 0, 0).isEmpty());
        assertEquals(1, store.load(scope("s2"), 0, 0).size());
    }

    @Test
    void 按序号增量加载() {
        MessageStore store = new InMemoryMessageStore();
        DefaultAgentRunScope s1 = scope("s1");
        Long seq1 = store.append(s1, user("a"));
        Long seq2 = store.append(s1, user("b"));
        Long seq3 = store.append(s1, user("c"));

        List<StoredMessage> afterSeq1 = store.load(s1, seq1, 0);
        assertEquals(2, afterSeq1.size());
        assertEquals(seq2, afterSeq1.get(0).seq());
        assertEquals(seq3, afterSeq1.get(1).seq());

        assertTrue(store.load(s1, seq3, 0).isEmpty(), "游标等于最新序号时无新消息");
    }

    @Test
    void 限制返回条数() {
        MessageStore store = new InMemoryMessageStore();
        DefaultAgentRunScope s1 = scope("s1");
        store.append(s1, user("a"));
        store.append(s1, user("b"));
        store.append(s1, user("c"));

        List<StoredMessage> limited = store.load(s1, 0, 2);

        assertEquals(2, limited.size());
    }

    @Test
    void 追加空消息返回空且不写入() {
        MessageStore store = new InMemoryMessageStore();
        DefaultAgentRunScope s1 = scope("s1");

        assertNull(store.append(s1, null));
        assertTrue(store.load(s1, 0, 0).isEmpty());
    }

    @Test
    void 返回的消息保留原始引用() {
        MessageStore store = new InMemoryMessageStore();
        DefaultAgentRunScope s1 = scope("s1");
        Message original = user("a");

        store.append(s1, original);

        assertEquals(original, store.load(s1, 0, 0).get(0).message());
    }

    @Test
    void 全局序号在会话间不保证连续但仍严格递增() {
        MessageStore store = new InMemoryMessageStore();
        Long a = store.append(scope("s1"), user("a"));
        Long b = store.append(scope("s2"), user("b"));

        assertTrue(b > a);
    }
}
