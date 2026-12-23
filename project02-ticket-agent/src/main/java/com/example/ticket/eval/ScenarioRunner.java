package com.example.ticket.eval;

import com.example.ticket.agent.AgentAnswer;
import com.example.ticket.agent.TicketAgentService;
import com.example.ticket.agent.TokenUsage;
import com.example.ticket.agent.ToolTrace;
import com.example.ticket.config.TicketProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * @author zhangjinshan
 * @description: Day 4.2 跑批器:加载场景集,逐场景调用编排服务,每遍落一份报告到 run-output-dir。
 * 报告含期望轨迹(must_call/forbidden)、实际工具轨迹(摘要 + 逐条明细)、轮次、token、收敛与最终回答,
 * 供肉眼复核;自动算分是 Day 4.3 ToolChoiceEvaluator 的事,这里只产原料。
 * 单场景失败记进轨迹继续跑,不让一条炸掉整批;开关 ticket.scenario-run.enabled 默认 false
 * (跑批会花真实 API 钱,不能随启动执行)。
 * @create: 2026/12/15
 **/
@Component
@ConditionalOnProperty(prefix = "ticket", name = "scenario-run.enabled", havingValue = "true")
public class ScenarioRunner implements CommandLineRunner {

    /** 每场景跑几遍取均值 —— 第 9 周纪律在项目二的延续,口径写死不配置 */
    public static final int PASSES = 2;

    /** v1 基线文件名前缀;Day 5 A/B 换描述另起前缀,不覆盖基线 */
    private static final String RUN_PREFIX = "w10-v1";

    private static final Logger log = LoggerFactory.getLogger(ScenarioRunner.class);

    private final TicketProperties properties;

    private final TicketAgentService agent;

    private final ScenarioLoader loader = new ScenarioLoader();

    public ScenarioRunner(TicketProperties properties, TicketAgentService agent) {
        this.properties = properties;
        this.agent = agent;
    }

    @Override
    public void run(String... args) throws IOException {
        run(Path.of(properties.getScenarios()), Path.of(properties.getRunOutputDir()));
    }

    /** 跑 2 遍,返回落盘的两个报告路径;目录不存在则建 */
    public List<Path> run(Path scenariosPath, Path runsDir) throws IOException {
        List<Scenario> scenarios = loader.load(scenariosPath);
        Files.createDirectories(runsDir);
        List<Path> written = new ArrayList<>();
        for (int pass = 1; pass <= PASSES; pass++) {
            List<ScenarioRun> runs = new ArrayList<>(scenarios.size());
            for (Scenario scenario : scenarios) {
                runs.add(runOne(scenario, pass));
            }
            Path report = runsDir.resolve(RUN_PREFIX + "-run" + pass + ".md");
            Files.writeString(report, renderReport(pass, runs), StandardCharsets.UTF_8);
            written.add(report);
            log.info("报告落盘: {}", report.toAbsolutePath());
        }
        return written;
    }

    /** 单场景执行:异常吞成一条 error 轨迹,保证整批跑完 */
    private ScenarioRun runOne(Scenario scenario, int pass) {
        try {
            AgentAnswer answer = agent.handle(scenario.ticket());
            log.info("pass={} 场景{}: 轨迹=[{}], 轮次={}, token={}, 收敛={}",
                    pass, scenario.id(), renderTraces(answer.traces()),
                    answer.llmRounds(), answer.tokenUsage().totalTokens(), answer.converged() ? "是" : "否");
            return new ScenarioRun(scenario.id(), pass, scenario.ticket(), scenario.note(),
                    nullSafe(scenario.mustCall()), nullSafe(scenario.forbidden()),
                    answer.traces(), answer.answer(), answer.llmRounds(),
                    answer.tokenUsage(), answer.converged(), null);
        } catch (RuntimeException e) {
            log.warn("场景执行失败,记入轨迹继续跑: id={} pass={}", scenario.id(), pass, e);
            return new ScenarioRun(scenario.id(), pass, scenario.ticket(), scenario.note(),
                    nullSafe(scenario.mustCall()), nullSafe(scenario.forbidden()),
                    List.of(), "", 0, TokenUsage.ZERO, false, e.toString());
        }
    }

    /** 报告渲染:每场景一节(期望轨迹/实际轨迹/过程指标/最终回答全文),供肉眼复核比对 */
    static String renderReport(int pass, List<ScenarioRun> runs) {
        StringBuilder sb = new StringBuilder();
        sb.append("# W10 工具选择正确率 v1 跑批(pass ").append(pass).append(")\n\n");
        sb.append("场景数 ").append(runs.size())
                .append(";量尺:必含工具全中且不含 forbidden 判 1,按集合比对不卡顺序\n\n");
        for (ScenarioRun run : runs) {
            sb.append("## 场景 ").append(run.scenarioId());
            if (run.note() != null && !run.note().isBlank()) {
                sb.append("(").append(run.note()).append(")");
            }
            sb.append("\n\n");
            sb.append("- 工单: ").append(run.ticket()).append('\n');
            sb.append("- must_call: ").append(run.mustCall().isEmpty() ? "无" : String.join(", ", run.mustCall())).append('\n');
            sb.append("- forbidden: ").append(run.forbidden().isEmpty() ? "无" : String.join(", ", run.forbidden())).append('\n');
            sb.append("- 实际工具轨迹: ").append(renderTraces(run.traces())).append('\n');
            if (run.traces() != null && !run.traces().isEmpty()) {
                for (ToolTrace trace : run.traces()) {
                    sb.append("  - ").append(trace.tool())
                            .append(" args=").append(trace.argsSummary())
                            .append(" → ok=").append(trace.ok())
                            .append(" items=").append(trace.itemCount())
                            .append(" ").append(trace.elapsedMs()).append("ms");
                    if (trace.error() != null) {
                        sb.append(" error=").append(trace.error());
                    }
                    sb.append('\n');
                }
            }
            sb.append("- 轮次: ").append(run.llmRounds())
                    .append(";token: prompt=").append(run.tokenUsage().promptTokens())
                    .append(" completion=").append(run.tokenUsage().completionTokens())
                    .append(" total=").append(run.tokenUsage().totalTokens())
                    .append(";收敛: ").append(run.converged() ? "是" : "否").append('\n');
            if (run.error() != null) {
                sb.append("- 执行异常: ").append(run.error()).append('\n');
            }
            sb.append("- 最终回答:\n\n```\n")
                    .append(run.answer() == null || run.answer().isBlank() ? "(无回答)" : run.answer().strip())
                    .append("\n```\n\n");
        }
        return sb.toString();
    }

    /** 轨迹渲染成一行:工具名(ok/fail,条数),便于人扫一眼比对 must_call */
    static String renderTraces(List<ToolTrace> traces) {
        if (traces == null || traces.isEmpty()) {
            return "无";
        }
        return traces.stream()
                .map(t -> t.tool() + "(" + (t.ok() ? "ok" : "fail")
                        + (t.itemCount() >= 0 ? "," + t.itemCount() + "条" : "") + ")")
                .collect(Collectors.joining(" → "));
    }

    private static List<String> nullSafe(List<String> list) {
        return list == null ? List.of() : list;
    }
}
