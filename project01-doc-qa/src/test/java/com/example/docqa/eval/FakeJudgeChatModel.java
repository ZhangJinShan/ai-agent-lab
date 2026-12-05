package com.example.docqa.eval;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.ArrayList;
import java.util.List;

/**
 * @author zhangjinshan
 * @description: 按剧本逐次返回 judge 文本,记录每次 user prompt 供重试断言
 * @create: 2026/12/6
 **/
public class FakeJudgeChatModel implements ChatModel {

    private final List<String> replies;
    private final List<String> userPrompts = new ArrayList<>();

    public FakeJudgeChatModel(String... replies) {
        this.replies = List.of(replies);
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        String userText = prompt.getInstructions().stream()
                .filter(m -> m.getMessageType() == MessageType.USER)
                .map(m -> m.getText())
                .findFirst().orElse("");
        userPrompts.add(userText);
        String reply = replies.get(Math.min(userPrompts.size() - 1, replies.size() - 1));
        return new ChatResponse(List.of(new Generation(new AssistantMessage(reply))));
    }

    public int callCount() {
        return userPrompts.size();
    }

    public String userPromptAt(int index) {
        return userPrompts.get(index);
    }
}
