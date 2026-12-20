package com.example.ticket.tool;

/**
 * @author zhangjinshan
 * @description: 工具危险分级。第 13 周权限最小化直接用它做白名单,本周只记录不启用。
 * @create: 2026/12/15
 **/
public enum DangerLevel {
    /** 只读查询 */
    READ,
    /** 只产生操作单记录,无执行路径 */
    WRITE_PLAN
}
