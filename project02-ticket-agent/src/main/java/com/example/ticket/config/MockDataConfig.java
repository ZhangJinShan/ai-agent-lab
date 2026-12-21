package com.example.ticket.config;

import com.example.ticket.mock.MockDataStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * @author zhangjinshan
 * @description: 把本地 mock 目录装配成单例 Store;路径由 ticket.data-dir 控制。
 * Store 构造时一次加载全部数据进内存,查询走内存不走磁盘;操作单落盘是唯一写路径。
 * @create: 2026/12/15
 **/
@Configuration
public class MockDataConfig {

    /** 唯一实例:工具层与编排层共享同一份内存数据 */
    @Bean
    public MockDataStore mockDataStore(TicketProperties properties) {
        return new MockDataStore(properties.getDataDir());
    }
}
