package com.example.ragbilibili.service.impl;

import com.example.ragbilibili.config.ChatRetrievalProperties;
import com.example.ragbilibili.entity.Message;
import com.example.ragbilibili.entity.Session;
import com.example.ragbilibili.entity.Video;
import com.example.ragbilibili.enums.MessageRole;
import com.example.ragbilibili.enums.SessionType;
import com.example.ragbilibili.mapper.VideoMapper;
import com.example.ragbilibili.vectorstore.dashvector.DashVectorStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ChatServiceImpl.buildMessageHistory() 的单元测试。
 *
 * <p>由于 buildMessageHistory() 是私有方法（private），无法直接调用。
 * 这里使用 Java 反射（Reflection）机制绕过访问限制，直接测试该私有方法的逻辑。
 *
 * <p>反射调用步骤：
 *   1. 通过 Class.getDeclaredMethod() 获取私有方法对象
 *   2. 调用 setAccessible(true) 解除访问限制
 *   3. 通过 Method.invoke(实例, 参数...) 执行方法并获取返回值
 *
 * <p>测试覆盖场景：
 *   - 空消息列表
 *   - 当前用户消息被正确排除（excludeId 过滤）
 *   - 消息角色正确映射为 Spring AI 的 UserMessage / AssistantMessage
 *   - 滑动窗口截取最近 MAX_HISTORY(10) 条
 *   - 消息按 createTime 升序排列
 */
class ChatServiceImplTest {

    /** 被测对象，直接 new 即可，不需要 Spring 容器（无需 @SpringBootTest） */
    private ChatServiceImpl chatService;

    /**
     * 通过反射持有 buildMessageHistory 方法引用，在所有测试中复用。
     * 声明为字段是为了避免每个测试方法重复获取。
     */
    private Method buildMessageHistory;
    private Method retrieveRelevantDocuments;
    private Method buildContext;
    private Method buildSystemPrompt;

    /**
     * 每个测试方法执行前初始化：
     * 1. 创建 ChatServiceImpl 实例
     * 2. 获取私有方法 buildMessageHistory 的反射句柄并解除访问限制
     */
    @BeforeEach
    void setUp() throws Exception {
        chatService = new ChatServiceImpl();
        // getDeclaredMethod 可获取私有方法，参数为方法名 + 参数类型列表
        buildMessageHistory = ChatServiceImpl.class.getDeclaredMethod(
                "buildMessageHistory", List.class, Long.class);
        // setAccessible(true) 允许在类外部调用私有方法
        buildMessageHistory.setAccessible(true);
        retrieveRelevantDocuments = ChatServiceImpl.class.getDeclaredMethod(
                "retrieveRelevantDocuments", Session.class, String.class, Long.class);
        retrieveRelevantDocuments.setAccessible(true);
        buildContext = ChatServiceImpl.class.getDeclaredMethod("buildContext", List.class);
        buildContext.setAccessible(true);
        buildSystemPrompt = ChatServiceImpl.class.getDeclaredMethod("buildSystemPrompt", String.class);
        buildSystemPrompt.setAccessible(true);
    }

    /**
     * 通过反射调用 buildMessageHistory 的便捷封装，避免每个测试都写 try-catch 和强转。
     *
     * @param messages  传入的消息列表
     * @param excludeId 需要排除的消息 ID（当前用户刚发送的消息）
     * @return Spring AI Message 列表
     */
    @SuppressWarnings("unchecked")
    private List<org.springframework.ai.chat.messages.Message> invoke(
            List<Message> messages, Long excludeId) throws Exception {
        return (List<org.springframework.ai.chat.messages.Message>)
                buildMessageHistory.invoke(chatService, messages, excludeId);
    }

    @SuppressWarnings("unchecked")
    private List<Document> invokeRetrieveRelevantDocuments(Session session, String query, Long userId) throws Exception {
        return (List<Document>) retrieveRelevantDocuments.invoke(chatService, session, query, userId);
    }

    /**
     * 快速构造测试用 Message 实体的工厂方法，减少测试代码冗余。
     */
    private Message msg(Long id, String role, String content, LocalDateTime time) {
        Message m = new Message();
        m.setId(id);
        m.setRole(role);
        m.setContent(content);
        m.setCreateTime(time);
        return m;
    }

    // =========================================================================
    // 测试用例
    // =========================================================================

    /**
     * 场景：传入空消息列表时，应返回空列表，不抛异常。
     */
    @Test
    void buildMessageHistory_emptyInput_returnsEmptyList() throws Exception {
        List<org.springframework.ai.chat.messages.Message> result = invoke(List.of(), 99L);
        assertThat(result).isEmpty();
    }

