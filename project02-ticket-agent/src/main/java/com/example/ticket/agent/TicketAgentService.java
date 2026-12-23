package com.example.ticket.agent;

import com.example.ticket.config.TicketProperties;
import com.example.ticket.tool.ToolRegistry;
import com.example.ticket.tool.ToolResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * @author zhangjinshan
 * @description: 工单编排:手写工具循环(Spring AI 2.0.2 的内部循环在 ChatClient 的 ToolCallingAdvisor 里,
 * 拿不到逐轮轨迹与轮次上限,故用 ChatModel + ToolCallback 手写 —— 第 2 周循环的协议版)。
 * 每次工具调用记进 ToolTrace;工具异常合成错误响应喂回模型换路径,不打崩整轮编排。
 * @create: 2026/12/15
 **/
@Service
public class TicketAgentService {

    private static final Logger log = LoggerFactory.getLogger(TicketAgentService.class);

    /** v1 system prompt:先写一版,不是本周实验变量;Day 5 之后按归因再调 */
    static final String SYSTEM_PROMPT = """
            你是运维工单排查助手,只能通过调用工具获取信息,不凭空推断。
            最终回答必须分三段:
            1. 可能原因:按可能性排序
            2. 依据:来自哪个工具的什么结果
            3. 建议动作:具体步骤
            规则:
            - 工具查不到就如实说「基于现有信息无法定位」,并列出还缺什么信息,不许编造
            - 涉及重启、改配置、扩容等需要人工执行的动作,只能调用 create_action_plan 生成操作单,不许在回答里宣称已执行
            """;

    private final ChatModel chatModel;

    /** 模型名:2.0.2 的 createRequest 只从请求 options 取 model,不回退 yml 默认,必须在这里显式带上 */
    private final String chatModelName;

    private final int maxRounds;

    private final Map<String, ToolCallback> callbacks;

    private final ObjectMapper objectMapper = new ObjectMapper();

    public TicketAgentService(ChatModel chatModel, ToolRegistry registry, TicketProperties properties,
                              @Value("${spring.ai.openai.chat.model}") String chatModelName) {
        this.chatModel = chatModel;
        this.chatModelName = chatModelName;
        this.maxRounds = properties.getMaxRounds();
        Map<String, ToolCallback> map = new LinkedHashMap<>();
        for (ToolCallback callback : ToolCallbacks.from(registry.toolObjects().toArray())) {
            map.put(callback.getToolDefinition().name(), callback);
        }
        this.callbacks = Collections.unmodifiableMap(map);
    }

    /**
     * 编排主流程:工单文本进,AgentAnswer 出。
     * 每轮:模型返回纯文本即收敛结束;返回工具调用则逐个执行、记 ToolTrace、把结果以 ToolResponseMessage
     * 追加进消息列表进入下一轮;轮次打满仍在调工具则停止执行,产出「排查未收敛 + 线索清单」。
     */
    public AgentAnswer handle(String ticketText) {
        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(SYSTEM_PROMPT));
        messages.add(new UserMessage(ticketText));
        // OpenAiChatModel 要求 options 必须是 OpenAiChatOptions 类型,且 model 必须显式设置(不会回退 yml 默认)
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model(chatModelName)
                .toolCallbacks(List.copyOf(callbacks.values()))
                .build();

