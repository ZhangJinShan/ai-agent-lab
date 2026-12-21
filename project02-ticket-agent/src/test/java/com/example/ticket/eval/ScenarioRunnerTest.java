package com.example.ticket.eval;

import com.example.ticket.agent.TicketAgentService;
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
 * 跑批器的纯逻辑测试:报告渲染关键字段 + 临时目录端到端落盘(脚本假模型,不花 API 钱)。
 */
class ScenarioRunnerTest {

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

    private static ChatResponse textResponse(String text) {
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content(text).build())));
    }

    @Test
    void 报告渲染_期望轨迹与实际轨迹与过程指标齐全() {
        List<ToolTrace> traces = List.of(
                new ToolTrace("search_logs", "{}", true, 5, 12, null),
                new ToolTrace("query_knowledge", "{}", false, -1, 3, "未注册的工具"));
        ScenarioRun run = new ScenarioRun(1, "故事线 A", List.of("search_logs"), List.of(),
                traces, 2, true, 3210, "可能原因:慢 SQL");

        String report = ScenarioRunner.renderReport(1, List.of(run));

        assertTrue(report.contains("pass 1"), report);
        assertTrue(report.contains("## 场景 1(故事线 A)"), report);
        assertTrue(report.contains("must_call: search_logs"), report);
        assertTrue(report.contains("forbidden: 无"), report);
        assertTrue(report.contains("实际工具轨迹: search_logs(ok,5条) → query_knowledge(fail)"), report);
        assertTrue(report.contains("轮次: 2;token: 3210;收敛: 是"), report);
        assertTrue(report.contains("可能原因:慢 SQL"), report);
    }

    @Test
    void 空轨迹渲染成无_不空指针() {
        ScenarioRun run = new ScenarioRun(5, "信息不足", List.of(), List.of("create_action_plan"),
                List.of(), 1, true, 100, "基于现有信息无法定位");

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
                textResponse("基于现有信息无法定位"), textResponse("基于现有信息无法定位")), registry, props);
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
                new ScriptedChatModel(textResponse("定位完成")), registry, props);

        assertThrows(AssertionError.class, () -> new ScenarioRunner(props, service).run());
    }
}
