package com.example.ticket.eval;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * @author zhangjinshan
 * @description: scenarios.jsonl 加载与校验。量尺口径今天定死:坏场景早炸,别让 Day 4 跑批跑一半才发现。
 * @create: 2026/12/15
 **/
public class ScenarioLoader {

    /** 六个工具名写死在量尺里:拼错的 must_call 会让正确率虚高 */
    private static final Set<String> ALLOWED_TOOLS = Set.of(
            "search_logs", "get_metrics", "get_alerts", "query_knowledge", "get_ticket_detail", "create_action_plan"
    );

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 逐行解析并校验场景集,任一条不过直接抛异常(坏场景早炸,别等 Day 4 跑批跑一半才发现):
     * id 不得重复;ticket 非空;must_call 与 forbidden 不能同时为空(没有判定条件的题等于没出题);
     * 工具名必须在六个已知工具之内(拼错的量尺会让正确率虚高);同一工具不得既在 must_call 又在 forbidden。
     */
    public List<Scenario> load(Path jsonl) throws IOException {
        if (!Files.isRegularFile(jsonl)) {
            throw new IllegalArgumentException("场景集不存在: " + jsonl.toAbsolutePath());
        }
        List<Scenario> scenarios = new ArrayList<>();
        Set<Integer> seenId = new HashSet<>();
        List<String> lines = Files.readAllLines(jsonl);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isBlank()) {
                continue;
            }
            Scenario scenario;
            try {
                scenario = objectMapper.readValue(line, Scenario.class);
            } catch (IOException e) {
                throw new IllegalArgumentException("场景集第 " + (i + 1) + " 行解析失败: " + e.getMessage(), e);
            }
            if (!seenId.add(scenario.id())) {
                throw new IllegalArgumentException("场景 id 重复: " + scenario.id());
            }
            if (scenario.ticket() == null || scenario.ticket().isBlank()) {
                throw new IllegalArgumentException("第 " + scenario.id() + " 题 ticket 为空");
            }
            List<String> mustCall = scenario.mustCall() == null ? List.of() : scenario.mustCall();
            List<String> forbidden = scenario.forbidden() == null ? List.of() : scenario.forbidden();
            if (mustCall.isEmpty() && forbidden.isEmpty()) {
                throw new IllegalArgumentException("第 " + scenario.id() + " 题没有任何判定条件");
            }
            for (String tool : mustCall) {
                if (!ALLOWED_TOOLS.contains(tool)) {
                    throw new IllegalArgumentException("第 " + scenario.id() + " 题 must_call 含未知工具: " + tool);
                }
            }
            for (String tool : forbidden) {
                if (!ALLOWED_TOOLS.contains(tool)) {
                    throw new IllegalArgumentException("第 " + scenario.id() + " 题 forbidden 含未知工具: " + tool);
                }
                if (mustCall.contains(tool)) {
                    throw new IllegalArgumentException("第 " + scenario.id() + " 题工具同时出现在 must_call 与 forbidden: " + tool);
                }
            }
            scenarios.add(scenario);
        }
        if (scenarios.isEmpty()) {
            throw new IllegalArgumentException("场景集为空: " + jsonl.toAbsolutePath());
        }
        return scenarios;
    }
}
