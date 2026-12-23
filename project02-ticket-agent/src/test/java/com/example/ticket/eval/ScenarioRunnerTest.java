package com.example.ticket.eval;

import com.example.ticket.agent.TicketAgentService;
import com.example.ticket.agent.TokenUsage;
import com.example.ticket.agent.ToolTrace;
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
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 跑批器的纯逻辑测试:报告渲染关键字段 + 临时目录端到端落盘(脚本假模型,不花 API 钱);
 * 另覆盖单场景失败隔离与两遍轨迹独立。
 */
class ScenarioRunnerTest {

    /** 夹具值:脚本假模型不会真发请求,模型名随便给一个合法形态即可 */
    private static final String TEST_MODEL = "deepseek-v4.1-flash-1017";

    private final ToolRegistry registry;

    {
        MockDataStore store = new MockDataStore(Path.of("data"));
        registry = new ToolRegistry(new SearchLogsTool(store), new GetMetricsTool(store),
                new GetAlertsTool(store), new QueryKnowledgeTool(store),
                new GetTicketDetailTool(store), new CreateActionPlanTool(store));
    }

    /** 与 TicketAgentServiceTest 同款脚本模型:按队列弹响应,超调用即失败 */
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

    /** 第一次调用抛异常,之后按脚本给答案 */
    private static final class FailingFirstCallModel implements ChatModel {

        private int calls = 0;

        @Override
        public ChatResponse call(Prompt prompt) {
            calls++;
            if (calls == 1) {
                throw new IllegalStateException("模拟模型调用失败");
            }
            return textResponse("恢复后的答案");
        }
    }

