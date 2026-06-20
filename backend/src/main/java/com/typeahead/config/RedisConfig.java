package com.typeahead.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Creates one RedisTemplate per physical Redis node. Each connects to a
 * distinct host:port (your docker-compose redis1/redis2/redis3, mapped to
 * 6379/6380/6381 on the host).
 *
 * WHY SEPARATE CONNECTION FACTORIES (not Redis Cluster mode):
 *   Spring's built-in Redis Cluster support assumes the Redis nodes
 *   themselves run in cluster mode (gossip protocol, slot ownership, etc).
 *   Your docker-compose almost certainly runs 3 independent standalone
 *   Redis instances -- so we implement sharding ourselves at the application
 *   layer via ConsistentHashRing, and just need raw client connections to
 *   each node. This is also more instructive for the assignment: the
 *   consistent hashing logic is visible and yours, not hidden inside a
 *   client library.
 */
@Configuration
public class RedisConfig {

    @Value("${redis.node1.host:localhost}")
    private String node1Host;
    @Value("${redis.node1.port:6379}")
    private int node1Port;

    @Value("${redis.node2.host:localhost}")
    private String node2Host;
    @Value("${redis.node2.port:6380}")
    private int node2Port;

    @Value("${redis.node3.host:localhost}")
    private String node3Host;
    @Value("${redis.node3.port:6381}")
    private int node3Port;

    @Bean
    public Map<String, RedisTemplate<String, String>> redisNodeTemplates() {
        Map<String, RedisTemplate<String, String>> templates = new LinkedHashMap<>();
        templates.put("redis1", buildTemplate(node1Host, node1Port));
        templates.put("redis2", buildTemplate(node2Host, node2Port));
        templates.put("redis3", buildTemplate(node3Host, node3Port));
        return templates;
    }

    private RedisTemplate<String, String> buildTemplate(String host, int port) {
        RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(host, port);
        LettuceConnectionFactory factory = new LettuceConnectionFactory(config);
        factory.afterPropertiesSet();

        RedisTemplate<String, String> template = new RedisTemplate<>();
        template.setConnectionFactory(factory);
        template.setKeySerializer(new StringRedisSerializer());
        template.setValueSerializer(new StringRedisSerializer());
        template.afterPropertiesSet();
        return template;
    }
}