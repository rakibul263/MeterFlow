package com.meterflow.shared.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.RedisSerializer;

/**
 * Configures non-authoritative Redis cache serialization and TTL defaults.
 * PostgreSQL remains the sole financial source of truth.
 */
@Configuration
@EnableCaching
@ConditionalOnProperty(name = "meterflow.redis.enabled", havingValue = "true", matchIfMissing = true)
public class RedisCacheConfig {

    @Bean
    public RedisCacheConfiguration redisCacheConfiguration(MeterFlowRedisProperties redisProperties) {
        return RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(redisProperties.defaultTtl())
                .prefixCacheNameWith(redisProperties.keyPrefix() + ":")
                .disableCachingNullValues()
                .serializeKeysWith(RedisSerializationContext.SerializationPair.fromSerializer(RedisSerializer.string()))
                .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(RedisSerializer.json()));
    }
}
