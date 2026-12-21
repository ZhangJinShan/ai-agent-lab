package com.example.ticket.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * @author zhangjinshan
 * @description: ticket-agent 的可调路径与开关;默认值与 application.yml 一致,相对路径按启动工作目录解析。
 * @create: 2026/12/15
 **/
@Configuration
@ConfigurationProperties(prefix = "ticket")
public class TicketProperties {

    /** mock 数据根目录,logs/ metrics/ 与三个 json 都在其下 */
    private String dataDir = "data";

    /** 场景集(工单文本在 tickets/,期望轨迹在此) */
    private String scenarios = "eval/scenarios.jsonl";

    /** 启动时打印 mock 自检报告:确认两条故事线跨源可互证 */
    private boolean checkOnStart = true;

    /** 编排轮次上限:防模型在工具间横跳跑飞,也控 token 成本 */
    private int maxRounds = 8;

    /** 跑批报告输出目录(ScenarioRunner,scenario-run.enabled=true 时生效) */
    private String runOutputDir = "eval/runs";

    public String getDataDir() {
        return dataDir;
    }

    public void setDataDir(String dataDir) {
        this.dataDir = dataDir;
    }

    public String getScenarios() {
        return scenarios;
    }

    public void setScenarios(String scenarios) {
        this.scenarios = scenarios;
    }

    public boolean isCheckOnStart() {
        return checkOnStart;
    }

    public void setCheckOnStart(boolean checkOnStart) {
        this.checkOnStart = checkOnStart;
    }

    public int getMaxRounds() {
        return maxRounds;
    }

    public void setMaxRounds(int maxRounds) {
        this.maxRounds = maxRounds;
    }

    public String getRunOutputDir() {
        return runOutputDir;
    }

    public void setRunOutputDir(String runOutputDir) {
        this.runOutputDir = runOutputDir;
    }
}
