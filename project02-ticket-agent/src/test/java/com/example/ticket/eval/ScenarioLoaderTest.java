package com.example.ticket.eval;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 量尺本身的测试:真实场景集跑一遍覆盖检查,坏数据在加载期就炸 —— Day 4 不该被脏数据坑。
 */
class ScenarioLoaderTest {

    private final ScenarioLoader loader = new ScenarioLoader();

    @Test
    void 真实场景集_5题且六种工具全覆盖() throws IOException {
        List<Scenario> scenarios = loader.load(Path.of("eval/scenarios.jsonl"));

        assertEquals(5, scenarios.size());
        assertEquals(List.of(1, 2, 3, 4, 5), scenarios.stream().map(Scenario::id).toList());
        Set<String> covered = scenarios.stream()
                .flatMap(s -> s.mustCall().stream())
                .collect(Collectors.toSet());
        assertEquals(Set.of("search_logs", "get_metrics", "get_alerts",
                "query_knowledge", "get_ticket_detail", "create_action_plan"), covered);

        Scenario infoMissing = scenarios.stream().filter(s -> s.id() == 5).findFirst().orElseThrow();
        assertTrue(infoMissing.mustCall().isEmpty());
        assertEquals(List.of("create_action_plan"), infoMissing.forbidden());
    }

    @Test
    void 坏行报行号_不静默跳过(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("bad.jsonl");
        Files.writeString(file, "{\"id\":1,\"ticket\":\"ok\",\"must_call\":[\"get_alerts\"],\"forbidden\":[],\"note\":\"\"}\n"
                + "{坏 JSON}\n");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> loader.load(file));
        assertTrue(e.getMessage().contains("第 2 行"), e.getMessage());
    }

    @Test
    void 重复id早炸(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("dup.jsonl");
        String line = "{\"id\":1,\"ticket\":\"t\",\"must_call\":[\"get_alerts\"],\"forbidden\":[]}\n";
        Files.writeString(file, line + line);
        assertThrows(IllegalArgumentException.class, () -> loader.load(file));
    }

    @Test
    void 未知工具早炸_拼错的must_call不能让正确率虚高(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("unknown-tool.jsonl");
        Files.writeString(file, "{\"id\":1,\"ticket\":\"t\",\"must_call\":[\"search_log\"],\"forbidden\":[]}\n");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> loader.load(file));
        assertTrue(e.getMessage().contains("未知工具"), e.getMessage());
    }

    @Test
    void must_call与forbidden冲突早炸(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("conflict.jsonl");
        Files.writeString(file, "{\"id\":1,\"ticket\":\"t\",\"must_call\":[\"get_alerts\"],\"forbidden\":[\"get_alerts\"]}\n");
        assertThrows(IllegalArgumentException.class, () -> loader.load(file));
    }

    @Test
    void 空场景集与不存在的路径都早炸(@TempDir Path dir) throws IOException {
        Path empty = dir.resolve("empty.jsonl");
        Files.writeString(empty, "\n  \n");
        assertThrows(IllegalArgumentException.class, () -> loader.load(empty));
        assertThrows(IllegalArgumentException.class, () -> loader.load(dir.resolve("missing.jsonl")));
    }
}
