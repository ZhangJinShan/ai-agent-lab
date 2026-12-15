package com.example.ticket.mock;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * @author zhangjinshan
 * @description: 历史案例简版(errorPattern → 根因/处置)。向量检索升级版记 TODO,本周不引向量库。
 * @create: 2026/12/15
 **/
@JsonIgnoreProperties(ignoreUnknown = true)
public record KnowledgeCase(String errorPattern, String rootCause, String resolution) {
}
