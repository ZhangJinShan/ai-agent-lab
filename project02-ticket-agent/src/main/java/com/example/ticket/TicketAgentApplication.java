package com.example.ticket;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * @author zhangjinshan
 * @description: 工单 Agent 启动入口。第 10 周只装配与 mock 自检,不对外提供接口。
 * @create: 2026/12/15
 **/
@SpringBootApplication
public class TicketAgentApplication {

	public static void main(String[] args) {
		SpringApplication.run(TicketAgentApplication.class, args);
	}
}
