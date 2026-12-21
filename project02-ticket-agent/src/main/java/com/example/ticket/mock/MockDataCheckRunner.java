package com.example.ticket.mock;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * @author zhangjinshan
 * @description: 启动自检:打印 5 类数据规模 + 两条故事线的跨源证据,失败用 error 喊出来。
 * 工程「跑起来」的最小证明 —— Day 1 不调模型,看这段日志即可验收。
 * @create: 2026/12/15
 **/
@Component
@ConditionalOnProperty(prefix = "ticket", name = "check-on-start", havingValue = "true", matchIfMissing = true)
public class MockDataCheckRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(MockDataCheckRunner.class);

    private final MockDataStore store;

    public MockDataCheckRunner(MockDataStore store) {
        this.store = store;
    }

    /** 启动即跑:先报 5 类数据规模,再逐条打印故事线证据;自检失败只报 error 不抛异常,不阻断启动 */
    @Override
    public void run(String @NonNull ... args) {
        log.info("mock 数据加载完成: logs={} metrics={} alerts={} tickets={} knowledge={} actionPlans={}",
                store.logCount(), store.metricPointCount(), store.alertCount(),
                store.ticketCount(), store.knowledgeCount(), store.actionPlanCount());

        boolean allPassed = true;
        for (MockDataStore.StorylineCheck check : store.checkStorylines()) {
            if (check.passed()) {
                log.info("  [OK] {} — {}", check.name(), check.evidence());
            } else {
                log.error("  [FAIL] {} — {}", check.name(), check.evidence());
                allPassed = false;
            }
        }
        if (!allPassed) {
            log.error("故事线自检未通过:mock 数据之间无法互证,场景将失去区分度");
        }
    }
}
