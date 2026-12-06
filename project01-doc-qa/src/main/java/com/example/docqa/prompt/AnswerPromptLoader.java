package com.example.docqa.prompt;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/**
 * @author zhangjinshan
 * @description: 回答模板按版本加载:prompts/answer-{version}.md 是运行时唯一来源,代码只引用版本号
 * @create: 2026/12/6
 **/
public final class AnswerPromptLoader {

    private static final String PROMPTS_DIR = "prompts";

    /** 版本号白名单:来自配置,防路径穿越 */
    private static final Pattern VERSION = Pattern.compile("[a-z0-9._-]+");

    private AnswerPromptLoader() {
    }

    public static String load(String version) {
        if (version == null || !VERSION.matcher(version).matches()) {
            throw new IllegalArgumentException("非法模板版本: " + version);
        }
        Path path = Path.of(PROMPTS_DIR, "answer-" + version + ".md");
        try {
            String template = Files.readString(path, StandardCharsets.UTF_8);
            if (template.isBlank()) {
                throw new IllegalStateException("回答模板为空: " + path);
            }
            return template;
        } catch (IOException e) {
            throw new IllegalStateException("回答模板加载失败: " + path + "(工作目录应为模块根目录)", e);
        }
    }
}
