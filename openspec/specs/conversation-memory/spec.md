# conversation-memory Specification

## Purpose

定义会话记忆的契约：记忆视图接口、进程内消息存储与滑动窗口裁剪，以及消息与工具调用在可移植映射中的序列化形式。

## Requirements
### Requirement: ChatMemoryView 是会话记忆的唯一入口

`ChatMemoryView` SHALL 是 Agent 读写会话记忆的唯一接口，SHALL 暴露 `add(Message)`、`addAll(List<Message>)`、`context()`、`history()`、`clear()`、`size()`、`isEmpty()`。各实现 SHALL 返回调用方可安全读取而不会改动已存历史的列表。`context()` 返回可经裁剪的上下文，`history()` SHALL 返回完整原文。框架 SHALL NOT 再提供其它会话记忆接口。

#### Scenario: 追加并读取消息
- **WHEN** 通过 `addAll` 追加两条消息
- **THEN** `size()` 为 2，且 `history()` 按插入顺序返回它们

#### Scenario: 上下文与历史分离
- **WHEN** 裁剪器使 `context()` 只返回最近若干条消息
- **THEN** `history()` 仍返回全部消息

#### Scenario: 清空后记忆为空
- **WHEN** 调用 `clear()`
- **THEN** `isEmpty()` 为 true

#### Scenario: null 消息被忽略
- **WHEN** 调用 `add(null)`
- **THEN** 不抛异常且规模不变

#### Scenario: null 批量值被忽略
- **WHEN** 调用 `addAll(null)`
- **THEN** 不抛异常且记忆不变

### Requirement: 内存消息存储是默认实现

`InMemoryMessageStore` SHALL 按 `AgentRunScope.toKey()` 隔离会话并在进程内保存消息，为每个会话维护单调递增序号以支持增量加载（`afterSeq`）。当 Agent 组装时未指定记忆视图，它 SHALL 由 `DelegateMemoryView` 与 `DefaultAgentRunScope`、`MemoryLock.local()`、`DefaultContextTrimmer` 一起作为默认记忆。

#### Scenario: 裸 Agent 的默认记忆
- **WHEN** 以 `ReActAgent.builder().model(...).build()` 组装且未指定记忆视图
- **THEN** `memoryView()` 返回 `DelegateMemoryView`

#### Scenario: 会话按作用域隔离
- **WHEN** 以两个不同的 `AgentRunScope` 向同一 `InMemoryMessageStore` 追加消息
- **THEN** 每个作用域只能读到自己的消息

#### Scenario: 序号支持增量加载
- **WHEN** 以 `afterSeq` 大于已存序号的参数调用 `load`
- **THEN** 不返回任何消息

#### Scenario: 清空仅作用于本会话
- **WHEN** 对一个作用域调用 `clear()`
- **THEN** 其它作用域已存的消息不受影响

### Requirement: 上下文裁剪在保留系统消息的前提下限制上下文

`ContextTrimmer.trim(List<Message>)` SHALL 接收原始消息列表并返回裁剪后的上下文。默认实现 `DefaultContextTrimmer` SHALL 最多返回 `maxMessages` 条非 SYSTEM 消息，同时 SHALL 始终包含全部 SYSTEM 消息，并在窗口起点落在 TOOL 上时向前补齐其配对。`AbstractChatMemoryView` SHALL 把裁剪收敛在 `context()` 中，子类只提供未经裁剪的 `rawContext()` 与完整历史。

#### Scenario: 窗口保留最近的非系统消息
- **WHEN** 大小为 3 的窗口收到 1 条 SYSTEM 消息与 6 条 USER 消息
- **THEN** `context()` 返回 4 条
- **AND** 第一条是 SYSTEM 消息
- **AND** 第二条是第 4 条 USER 消息
- **AND** 最后一条是第 6 条 USER 消息

#### Scenario: 完整历史不受窗口影响
- **WHEN** 在上述例子上调用 `history()`
- **THEN** 返回全部 7 条已存消息

#### Scenario: 历史短于窗口时整体返回
- **WHEN** 非 SYSTEM 消息数量不超过 `maxMessages`
- **THEN** `context()` 返回全部这些消息加上全部 SYSTEM 消息

#### Scenario: SYSTEM 保留且位于最前
- **WHEN** 反复追加消息直到窗口滑动
- **THEN** 所有 SYSTEM 消息仍按原始顺序出现在结果的最前面

#### Scenario: 自定义裁剪器可替换
- **WHEN** 以自定义 `ContextTrimmer` 构造 `DelegateMemoryView`
- **THEN** `context()` 使用该裁剪器，`history()` 不受影响

### Requirement: 记忆的并发保护由 MemoryLock 承担

框架内所有 `ChatMemoryView` 实现的并发保护 SHALL 经由 `MemoryLock`，SHALL NOT 在实现内部直接使用 `synchronized`。`DelegateMemoryView` SHALL 用注入的锁保护 `add`、`clear`、`history()`、`rawContext()` 四处访问，保证「落库 + 内存缓冲」两层不会撕裂。未显式配置锁时，实现 SHALL 使用不引入额外依赖的本地实现。

