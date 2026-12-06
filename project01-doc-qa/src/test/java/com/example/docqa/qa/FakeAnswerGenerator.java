package com.example.docqa.qa;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * @author zhangjinshan
 * @description: 计数版 fake 记录：记录 generator 被调用次数 + 捕获最后一次 prompt
 * @create: 2026/11/1
 **/
public class FakeAnswerGenerator implements AnswerGenerator {

    private final AtomicInteger callCounter = new AtomicInteger(0);

    private String answer = "假回答";

    /** 按次序吐出的预设回答,耗尽后回落到固定 answer;用于空响应重试等多次调用场景 */
    private final Queue<String> scriptedAnswers = new ArrayDeque<>();

    private String lastSystem = "";

    private String lastUser = "";

    @Override
    public String generate(String systemPrompt, String userPrompt, String conversationId) {
        callCounter.incrementAndGet();
        lastSystem = systemPrompt;
        lastUser = userPrompt;
        String scripted = scriptedAnswers.poll();
        return scripted != null ? scripted : answer;
    }

    public int callCount(){
        return callCounter.get();
    }

    public String lastPrompt(){
        return lastUser;
    }

    public void setAnswer(String answer){
        this.answer = answer;
    }

    public void scriptAnswers(String... answers){
        for (String a : answers) {
            scriptedAnswers.add(a);
        }
    }
}
