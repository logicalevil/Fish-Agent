package com.zheng.fishagent.memory;

import com.zheng.fishagent.core.constant.Role;
import com.zheng.fishagent.core.lock.MemoryLock;
import com.zheng.fishagent.core.memory.AgentRunScope;
import com.zheng.fishagent.core.memory.ContextTrimmer;
import com.zheng.fishagent.core.memory.DefaultAgentRunScope;
import com.zheng.fishagent.core.memory.DefaultContextTrimmer;
import com.zheng.fishagent.core.memory.DelegateMemoryView;
import com.zheng.fishagent.core.memory.InMemoryMessageStore;
import com.zheng.fishagent.core.memory.MessageStore;
import com.zheng.fishagent.core.message.content.Content;
import com.zheng.fishagent.core.message.content.TextContent;
import com.zheng.fishagent.core.message.message.Message;
import com.zheng.fishagent.core.message.message.UserMessage;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DelegateMemoryViewTest {

    private static UserMessage user(String text) {
        return new UserMessage(List.of((Content) new TextContent(text)));
    }

    private static DefaultAgentRunScope scope(String sessionId) {
        return new DefaultAgentRunScope(sessionId, Role.USER, "run", "u1");
    }

    private static DelegateMemoryView view(String sessionId, MessageStore store, ContextTrimmer trimmer) {
        return new DelegateMemoryView(new ArrayList<>(), scope(sessionId), store, MemoryLock.local(), trimmer);
    }

    @Test
    void 构造时必填参数不允许为空() {
        assertThrows(NullPointerException.class, () ->
                new DelegateMemoryView(null, scope("s1"), new InMemoryMessageStore(), null));
        assertThrows(NullPointerException.class, () ->
                new DelegateMemoryView(new ArrayList<>(), null, new InMemoryMessageStore(), null));
        assertThrows(NullPointerException.class, () ->
                new DelegateMemoryView(new ArrayList<>(), scope("s1"), null, null));
    }

    @Test
    void 便捷工厂在内存中构造视图() {
        DelegateMemoryView memory = DelegateMemoryView.inMemory("s1");
        memory.add(user("a"));

        assertEquals(1, memory.size());
        assertFalse(memory.isEmpty());
        assertEquals("_s1", memory.scope().toKey());
    }

    @Test
    void 便捷工厂可指定裁剪器() {
        DelegateMemoryView memory = DelegateMemoryView.inMemory("s1", new DefaultContextTrimmer(1));
        memory.add(user("a"));
        memory.add(user("b"));

        assertEquals(1, memory.context().size());
        assertEquals(2, memory.history().size());
    }

    @Test
    void 追加消息同时进入存储与上下文缓冲() {
        MessageStore store = new InMemoryMessageStore();
        DelegateMemoryView memory = view("s1", store, new DefaultContextTrimmer(10));

        memory.add(user("a"));
        memory.add(user("b"));

        assertEquals(2, memory.history().size());
        assertEquals(2, memory.context().size());
        assertEquals(2, store.load(scope("s1"), 0, 0).size());
    }

    @Test
    void 空消息被忽略() {
        DelegateMemoryView memory = view("s1", new InMemoryMessageStore(), new DefaultContextTrimmer(10));

        memory.add(null);

        assertTrue(memory.isEmpty());
    }

    @Test
    void 批量追加按顺序写入() {
        DelegateMemoryView memory = view("s1", new InMemoryMessageStore(), new DefaultContextTrimmer(10));

        memory.addAll(List.of(user("a"), user("b"), user("c")));

        assertEquals(3, memory.size());
        assertEquals("a", memory.history().get(0).contentList().get(0).text());
        assertEquals("c", memory.history().get(2).contentList().get(0).text());
    }

    @Test
    void 批量追加空列表无操作() {
        DelegateMemoryView memory = view("s1", new InMemoryMessageStore(), new DefaultContextTrimmer(10));

        memory.addAll(null);
        memory.addAll(List.of());

        assertTrue(memory.isEmpty());
    }

    @Test
    void 清空同时清空存储与上下文缓冲() {
        MessageStore store = new InMemoryMessageStore();
        DelegateMemoryView memory = view("s1", store, new DefaultContextTrimmer(10));
        memory.add(user("a"));

        memory.clear();

        assertTrue(memory.isEmpty());
        assertTrue(memory.context().isEmpty());
        assertTrue(store.load(scope("s1"), 0, 0).isEmpty());
    }

    @Test
    void 上下文经过裁剪而历史保持完整() {
        ContextTrimmer trimmer = new DefaultContextTrimmer(2);
        DelegateMemoryView memory = view("s1", new InMemoryMessageStore(), trimmer);
        for (int i = 0; i < 5; i++) {
            memory.add(user("m" + i));
        }

        assertEquals(2, memory.context().size());
        assertEquals(5, memory.history().size());
        assertEquals("m3", memory.context().get(0).contentList().get(0).text());
    }

    @Test
    void 读取结果是不可变副本() {
        DelegateMemoryView memory = view("s1", new InMemoryMessageStore(), new DefaultContextTrimmer(10));
        memory.add(user("a"));

        assertThrows(UnsupportedOperationException.class, () -> memory.history().clear());
    }

    @Test
    void 作用域可读且为构造时注入的值() {
        AgentRunScope s1 = scope("s1");
        DelegateMemoryView memory = new DelegateMemoryView(
                new ArrayList<>(), s1, new InMemoryMessageStore(), MemoryLock.local(), null);

        assertEquals(s1, memory.scope());
    }

    @Test
    void 不同会话的视图互不可见() {
        MessageStore store = new InMemoryMessageStore();
        DelegateMemoryView a = view("s1", store, new DefaultContextTrimmer(10));
        DelegateMemoryView b = view("s2", store, new DefaultContextTrimmer(10));
        a.add(user("a"));
        b.add(user("b"));

        assertEquals(1, a.history().size());
        assertEquals(1, b.history().size());
        assertEquals("a", a.history().get(0).contentList().get(0).text());
    }

    @Test
    void 存储写入失败时上下文不被污染() {
        MessageStore failing = new MessageStore() {
            @Override
            public Long append(AgentRunScope scope, Message message) {
                throw new IllegalStateException("boom");
            }

            @Override
            public List<com.zheng.fishagent.core.memory.StoredMessage> load(AgentRunScope scope, long afterSeq, int limit) {
                return List.of();
            }

            @Override
            public void clear(AgentRunScope scope) {
            }
        };
        DelegateMemoryView memory = view("s1", failing, new DefaultContextTrimmer(10));

        assertThrows(IllegalStateException.class, () -> memory.add(user("a")));
        assertTrue(memory.context().isEmpty(), "落库失败时内存上下文不应出现该消息");
    }

    @Test
    void 访问会经过注入的锁() {
        AtomicInteger calls = new AtomicInteger();
        MemoryLock spy = new MemoryLock() {
            @Override
            public boolean isDistributed() {
                return false;
            }

            @Override
            public <T> T execute(AgentRunScope scope, Duration timeout, java.util.function.Supplier<T> action) {
                calls.incrementAndGet();
                return action.get();
            }
        };
        DelegateMemoryView memory = new DelegateMemoryView(
                new ArrayList<>(), scope("s1"), new InMemoryMessageStore(), spy, new DefaultContextTrimmer(10));

        memory.add(user("a"));
        memory.history();
        memory.context();

        assertTrue(calls.get() >= 3, "add / history / context 都应经过锁");
    }

    @Test
    void 两个视图共享存储时经过同一把本地锁互斥() throws Exception {
        MessageStore store = new InMemoryMessageStore();
        DelegateMemoryView a = new DelegateMemoryView(
                new ArrayList<>(), scope("s1"), store, MemoryLock.local(), new DefaultContextTrimmer(10));
        DelegateMemoryView b = new DelegateMemoryView(
                new ArrayList<>(), scope("s1"), store, MemoryLock.local(), new DefaultContextTrimmer(10));

        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger inside = new AtomicInteger();
        AtomicBoolean overlapped = new AtomicBoolean(false);
        CountDownLatch done = new CountDownLatch(2);

        Runnable taskA = () -> {
            try {
                start.await();
                a.add(user("x"));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        };
        Runnable taskB = () -> {
            try {
                start.await();
                inside.incrementAndGet();
                if (inside.get() > 1) {
                    overlapped.set(true);
                }
                inside.decrementAndGet();
                b.history();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        };

        new Thread(taskA).start();
        new Thread(taskB).start();
        start.countDown();

        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertFalse(overlapped.get());
    }
}
