package com.tomatolive.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaConfig {

    @Value("${tomato.kafka.topics.dispatch}")
    private String dispatchTopic;

    @Value("${tomato.kafka.topics.status}")
    private String statusTopic;

    @Value("${tomato.kafka.topics.location}")
    private String locationTopic;

    @Value("${tomato.kafka.topics.dispatch-dlq}")
    private String dispatchDlqTopic;

    @Bean
    public NewTopic dispatchTopicBean() {
        return TopicBuilder.name(dispatchTopic).partitions(6).replicas(1).build();
    }

    @Bean
    public NewTopic statusTopicBean() {
        return TopicBuilder.name(statusTopic).partitions(6).replicas(1).build();
    }

    @Bean
    public NewTopic locationTopicBean() {
        return TopicBuilder.name(locationTopic).partitions(6).replicas(1).build();
    }

    @Bean
    public NewTopic dispatchDlqTopicBean() {
        return TopicBuilder.name(dispatchDlqTopic).partitions(3).replicas(1).build();
    }
}
