package com.aerotally.flightplan.config;

import com.aerotally.common.core.messaging.InMemoryMessagePublisher;
import com.aerotally.common.core.messaging.MessagePublisher;
import com.aerotally.flightplan.messaging.RocketMQMessagePublisher;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
public class MessagingConfig {

    @Bean
    @Profile("memory")
    public InMemoryMessagePublisher inMemoryMessagePublisher() {
        return new InMemoryMessagePublisher();
    }

    @Bean
    @Profile("!memory")
    public MessagePublisher rocketMQMessagePublisher(RocketMQTemplate rocketMQTemplate) {
        return new RocketMQMessagePublisher(rocketMQTemplate);
    }
}
