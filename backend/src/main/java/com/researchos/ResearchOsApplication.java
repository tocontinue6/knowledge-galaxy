package com.researchos;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * AI Research OS 启动类（模块化单体，异步任务在同一进程内执行）。
 */
@SpringBootApplication
@EnableScheduling
@MapperScan("com.researchos.**.mapper")
public class ResearchOsApplication {

    public static void main(String[] args) {
        SpringApplication.run(ResearchOsApplication.class, args);
    }
}
