package com.example.ticket.tool;

import com.example.ticket.mock.ActionPlan;
import com.example.ticket.mock.MockDataStore;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 操作单工具的安全边界测试:只追加写、状态固定待确认、文案声明未执行、空步骤拒绝。
 * 拷贝真实 data/ 到 @TempDir 再写,不许污染仓库数据。
 */
class CreateActionPlanToolTest {

    @TempDir
    Path tempDir;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private MockDataStore store;

    private CreateActionPlanTool tool;

    @BeforeEach
    void setUp() throws IOException {
        copyData();
        store = new MockDataStore(tempDir);
        tool = new CreateActionPlanTool(store);
    }

    private void copyData() throws IOException {
        Path source = Path.of("data");
        try (Stream<Path> files = Files.walk(source)) {
            for (Path src : files.sorted().toList()) {
                Path dest = tempDir.resolve(source.relativize(src).toString());
                if (Files.isDirectory(src)) {
                    Files.createDirectories(dest);
                } else {
                    Files.copy(src, dest);
                }
            }
        }
    }

    private List<ActionPlan> readPlansOnDisk() throws IOException {
        return objectMapper.readValue(tempDir.resolve("action-plans.json").toFile(),
                new TypeReference<List<ActionPlan>>() {});
    }

    @Test
    void 建单落库_状态固定待确认且文案声明未执行() throws IOException {
        ToolResult result = tool.createActionPlan("重启 payment-service",
                List.of("确认无在途交易", "重启 payment-service", "观察 p95 五分钟"));

        assertTrue(result.ok(), result.summary());
        assertTrue(result.summary().contains("AP-001"), result.summary());
        assertTrue(result.summary().contains("等待人工确认"), result.summary());
        assertTrue(result.summary().contains("未执行任何操作"), "文案必须防模型宣称已执行:" + result.summary());

        ActionPlan plan = store.readActionPlans().get(0);
        assertEquals("AP-001", plan.id());
        assertEquals("PENDING_CONFIRM", plan.status(), "状态固定待确认,不许出现其他取值");
        assertEquals(List.of("确认无在途交易", "重启 payment-service", "观察 p95 五分钟"), plan.steps());
        assertEquals("2026-12-14T15:00:00", plan.createdAt(), "锚定 MOCK_NOW,与 mock 世界时间一致");

        List<ActionPlan> onDisk = readPlansOnDisk();
        assertEquals(1, onDisk.size(), "落盘必须与内存同步");
        assertEquals("PENDING_CONFIRM", onDisk.get(0).status());
    }

    @Test
    void 重复调用产生两条独立记录_落盘可重读() {
        tool.createActionPlan("重启 payment-service", List.of("重启", "观察"));
        tool.createActionPlan("调大连接池", List.of("改配置 maxTotal", "重启生效"));

        assertEquals(2, store.actionPlanCount());
        assertEquals("AP-002", store.readActionPlans().get(1).id(), "两条独立记录,id 递增");

        MockDataStore reloaded = new MockDataStore(tempDir);
        assertEquals(2, reloaded.actionPlanCount(), "重新加载后落盘内容完整可读");
        assertEquals("调大连接池", reloaded.readActionPlans().get(1).summary());
    }

    @Test
    void 空步骤拒绝且不落库() throws IOException {
        ToolResult empty = tool.createActionPlan("没有步骤", List.of());
        ToolResult nullSteps = tool.createActionPlan("没传步骤", null);

        assertFalse(empty.ok());
        assertTrue(empty.error().contains("步骤为空"), empty.error());
        assertFalse(nullSteps.ok());
        assertEquals(0, store.actionPlanCount(), "拒绝的调用不许产生记录");
        assertEquals(0, readPlansOnDisk().size(), "磁盘文件保持原样");
    }
}
