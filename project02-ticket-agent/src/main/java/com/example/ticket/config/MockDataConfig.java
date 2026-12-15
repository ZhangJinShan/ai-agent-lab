package com.example.ticket.config;

import com.example.ticket.mock.MockDataStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * @author zhangjinshan
 * @description: 把本地 mock 目录装配成单例 Store;路径由 ticket.data-dir 控制。
 * @create: 2026/12/15
 **/
@Configuration
public class MockDataConfig {

    @Bean
    public MockDataStore mockDataStore(TicketProperties properties) {
        return new MockDataStore(properties.getDataDir());
    }
}
