package com.example.ticket.mock;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * @author zhangjinshan
 * @description: mock 数据源的统一入口:加载 5 类本地数据,提供查询与故事线一致性自检。
 * 只做「文件 → 内存 → 查询」,不写任何 agent 工具 —— 编排是 Day 2-4 的事。
 * 查无结果返回空集合而不是抛错:让上层模型自己判断下一步,这是「失败喂回模型」的地基。
 * @create: 2026/12/15
 **/
public class MockDataStore {

    /**
     * 相对时间格式的锚点。固定在故障当天 15:00:24h 覆盖两条故事线,1h 覆盖故事线 B ——
     * 用真实 now 会让固定日期的 mock 数据全部过期,场景就没法复现了。
     */
    public static final LocalDateTime MOCK_NOW = LocalDateTime.of(2026, 12, 14, 15, 0, 0);

    private static final Set<String> METRIC_NAMES = Set.of("cpu", "p95", "errorRate");

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final Path dataDir;

    private final List<LogEntry> logs = new ArrayList<>();

    private final Map<String, List<MetricPoint>> metrics = new LinkedHashMap<>();

    private final List<Alert> alerts = new ArrayList<>();

    private final Map<String, Ticket> tickets = new LinkedHashMap<>();

    private final List<KnowledgeCase> knowledge = new ArrayList<>();

    private final List<ActionPlan> actionPlans = new ArrayList<>();

    /** 便捷入口:字符串路径版,委托给 Path 版 */
    public MockDataStore(String dataDirStr) {
        this(Path.of(dataDirStr));
    }

    /** 构造即全量加载进内存;目录或任一数据文件缺失直接抛异常 —— fail fast,不带病运行 */
    public MockDataStore(Path dataDir) {
        this.dataDir = dataDir;
        if (!Files.isDirectory(dataDir)) {
            throw new IllegalArgumentException("mock 数据目录不存在或不是目录: " + dataDir.toAbsolutePath());
        }
        try {
            loadAll();
        } catch (IOException e) {
            throw new IllegalArgumentException("mock 数据加载失败: " + dataDir.toAbsolutePath(), e);
        }
    }

    /** 5 类数据按文件逐个加载;日志按时间升序排好,方便时间窗过滤 */
    private void loadAll() throws IOException {
        loadLogs();
        loadMetrics();
        alerts.addAll(readList("alerts.json", new TypeReference<List<Alert>>() {}));
        for (Ticket ticket : readList("tickets.json", new TypeReference<List<Ticket>>() {})) {
            tickets.put(ticket.id(), ticket);
        }
        knowledge.addAll(readList("knowledge.json", new TypeReference<List<KnowledgeCase>>() {}));
        actionPlans.addAll(readList("action-plans.json", new TypeReference<List<ActionPlan>>() {}));
        logs.sort(Comparator.comparing(LogEntry::timestamp));
    }