#### Scenario: 未配置锁时默认可用
- **WHEN** 组装任意 `ChatMemoryView` 实现且不配置锁
- **THEN** 该记忆可正常工作，且不因此新增运行时依赖

#### Scenario: 配置跨进程锁后互斥范围扩大
- **WHEN** 为记忆配置 `isDistributed()` 为 true 的锁
- **THEN** 对同一资源标识的并发访问在多个实例之间互斥

#### Scenario: 写入先落库后更新内存
- **WHEN** 底层 `MessageStore.append` 抛出异常
- **THEN** 内存上下文缓冲不被污染，`context()` 中不出现该消息

### Requirement: 记忆视图实现基于消息存储与作用域

`DelegateMemoryView` SHALL 以 `MessageStore` 为真相源承载完整历史，并以内存列表承载上下文缓冲，SHALL 通过 `AgentRunScope` 划分会话。`AgentRunScope.toKey()` SHALL 只使用稳定字段（用户 + 会话），SHALL NOT 包含 `runId`。`sessionId` 为 null 或空白时 SHALL 归一为默认会话名。

#### Scenario: 作用域键不含 runId
- **WHEN** 以相同 `userId` 与 `sessionId`、不同 `runId` 构造两个 `DefaultAgentRunScope`
- **THEN** 两者的 `toKey()` 相等

#### Scenario: 空白会话标识归一为默认值
- **WHEN** 以 null 或空白 `sessionId` 构造 `DefaultAgentRunScope`
- **THEN** `toKey()` 使用默认会话名

#### Scenario: 完整历史来自存储
- **WHEN** 通过 `DelegateMemoryView` 追加消息后再读取 `history()`
- **THEN** 返回 `MessageStore` 中已存消息的副本

#### Scenario: 添加空记忆视图时构造失败
- **WHEN** 以 null 的 `messageStore`、`agentRunScope` 或 `contextMessage` 构造 `DelegateMemoryView`
- **THEN** 抛出 `NullPointerException`，消息包含对应字段的「不能为空」

### Requirement: 消息通过可移植的映射表示完成往返

`Message` SHALL 通过 `toMap()` 序列化、通过 `BaseMessage.fromMap(Map)` 反序列化，且不丢失角色、内容块、工具调用、工具名或工具调用标识。工具调用 SHALL 以 `id`、`name`、`arguments` 序列化。当相应内容不存在时，`toolCalls`、`toolName` 与 `toolCallId` 键 SHALL 被省略。

#### Scenario: 普通消息往返
- **WHEN** 一条用户消息被序列化后再反序列化
- **THEN** 得到的消息等于原消息

#### Scenario: 工具调用消息往返
- **WHEN** 一条携带工具调用的助手消息被序列化后再反序列化
- **THEN** 工具调用的名称与参数映射被保留

#### Scenario: 可选键被省略
- **WHEN** 一条消息既无工具调用也无工具名
- **THEN** 其映射只包含 `role` 与 `content`

#### Scenario: 未知角色退化为 user
- **WHEN** 映射携带无法识别的角色值或缺失角色
- **THEN** 得到的消息角色为 `USER`

#### Scenario: 角色值忽略大小写匹配
- **WHEN** 映射携带角色 `ASSISTANT` 或 `assistant`
- **THEN** 两者都反序列化为 `Role.ASSISTANT`

### Requirement: 消息是不可变值对象

`Message` SHALL 不可变：构造要求角色非 null，内容块列表被防御性复制为不可变列表，相等性与哈希值由角色、内容与子类特有字段共同决定。

#### Scenario: null 角色被拒绝
- **WHEN** 以 null 角色构建 `BaseMessage`
- **THEN** 抛出 `NullPointerException`，消息包含 `role 不能为空`

#### Scenario: 内容块列表被复制
- **WHEN** 以可变内容列表构建消息，随后修改该列表
- **THEN** 消息的 `contentList()` 保持不变

#### Scenario: 相等性计入子类字段
- **WHEN** 比较两条内容相同、工具调用不同的助手消息
- **THEN** 两者不相等

### Requirement: 工具调用携带稳定标识与不可变参数

`ToolCall` SHALL 是含 `id`、`name`、`arguments` 的 record。null 或空白的 id SHALL 被替换为生成的 UUID。参数映射 SHALL 被防御性复制且不可修改。

#### Scenario: 缺失的 id 被生成
- **WHEN** 以 null id 创建 `ToolCall`
- **THEN** `id()` 为非空白标识

#### Scenario: 参数映射不可变
- **WHEN** 修改工具调用返回的参数映射
- **THEN** 抛出 `UnsupportedOperationException`

#### Scenario: 便捷工厂提供 id
- **WHEN** 使用 `ToolCall.of(name, arguments)`
- **THEN** 所得调用的 id 为非空白生成值