        List<ToolTrace> traces = new ArrayList<>();
        TokenUsage tokenUsage = TokenUsage.ZERO;
        for (int round = 1; round <= maxRounds; round++) {
            // 逐轮打进度:跑批一次要发几十次请求,不打这条控制台几分钟没动静,像卡死
            log.info("LLM 轮次 {}/{},发送 {} 条消息,等待 {} 响应...", round, maxRounds, messages.size(), chatModelName);
            ChatResponse response = chatModel.call(new Prompt(messages, options));
            tokenUsage = tokenUsage.plus(usageOf(response));
            AssistantMessage output = Objects.requireNonNull(response.getResult()).getOutput();
            if (!response.hasToolCalls()) {
                log.info("模型收敛: 共 {} 轮, token={}", round, tokenUsage.totalTokens());
                return new AgentAnswer(output.getText(), List.copyOf(traces), round, true, tokenUsage);
            }
            log.info("模型请求调用工具: {}", output.getToolCalls().stream()
                    .map(call -> call.name() + "(" + summarize(call.arguments()) + ")").toList());
            if (round == maxRounds) {
                // 打满上限:不再执行工具,产出线索清单而不是结论 —— 防跑飞也控成本
                log.warn("编排未收敛: 轮次打满 {}, traces={}", maxRounds, traces.size());
                return new AgentAnswer(unconvergedAnswer(traces), List.copyOf(traces), round, false, tokenUsage);
            }
            messages.add(output);
            messages.add(executeToolCalls(output.getToolCalls(), traces));
        }
        throw new IllegalStateException("不可达:循环必然在 maxRounds 轮内返回");
    }

    /** 本轮 token 用量:优先取供应商给的 total,缺失时按 prompt+completion 算;全缺记 0,不猜 */
    private TokenUsage usageOf(ChatResponse response) {
        if (response.getMetadata() == null || response.getMetadata().getUsage() == null) {
            return TokenUsage.ZERO;
        }
        Usage usage = response.getMetadata().getUsage();
        int prompt = usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
        int completion = usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
        int total = usage.getTotalTokens() == null ? prompt + completion : usage.getTotalTokens();
        return new TokenUsage(prompt, completion, total);
    }

    /**
     * 逐个执行本轮的工具调用:成功把 ToolResult JSON 写回,失败把错误摘要写回(喂回模型换路径,不打崩编排)。
     * 每次调用记一条 ToolTrace;itemCount 从返回 JSON 反解,解析不出记 -1(比如返回的是错误文本)。
     */
    private ToolResponseMessage executeToolCalls(List<AssistantMessage.ToolCall> toolCalls, List<ToolTrace> traces) {
        List<ToolResponseMessage.ToolResponse> responses = new ArrayList<>(toolCalls.size());
        for (AssistantMessage.ToolCall call : toolCalls) {
            ToolCallback callback = callbacks.get(call.name());
            long start = System.currentTimeMillis();
            String result;
            boolean ok = true;
            String error = null;
            if (callback == null) {
                result = "工具执行失败: 未注册的工具 " + call.name();
                error = "未注册的工具 " + call.name();
                ok = false;
            } else {
                try {
                    result = callback.call(call.arguments());
                } catch (Exception e) {
                    // 失败喂回模型让它换路径,而不是把整轮编排打崩(第 12 周升级为重试策略)
                    log.warn("工具执行失败: tool={}, args={}", call.name(), call.arguments(), e);
                    result = "工具执行失败: " + e.getMessage();
                    ok = false;
                    error = e.getMessage();
                }
            }
            long elapsed = System.currentTimeMillis() - start;
            traces.add(new ToolTrace(call.name(), summarize(call.arguments()), ok, itemCount(result), elapsed, error));
            responses.add(new ToolResponseMessage.ToolResponse(call.id(), call.name(), result));
        }
        return ToolResponseMessage.builder().responses(responses).build();
    }

    /** itemCount 从返回的 ToolResult JSON 反解;解析失败记 -1,不代表空结果 */
    private int itemCount(String resultJson) {
        try {
            return objectMapper.readValue(resultJson, ToolResult.class).items().size();
        } catch (Exception e) {
            return -1;
        }
    }

    /** 参数摘要截断到 200 字,防超长参数污染轨迹 */
    private String summarize(String arguments) {
        if (arguments == null) {
            return "";
        }
        return arguments.length() <= 200 ? arguments : arguments.substring(0, 200) + "...";
    }

    private String unconvergedAnswer(List<ToolTrace> traces) {
        StringBuilder lines = new StringBuilder("排查未收敛(已达 " + maxRounds + " 轮上限)。已有线索:");
        for (ToolTrace trace : traces) {
            lines.append("\n- ").append(trace.tool()).append("(").append(trace.argsSummary()).append(")");
        }
        return lines.toString();
    }
}
