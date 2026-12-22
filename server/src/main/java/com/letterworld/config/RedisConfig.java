package com.letterworld.config;

import com.letterworld.game.EventBus;
import com.letterworld.game.RedisKeys;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class RedisConfig {

    @Bean
    RedisMessageListenerContainer redisListenerContainer(RedisConnectionFactory connectionFactory, EventBus eventBus) {
        // One dispatch thread so events from another replica are delivered in the order they were
        // published (the default executor starts a new thread per message and can reorder them).
        ThreadPoolTaskExecutor dispatcher = new ThreadPoolTaskExecutor();
        dispatcher.setCorePoolSize(1);
        dispatcher.setMaxPoolSize(1);
        dispatcher.setThreadNamePrefix("redis-events-");
        dispatcher.setDaemon(true);
        dispatcher.initialize();

        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.setTaskExecutor(dispatcher);
        container.addMessageListener(eventBus, new ChannelTopic(RedisKeys.EVENTS_CHANNEL));
        return container;
    }
}
