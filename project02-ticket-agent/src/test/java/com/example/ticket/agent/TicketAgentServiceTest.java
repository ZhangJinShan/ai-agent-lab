package com.example.ticket.agent;

import com.example.ticket.config.TicketProperties;
import com.example.ticket.mock.MockDataStore;
import com.example.ticket.tool.CreateActionPlanTool;
import com.example.ticket.tool.GetAlertsTool;
import com.example.ticket.tool.GetMetricsTool;
import com.example.ticket.tool.GetTicketDetailTool;
import com.example.ticket.tool.QueryKnowledgeTool;
import com.example.ticket.tool.SearchLogsTool;
import com.example.ticket.tool.ToolRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 编排循环的纯逻辑测试:脚本化假模型按队列返回响应,工具执行走真实 ToolRegistry。
 * 不调 API、不起 Spring 上下文。
 */
class TicketAgentServiceTest {

    /** 夹具值:脚本假模型不会真发请求,模型名随便给一个合法形态即可 */
    private static final String TEST_MODEL = "deepseek-v4.1-flash-1017";

    private final ToolRegistry registry;

    {
        MockDataStore store = new MockDataStore(Path.of("data"));
        registry = new ToolRegistry(new SearchLogsTool(store), new GetMetricsTool(store),
                new GetAlertsTool(store), new QueryKnowledgeTool(store),
                new GetTicketDetailTool(store), new CreateActionPlanTool(store));
    }

    /** 脚本化假模型:按队列依次弹出响应,调用次数超过脚本即失败 */
    private static final class ScriptedChatModel implements ChatModel {

        private final Deque<ChatResponse> script = new ArrayDeque<>();

        ScriptedChatModel(ChatResponse... responses) {
            for (ChatResponse response : responses) {
                script.add(response);
            }
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            if (script.isEmpty()) {
                throw new AssertionError("脚本耗尽:模型被调用次数超过预期");
            }
            return script.pop();
        }
    }

    private static ChatResponse toolCallResponse(String callId, String tool, String argsJson) {
        AssistantMessage message = AssistantMessage.builder()
                .toolCalls(List.of(new AssistantMessage.ToolCall(callId, "function", tool, argsJson)))
                .build();
        return new ChatResponse(List.of(new Generation(message)));
    }

    private static ChatResponse textResponse(String text) {
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content(text).build())));
    }

    /** 带 usage 的响应:验证逐轮 token 累加 */
    private static ChatResponse responseWithUsage(AssistantMessage message, int prompt, int completion) {
        ChatResponseMetadata metadata = ChatResponseMetadata.builder()
                .usage(new DefaultUsage(prompt, completion)).build();
        return new ChatResponse(List.of(new Generation(message)), metadata);
    }

    @Test
    void 一轮直接给答案_无工具调用() {
        TicketAgentService service = new TicketAgentService(
                new ScriptedChatModel(textResponse("基于现有信息无法定位")), registry, new TicketProperties(), TEST_MODEL);

        AgentAnswer answer = service.handle("页面偶尔白屏,没细节也没说哪个页面");

        assertEquals("基于现有信息无法定位", answer.answer());
        assertTrue(answer.traces().isEmpty());
        assertEquals(1, answer.llmRounds());
        assertTrue(answer.converged());
    }

    @Test
    void 调一次工具再给答案_轨迹完整() {
        TicketAgentService service = new TicketAgentService(new ScriptedChatModel(
                toolCallResponse("c1", "search_logs",
                        "{\"service\":\"payment-service\",\"keyword\":\"slow query\",\"timeRange\":\"24h\"}"),
                textResponse("定位完成:慢 SQL 未走索引")), registry, new TicketProperties(), TEST_MODEL);

        AgentAnswer answer = service.handle("支付接口大量超时");

        assertEquals("定位完成:慢 SQL 未走索引", answer.answer());
        assertEquals(1, answer.traces().size());
        ToolTrace trace = answer.traces().get(0);
        assertEquals("search_logs", trace.tool());
        assertTrue(trace.ok());
        assertEquals(5, trace.itemCount(), "真实 mock 数据 slow query 24h = 5 条");
        assertTrue(trace.elapsedMs() >= 0);
        assertTrue(trace.argsSummary().contains("payment-service"));
        assertEquals(2, answer.llmRounds());
        assertTrue(answer.converged());
    }

    @Test
    void token逐轮累加_无usage记零() {
        AssistantMessage first = AssistantMessage.builder()
                .toolCalls(List.of(new AssistantMessage.ToolCall("c1", "function", "get_alerts", "{}")))
                .build();
        TicketAgentService withUsage = new TicketAgentService(new ScriptedChatModel(
                responseWithUsage(first, 100, 20),
                responseWithUsage(AssistantMessage.builder().content("最终答案").build(), 50, 10)),
                registry, new TicketProperties(), TEST_MODEL);
        AgentAnswer answer = withUsage.handle("支付超时");
        assertEquals(150, answer.tokenUsage().promptTokens());
        assertEquals(30, answer.tokenUsage().completionTokens());
        assertEquals(180, answer.tokenUsage().totalTokens());

        // 未带 usage 的响应记 0,不抛 NPE
        TicketAgentService noUsage = new TicketAgentService(
                new ScriptedChatModel(textResponse("基于现有信息无法定位")), registry, new TicketProperties(), TEST_MODEL);
        assertEquals(0, noUsage.handle("页面白屏").tokenUsage().totalTokens());
    }

    @Test
    void 轮次打满_产出未收敛与线索清单() {
        TicketProperties props = new TicketProperties();
        props.setMaxRounds(2);
        TicketAgentService service = new TicketAgentService(new ScriptedChatModel(
                toolCallResponse("c1", "search_logs",
                        "{\"service\":\"redis\",\"keyword\":\"timeout\",\"timeRange\":\"1h\"}"),
                toolCallResponse("c2", "get_alerts", "{}")), registry, props, TEST_MODEL);

        AgentAnswer answer = service.handle("redis 告警刷屏");

        assertFalse(answer.converged());
        assertEquals(2, answer.llmRounds());
        assertEquals(1, answer.traces().size(), "打满那轮不再执行工具");
        assertTrue(answer.answer().contains("排查未收敛"), answer.answer());
        assertTrue(answer.answer().contains("search_logs"), "线索清单要列已执行的工具:" + answer.answer());
    }

    @Test
    void 工具名未注册_错误喂回模型换路径() {
        TicketAgentService service = new TicketAgentService(new ScriptedChatModel(
                toolCallResponse("c1", "no_such_tool", "{}"),
                textResponse("排查工具不可用,基于现有信息无法定位")), registry, new TicketProperties(), TEST_MODEL);

        AgentAnswer answer = service.handle("支付超时");

        assertEquals(1, answer.traces().size());
        ToolTrace trace = answer.traces().get(0);
        assertFalse(trace.ok());
        assertNotNull(trace.error());
        assertTrue(trace.error().contains("未注册的工具"), trace.error());
        assertEquals(-1, trace.itemCount(), "错误文本不是 ToolResult,解析不出条目数");
        assertEquals(2, answer.llmRounds(), "错误作为工具响应喂回,循环继续而不是崩");
        assertTrue(answer.converged());
    }
}