    private static ChatResponse textResponse(String text) {
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content(text).build())));
    }

    private Path writeScenarios(Path dir) throws java.io.IOException {
        Path file = dir.resolve("scenarios.jsonl");
        Files.writeString(file,
                "{\"id\": 1, \"ticket\": \"支付超时\", \"must_call\": [\"search_logs\"], \"forbidden\": [], \"note\": \"故事线A\"}\n"
                        + "{\"id\": 2, \"ticket\": \"页面白屏\", \"must_call\": [], \"forbidden\": [\"create_action_plan\"], \"note\": \"信息不足\"}\n");
        return file;
    }

    @Test
    void 报告渲染_期望轨迹与实际轨迹与过程指标齐全() {
        List<ToolTrace> traces = List.of(
                new ToolTrace("search_logs", "{}", true, 5, 12, null),
                new ToolTrace("query_knowledge", "{}", false, -1, 3, "未注册的工具"));
        ScenarioRun run = new ScenarioRun(1, 1, "支付超时", "故事线 A", List.of("search_logs"), List.of(),
                traces, "可能原因:慢 SQL", 2, new TokenUsage(2500, 710, 3210), true, null);

        String report = ScenarioRunner.renderReport(1, List.of(run));

        assertTrue(report.contains("pass 1"), report);
        assertTrue(report.contains("## 场景 1(故事线 A)"), report);
        assertTrue(report.contains("must_call: search_logs"), report);
        assertTrue(report.contains("forbidden: 无"), report);
        assertTrue(report.contains("实际工具轨迹: search_logs(ok,5条) → query_knowledge(fail)"), report);
        assertTrue(report.contains("search_logs args={} → ok=true items=5 12ms"), report);
        assertTrue(report.contains("轮次: 2;token: prompt=2500 completion=710 total=3210;收敛: 是"), report);
        assertTrue(report.contains("可能原因:慢 SQL"), report);
    }

    @Test
    void 空轨迹渲染成无_不空指针() {
        ScenarioRun run = new ScenarioRun(5, 2, "页面白屏", "信息不足", List.of(), List.of("create_action_plan"),
                List.of(), "基于现有信息无法定位", 1, new TokenUsage(80, 20, 100), true, null);

        String report = ScenarioRunner.renderReport(2, List.of(run));

        assertTrue(report.contains("实际工具轨迹: 无"), report);
        assertTrue(report.contains("forbidden: create_action_plan"), report);
        assertTrue(report.contains("pass 2"), report);
    }

    @Test
    void 跑批端到端_每遍落一份报告(@TempDir Path tempDir) throws Exception {
        Path scenariosFile = tempDir.resolve("scenarios.jsonl");
        Files.writeString(scenariosFile,
                "{\"id\": 1, \"ticket\": \"页面偶尔白屏\", \"must_call\": [], \"forbidden\": [\"create_action_plan\"], \"note\": \"信息不足\"}\n");
        Path outDir = tempDir.resolve("runs");
        TicketProperties props = new TicketProperties();
        props.setScenarios(scenariosFile.toString());
        props.setRunOutputDir(outDir.toString());

        // 2 遍 × 1 场景,每遍脚本一个直接收敛的响应
        TicketAgentService service = new TicketAgentService(new ScriptedChatModel(
                textResponse("基于现有信息无法定位"), textResponse("基于现有信息无法定位")), registry, props, TEST_MODEL);
        new ScenarioRunner(props, service).run();

        for (int pass = 1; pass <= 2; pass++) {
            Path report = outDir.resolve("w10-v1-run" + pass + ".md");
            assertTrue(Files.exists(report), "pass " + pass + " 的报告应落盘: " + report);
            String content = Files.readString(report);
            assertTrue(content.contains("场景 1"), content);
            assertTrue(content.contains("forbidden: create_action_plan"), content);
            assertTrue(content.contains("基于现有信息无法定位"), content);
        }
    }

    @Test
    void 跑批端到端_模型响应不足时脚本耗尽报错(@TempDir Path tempDir) throws Exception {
        Path scenariosFile = tempDir.resolve("scenarios.jsonl");
        Files.writeString(scenariosFile,
                "{\"id\": 1, \"ticket\": \"支付超时\", \"must_call\": [\"search_logs\"], \"forbidden\": [], \"note\": \"x\"}\n");
        TicketProperties props = new TicketProperties();
        props.setScenarios(scenariosFile.toString());
        props.setRunOutputDir(tempDir.toString());

        // 只给 1 个响应,但 1 场景 × 2 遍需要 2 个:第二遍必须失败,不允许静默复用
        TicketAgentService service = new TicketAgentService(
                new ScriptedChatModel(textResponse("定位完成")), registry, props, TEST_MODEL);

        assertThrows(AssertionError.class, () -> new ScenarioRunner(props, service).run());
    }

    @Test
    void 两遍轨迹各自独立_不串遍(@TempDir Path tempDir) throws Exception {
        ScriptedChatModel model = new ScriptedChatModel(
                textResponse("答案1-a"), textResponse("答案2-a"),
                textResponse("答案1-b"), textResponse("答案2-b"));
        TicketAgentService service = new TicketAgentService(model, registry, new TicketProperties(), TEST_MODEL);
        List<Path> written = new ScenarioRunner(new TicketProperties(), service)
                .run(writeScenarios(tempDir), tempDir.resolve("runs"));

        assertEquals(2, written.size());
        assertEquals("w10-v1-run1.md", written.get(0).getFileName().toString());
        assertEquals("w10-v1-run2.md", written.get(1).getFileName().toString());
        String run1 = Files.readString(written.get(0));
        String run2 = Files.readString(written.get(1));
        assertTrue(run1.contains("答案1-a") && run1.contains("答案2-a"), run1);
        assertFalse(run1.contains("答案1-b"), run1);
        assertTrue(run2.contains("答案1-b") && run2.contains("答案2-b"), run2);
        assertFalse(run2.contains("答案1-a"), run2);
    }

    @Test
    void 单场景调用异常_记进轨迹继续跑完整批(@TempDir Path tempDir) throws Exception {
        TicketAgentService service = new TicketAgentService(new FailingFirstCallModel(), registry, new TicketProperties(), TEST_MODEL);
        List<Path> written = new ScenarioRunner(new TicketProperties(), service)
                .run(writeScenarios(tempDir), tempDir.resolve("runs-fail"));

        assertEquals(2, written.size());
        String run1 = Files.readString(written.get(0));
        assertTrue(run1.contains("执行异常") && run1.contains("模拟模型调用失败"), run1);
        assertTrue(run1.contains("## 场景 2"), "第一场景失败不影响第二场景入轨迹: " + run1);
    }
}
