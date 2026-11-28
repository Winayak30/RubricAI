package com.rubricai.evaluation.worker;

import com.rubricai.common.config.StreamProperties;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Idempotently creates the Redis Streams consumer group (with {@code MKSTREAM}) at startup before
 * {@link EvalStreamConsumer} begins reading.
 */
@Component
public class StreamInitializer implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(StreamInitializer.class);

    private final StringRedisTemplate redis;
    private final StreamProperties streamProps;
    private volatile boolean running;

    public StreamInitializer(StringRedisTemplate redis, StreamProperties streamProps) {
        this.redis = redis;
        this.streamProps = streamProps;
    }

    /**
     * Ensures the consumer group exists on the job stream (creating the stream if absent).
     * Tolerates {@code BUSYGROUP} when the group already exists.
     */
    public void ensureGroupExists() {
        byte[] streamKey = streamProps.jobStream().getBytes(StandardCharsets.UTF_8);
        String group = streamProps.consumerGroup();
        try {
            redis.execute((RedisCallback<String>) connection ->
                    connection.streamCommands().xGroupCreate(streamKey, group, ReadOffset.from("0-0"), true));
            log.info("Created consumer group '{}' on stream '{}'", group, streamProps.jobStream());
        } catch (RuntimeException ex) {
            if (isBusyGroup(ex)) {
                log.debug("Consumer group '{}' already exists on stream '{}'", group, streamProps.jobStream());
                return;
            }
            throw ex;
        }
    }

    private static boolean isBusyGroup(Throwable ex) {
        Throwable cursor = ex;
        int depth = 0;
        while (cursor != null && depth < 10) {
            String message = cursor.getMessage();
            if (message != null && message.contains("BUSYGROUP")) {
                return true;
            }
            cursor = cursor.getCause();
            depth++;
        }
        return false;
    }

    @Override
    public void start() {
        ensureGroupExists();
        running = true;
    }

    @Override
    public void stop() {
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        // Start before EvalStreamConsumer (which runs at Integer.MAX_VALUE)
        return Integer.MAX_VALUE - 100;
    }
}