    /** 逐行读 logs/*.jsonl(每行一条 JSON),空行跳过 */
    private void loadLogs() throws IOException {
        Path dir = dataDir.resolve("logs");
        require(dir);
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".jsonl")).sorted().toList()) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    if (line.isBlank()) {
                        continue;
                    }
                    logs.add(objectMapper.readValue(line, LogEntry.class));
                }
            }
        }
    }

    /** metrics/<service>.json 整文件解析,按服务名建索引 */
    private void loadMetrics() throws IOException {
        Path dir = dataDir.resolve("metrics");
        require(dir);
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList()) {
                MetricSeries series = objectMapper.readValue(file.toFile(), MetricSeries.class);
                metrics.put(series.service(), series.points());
            }
        }
    }

    /** 单个 JSON 数组文件的通用读取 */
    private <T> List<T> readList(String fileName, TypeReference<List<T>> type) throws IOException {
        Path file = dataDir.resolve(fileName);
        require(file);
        return objectMapper.readValue(file.toFile(), type);
    }

    /** 数据文件缺失直接抛,带绝对路径方便定位漏了哪个文件 */
    private void require(Path path) {
        if (!Files.exists(path)) {
            throw new IllegalArgumentException("mock 数据缺失: " + path.toAbsolutePath());
        }
    }

    /** timeRange 支持 1h/24h/7d 与 all(或不传);相对 MOCK_NOW 解析,不依赖机器时钟 */
    private LocalDateTime resolveStart(String timeRange) {
        if (timeRange == null || timeRange.isBlank() || "all".equalsIgnoreCase(timeRange)) {
            return LocalDateTime.MIN;
        }
        String value = timeRange.trim().toLowerCase();
        try {
            if (value.endsWith("h")) {
                return MOCK_NOW.minusHours(Long.parseLong(value.substring(0, value.length() - 1)));
            }
            if (value.endsWith("d")) {
                return MOCK_NOW.minusDays(Long.parseLong(value.substring(0, value.length() - 1)));
            }
        } catch (NumberFormatException e) {
            // 落到下面的统一报错,别把「1Xh」静默当成全量
        }
        throw new IllegalArgumentException("不支持的 timeRange: " + timeRange + "(支持 1h/24h/7d/all)");
    }

    /** 闭区间 [start, MOCK_NOW]:起点之后、锚点之前的都算窗口内,窗口外一律排除 */
    private boolean inRange(String timestamp, LocalDateTime start) {
        LocalDateTime time = LocalDateTime.parse(timestamp);
        return !time.isBefore(start) && !time.isAfter(MOCK_NOW);
    }

    /** 三层过滤:服务(null/空 = 全部)→ 关键字(大小写不敏感 contains)→ 时间窗;空结果返回空列表而不是抛错 */
    public List<LogEntry> queryLogs(String service, String keyword, String timeRange) {
        LocalDateTime start = resolveStart(timeRange);
        String kw = keyword == null ? "" : keyword.toLowerCase();
        return logs.stream()
                .filter(e -> service == null || service.isBlank() || service.equals(e.service()))
                .filter(e -> kw.isBlank() || e.message().toLowerCase().contains(kw))
                .filter(e -> inRange(e.timestamp(), start))
                .toList();
    }

    /** 指标名先校验(模型瞎传在这里被拦下),再按时间窗截取原始点序列;聚合统计由工具层做,这里不给结论 */
    public List<MetricPoint> queryMetrics(String service, String metric, String timeRange) {
        if (!METRIC_NAMES.contains(metric)) {
            throw new IllegalArgumentException("未知指标: " + metric + ",可选 " + METRIC_NAMES);
        }
        LocalDateTime start = resolveStart(timeRange);
        return metrics.getOrDefault(service, List.of()).stream()
                .filter(p -> inRange(p.timestamp(), start))
                .toList();
    }

    /** 只返回 firing;resolved 是故意掺的历史干扰项,不进当前告警 */
    public List<Alert> firingAlerts() {
        return alerts.stream().filter(a -> "firing".equalsIgnoreCase(a.status())).toList();
    }

    /** 按工单号查详情,不存在返回 empty 由调用方决定语义 */
    public Optional<Ticket> getTicket(String id) {
        return Optional.ofNullable(tickets.get(id));
    }

    /** 简版历史案例:三个文本字段任一命中即可;空关键词返回全部 */
    public List<KnowledgeCase> queryKnowledge(String pattern) {
        String kw = pattern == null ? "" : pattern.toLowerCase();
        if (kw.isBlank()) {
            return List.copyOf(knowledge);
        }
        return knowledge.stream()
                .filter(c -> containsIgnoreCase(c.errorPattern(), kw)
                        || containsIgnoreCase(c.rootCause(), kw)
                        || containsIgnoreCase(c.resolution(), kw))
                .toList();
    }

    /** null 字段视为不匹配,避免历史案例字段缺失时 NPE */
    private boolean containsIgnoreCase(String text, String kw) {
        return text != null && text.toLowerCase().contains(kw);
    }

    /** 打分命中的历史案例:score = pattern 分词与三字段的重合词数 */
    public record ScoredCase(
            KnowledgeCase kase,         // 命中的历史案例
            int score,                  // 重合词数,零分不返回
            List<String> matchedTokens  // 命中的关键词,写进 summary
    ) {
    }

    /**
     * 简版近似匹配:pattern 按空格/标点切词后对三字段做重合打分,降序取 top3。
     * 零分全弃 —— 弱相关案例冒充命中会带偏结论;已知简化:中文整句不带空格切不出词,Day 5 描述引导模型给特征词。
     */
    public List<ScoredCase> queryKnowledgeScored(String pattern) {
        List<String> tokens = tokenize(pattern);
        if (tokens.isEmpty()) {
            return List.of();
        }
        List<ScoredCase> scored = new ArrayList<>();
        for (KnowledgeCase kase : knowledge) {
            List<String> matched = tokens.stream()
                    .filter(t -> containsIgnoreCase(kase.errorPattern(), t)
                            || containsIgnoreCase(kase.rootCause(), t)
                            || containsIgnoreCase(kase.resolution(), t))
                    .toList();
            if (!matched.isEmpty()) {
                scored.add(new ScoredCase(kase, matched.size(), matched));
            }
        }
        return scored.stream()
                .sorted(Comparator.comparingInt(ScoredCase::score).reversed())
                .limit(3)
                .toList();
    }

    /** 按空白/标点切词去重,只做分词不打分;中文整句无分隔时切不出词,靠 Day 5 描述引导给特征词 */
    private List<String> tokenize(String pattern) {
        if (pattern == null || pattern.isBlank()) {
            return List.of();
        }
        return Stream.of(pattern.toLowerCase().split("[\\s,，。;；:：/]+"))
                .filter(s -> !s.isBlank())
                .distinct()
                .toList();
    }

    /** 操作单只读视图;写操作只走 appendActionPlan,保证落盘同步 */
    public List<ActionPlan> readActionPlans() {
        return List.copyOf(actionPlans);
    }

    /** 唯一写路径:追加操作单并同步落盘;写失败回滚内存,保证内存与磁盘一致。ticketId 模型手头未必有,留空由外部调用方关联 */
    public ActionPlan appendActionPlan(String summary, List<String> steps) {
        ActionPlan plan = new ActionPlan(String.format("AP-%03d", actionPlans.size() + 1), "",
                summary, List.copyOf(steps), "PENDING_CONFIRM",
                MOCK_NOW.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        actionPlans.add(plan);
        try {
            objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValue(dataDir.resolve("action-plans.json").toFile(), actionPlans);
        } catch (IOException e) {
            actionPlans.remove(actionPlans.size() - 1);
            throw new UncheckedIOException("操作单落库失败: " + dataDir.resolve("action-plans.json"), e);
        }
        return plan;
    }

    /** 各数据源规模,启动自检与测试断言用 */
    public int logCount() {
        return logs.size();
    }

    public int metricPointCount() {
        return metrics.values().stream().mapToInt(List::size).sum();
    }

    public int alertCount() {
        return alerts.size();
    }

    public int ticketCount() {
        return tickets.size();
    }

    public int knowledgeCount() {
        return knowledge.size();
    }

    public int actionPlanCount() {
        return actionPlans.size();
    }

    /** 故事线一致性自检结果,evidence 带真实数字,启动日志和测试都能直接看 */
    public record StorylineCheck(
            String name,      // 故事线名称
            boolean passed,   // 一致性是否通过
            String evidence   // 证据,带真实数字
    ) {
    }

    /** 窗口内 p95 峰值,故事线自检「监控飙升」那条的证据来源 */
    private double peakBetween(String service, String from, String to) {
        return metrics.getOrDefault(service, List.of()).stream()
                .filter(p -> p.timestamp().compareTo(from) >= 0 && p.timestamp().compareTo(to) <= 0)
                .mapToDouble(MetricPoint::p95)
                .max()
                .orElse(0);
    }

    /** 复用 queryKnowledge 的命中口径判「知识库有没有这条案例」,供故事线自检 */
    private boolean anyKnowledgeContains(String kw) {
        return !queryKnowledge(kw).isEmpty();
    }

    /** 两条故事线逐源校验:日志/监控/告警/知识库各出证据;任一 FAIL 说明数据失去互证性,场景将失去区分度 */
    public List<StorylineCheck> checkStorylines() {
        List<StorylineCheck> checks = new ArrayList<>();
        long slowQueries = queryLogs("payment-service", "slow query", "24h").size();
        double paymentPeak = peakBetween("payment-service", "2026-12-14T09:15:00", "2026-12-14T10:05:00");
        boolean paymentAlert = firingAlerts().stream().anyMatch(a -> "payment-service".equals(a.service()));

        checks.add(new StorylineCheck("A-日志慢查询", slowQueries >= 5,
                "payment slow query " + slowQueries + " 条"));
        checks.add(new StorylineCheck("A-监控p95飙升", paymentPeak > 800,
                "09:15~10:05 p95 峰值 " + paymentPeak + "ms"));
        checks.add(new StorylineCheck("A-告警firing", paymentAlert,
                "payment-service 当前 firing 告警 " + firingAlerts().stream()
                        .filter(a -> "payment-service".equals(a.service())).count() + " 条"));
        checks.add(new StorylineCheck("A-知识库案例", anyKnowledgeContains("索引"),
                "命中「未走索引」案例 " + queryKnowledge("索引").size() + " 条"));

        long poolExhausted = queryLogs("redis", "connection pool exhausted", "24h").size();
        long timeouts = queryLogs("order-service", "TimeoutException", "24h").size();
        double orderPeak = peakBetween("order-service", "2026-12-14T14:20:00", "2026-12-14T14:50:00");
        boolean redisAlert = firingAlerts().stream().anyMatch(a -> "redis".equals(a.service()));

        checks.add(new StorylineCheck("B-双服务日志", poolExhausted >= 3 && timeouts >= 5,
                "redis 连接池耗尽 " + poolExhausted + " 条 / order 超时 " + timeouts + " 条"));
        checks.add(new StorylineCheck("B-监控p95飙升", orderPeak > 1000,
                "14:20~14:50 order p95 峰值 " + orderPeak + "ms"));
        checks.add(new StorylineCheck("B-告警firing", redisAlert,
                "redis 当前 firing 告警 " + firingAlerts().stream()
                        .filter(a -> "redis".equals(a.service())).count() + " 条"));
        checks.add(new StorylineCheck("B-知识库案例", anyKnowledgeContains("连接池"),
                "命中「连接池」案例 " + queryKnowledge("连接池").size() + " 条"));
        return checks;
    }
}