    /**
     * 场景：excludeId 指向的消息（当前用户刚发送的消息）应从历史中排除，
     * 避免将尚未得到回答的问题混入上下文历史。
     */
    @Test
    void buildMessageHistory_excludesCurrentUserMessage_byId() throws Exception {
        LocalDateTime now = LocalDateTime.now();
        List<Message> messages = List.of(
                msg(1L, MessageRole.USER.getCode(), "历史问题", now.minusSeconds(10)),
                msg(2L, MessageRole.ASSISTANT.getCode(), "历史回答", now.minusSeconds(5)),
                msg(3L, MessageRole.USER.getCode(), "当前问题", now)  // 应被排除
        );

        List<org.springframework.ai.chat.messages.Message> result = invoke(messages, 3L);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).getText()).isEqualTo("历史问题");
        assertThat(result.get(1).getText()).isEqualTo("历史回答");
    }

    /**
     * 场景：消息角色应正确映射为 Spring AI 的消息类型：
     * - USER   → org.springframework.ai.chat.messages.UserMessage
     * - ASSISTANT → org.springframework.ai.chat.messages.AssistantMessage
     * 类型正确是 LLM 能区分对话轮次的前提。
     */
    @Test
    void buildMessageHistory_mapsRoles_toCorrectSpringAiMessageTypes() throws Exception {
        LocalDateTime now = LocalDateTime.now();
        List<Message> messages = List.of(
                msg(1L, MessageRole.USER.getCode(), "用户说", now.minusSeconds(2)),
                msg(2L, MessageRole.ASSISTANT.getCode(), "助手说", now.minusSeconds(1))
        );

        List<org.springframework.ai.chat.messages.Message> result = invoke(messages, 99L);

        assertThat(result).hasSize(2);
        assertThat(result.get(0)).isInstanceOf(UserMessage.class);
        assertThat(result.get(0).getText()).isEqualTo("用户说");
        assertThat(result.get(1)).isInstanceOf(AssistantMessage.class);
        assertThat(result.get(1).getText()).isEqualTo("助手说");
    }

    /**
     * 场景：当历史消息超过 MAX_HISTORY(10) 条时，应只保留最近的 10 条，
     * 即滑动窗口策略——丢弃最早的消息，防止 prompt 过长超出 LLM token 限制。
     */
    @Test
    void buildMessageHistory_slidingWindow_keepsLatest10Messages() throws Exception {
        LocalDateTime base = LocalDateTime.now().minusSeconds(20);
        List<Message> messages = new ArrayList<>();
        // 构造 15 条消息，createTime 依次递增
        for (int i = 1; i <= 15; i++) {
            messages.add(msg((long) i, MessageRole.USER.getCode(),
                    "消息" + i, base.plusSeconds(i)));
        }

        List<org.springframework.ai.chat.messages.Message> result = invoke(messages, 99L);

        // 只保留最近 10 条（第 6-15 条）
        assertThat(result).hasSize(10);
        assertThat(result.get(0).getText()).isEqualTo("消息6");
        assertThat(result.get(9).getText()).isEqualTo("消息15");
    }

    /**
     * 场景：无论调用方传入的 List 顺序如何，返回结果都应按 createTime 升序排列，
     * 确保 LLM 收到的对话历史时序正确。
     */
    @Test
    void buildMessageHistory_sortsMessages_byCreateTimeAscending() throws Exception {
        LocalDateTime now = LocalDateTime.now();
        // 故意乱序传入
        List<Message> messages = List.of(
                msg(3L, MessageRole.ASSISTANT.getCode(), "第三条", now),
                msg(1L, MessageRole.USER.getCode(), "第一条", now.minusSeconds(2)),
                msg(2L, MessageRole.USER.getCode(), "第二条", now.minusSeconds(1))
        );

        List<org.springframework.ai.chat.messages.Message> result = invoke(messages, 99L);

        assertThat(result).hasSize(3);
        assertThat(result.get(0).getText()).isEqualTo("第一条");
        assertThat(result.get(1).getText()).isEqualTo("第二条");
        assertThat(result.get(2).getText()).isEqualTo("第三条");
    }

    @Test
    void retrieveRelevantDocuments_usesConfiguredTopKAndSimilarityThreshold() throws Exception {
        DashVectorStore dashVectorStore = mock(DashVectorStore.class);
        VideoMapper videoMapper = mock(VideoMapper.class);
        ChatRetrievalProperties properties = new ChatRetrievalProperties();
        properties.setTopK(8);
        properties.setSimilarityThreshold(0.62d);
        ReflectionTestUtils.setField(chatService, "dashVectorStore", dashVectorStore);
        ReflectionTestUtils.setField(chatService, "videoMapper", videoMapper);
        ReflectionTestUtils.setField(chatService, "chatRetrievalProperties", properties);
        when(dashVectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        Session session = new Session();
        session.setSessionType(SessionType.ALL_VIDEOS.getCode());

        invokeRetrieveRelevantDocuments(session, "如何理解这段内容？", 10L);

        org.mockito.ArgumentCaptor<SearchRequest> captor =
                org.mockito.ArgumentCaptor.forClass(SearchRequest.class);
        verify(dashVectorStore).similaritySearch(captor.capture());
        SearchRequest request = captor.getValue();
        assertThat(request.getTopK()).isEqualTo(8);
        assertThat(request.getSimilarityThreshold()).isEqualTo(0.62d);
        assertThat(request.getFilterExpression()).isNotNull();
    }

    @Test
    void retrieveRelevantDocuments_singleVideoAddsVideoFilter() throws Exception {
        DashVectorStore dashVectorStore = mock(DashVectorStore.class);
        VideoMapper videoMapper = mock(VideoMapper.class);
        ReflectionTestUtils.setField(chatService, "dashVectorStore", dashVectorStore);
        ReflectionTestUtils.setField(chatService, "videoMapper", videoMapper);
        ChatRetrievalProperties properties = new ChatRetrievalProperties();
        properties.setSimilarityThreshold(0.0d);
        ReflectionTestUtils.setField(chatService, "chatRetrievalProperties", properties);
        when(dashVectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        Session session = new Session();
        session.setSessionType(SessionType.SINGLE_VIDEO.getCode());
        session.setVideoId(20L);
        Video video = new Video();
        video.setBvid("BV1abc");
        when(videoMapper.selectById(20L)).thenReturn(video);

        invokeRetrieveRelevantDocuments(session, "视频里怎么说？", 10L);

        org.mockito.ArgumentCaptor<SearchRequest> captor =
                org.mockito.ArgumentCaptor.forClass(SearchRequest.class);
        verify(dashVectorStore).similaritySearch(captor.capture());
        assertThat(captor.getValue().getFilterExpression().toString())
                .contains("userId")
                .contains("bvid");
    }

    @Test
    void retrieveRelevantDocuments_singleVideoRetriesWithoutThresholdWhenNoMatch() throws Exception {
        DashVectorStore dashVectorStore = mock(DashVectorStore.class);
        VideoMapper videoMapper = mock(VideoMapper.class);
        ChatRetrievalProperties properties = new ChatRetrievalProperties();
        properties.setTopK(5);
        properties.setSimilarityThreshold(0.5d);
        ReflectionTestUtils.setField(chatService, "dashVectorStore", dashVectorStore);
        ReflectionTestUtils.setField(chatService, "videoMapper", videoMapper);
        ReflectionTestUtils.setField(chatService, "chatRetrievalProperties", properties);

        Document document = Document.builder()
                .text("视频主要讨论人民群众为什么不完全信任人民法院。")
                .metadata(new HashMap<>())
                .build();
        when(dashVectorStore.similaritySearch(any(SearchRequest.class)))
                .thenReturn(List.of())
                .thenReturn(List.of(document));

        Session session = new Session();
        session.setSessionType(SessionType.SINGLE_VIDEO.getCode());
        session.setVideoId(20L);
        Video video = new Video();
        video.setBvid("BV1SfMu6AEif");
        when(videoMapper.selectById(20L)).thenReturn(video);

        List<Document> result = invokeRetrieveRelevantDocuments(session, "这个视频讲了什么", 10L);

        assertThat(result).containsExactly(document);
        org.mockito.ArgumentCaptor<SearchRequest> captor =
                org.mockito.ArgumentCaptor.forClass(SearchRequest.class);
        verify(dashVectorStore, times(2)).similaritySearch(captor.capture());
        assertThat(captor.getAllValues().get(0).getSimilarityThreshold()).isEqualTo(0.5d);
        assertThat(captor.getAllValues().get(1).getSimilarityThreshold()).isEqualTo(0.0d);
        assertThat(captor.getAllValues().get(1).getFilterExpression().toString())
                .contains("userId")
                .contains("bvid");
    }

    @Test
    void buildContextIncludesRetrievedScoreAndChunkMetadata() throws Exception {
        Document document = Document.builder()
                .text("这里是召回字幕")
                .metadata(new HashMap<>())
                .metadata("score", 0.7832d)
                .metadata("bvid", "BV1abc")
                .metadata("chunkIndex", 3)
                .build();

        String context = (String) buildContext.invoke(chatService, List.of(document));

        assertThat(context)
                .contains("召回的相关视频字幕片段")
                .contains("相似度 0.783")
                .contains("BV号 BV1abc")
                .contains("chunk 3")
                .contains("这里是召回字幕");
    }

    @Test
    void buildSystemPromptRequiresGroundingInRetrievedSubtitles() throws Exception {
        String prompt = (String) buildSystemPrompt.invoke(chatService, "片段内容");

        assertThat(prompt)
                .contains("优先且主要依据下方召回的字幕片段回答")
                .contains("召回的字幕片段中没有足够信息")
                .contains("不得让历史内容覆盖当前召回字幕的证据边界")
                .contains("片段内容");
    }
}
