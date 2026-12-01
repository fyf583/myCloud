package com.fyf;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 搜索服务：消费业务服务发出的搜索事件，写入索引（当前为内存实现，后续替换成 Elasticsearch）。
 */
@SpringBootApplication
public class MyCloudSearchServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(MyCloudSearchServiceApplication.class, args);
    }
}
