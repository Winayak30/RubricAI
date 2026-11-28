package com.rubricai.evaluation.worker;

import com.rubricai.common.config.StreamProperties;
import com.rubricai.common.config.WorkerProperties;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Reads evaluation jobs from {@code eval.jobs} using {@code XREADGROUP} and dispatches them to a
 * bounded worker thread pool.
 *
 * <p>Implements {@link SmartLifecycle} so graceful shutdown stops reading new entries, awaits completion
 * of all currently in-flight jobs, and leaves unacknowledged entries pending in the PEL.
 */
@Component
public class EvalStreamConsumer implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(EvalStreamConsumer.class);

    private final StringRedisTemplate redis;
    private final StreamProperties streamProps;
    private final WorkerProperties workerProps;
    private final StreamInitializer streamInitializer;
    private final EvalJobHandler jobHandler;

    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition capacityOrStop = lock.newCondition();

    private volatile boolean running;
    private ThreadPoolExecutor executor;
    private Thread readerThread;

    public EvalStreamConsumer(StringRedisTemplate redis,
                              StreamProperties streamProps,
                              WorkerProperties workerProps,
                              StreamInitializer streamInitializer,
                              EvalJobHandler jobHandler) {
        this.redis = redis;
        this.streamProps = streamProps;
        this.workerProps = workerProps;
        this.streamInitializer = streamInitializer;
        this.jobHandler = jobHandler;
    }

    public boolean isInFlight(RecordId recordId) {
        return recordId != null && inFlight.contains(recordId.getValue());
    }

    /**
     * Dispatches a stream record to the bounded worker pool, deduplicating against already in-flight
     * entries in this JVM.
     *
     * @return {@code true} if accepted into the pool, {@code false} if shutting down, already in flight, or pool full
     */
    public boolean tryDispatch(MapRecord<String, Object, Object> record, int attemptNumber) {
        if (!running || executor == null || executor.isShutdown()) {
            return false;
        }
        String key = record.getId().getValue();
        if (!inFlight.add(key)) {
            return false;
        }
        try {
            executor.execute(() -> {
                try {
                    jobHandler.handle(record, attemptNumber);
                } finally {
                    lock.lock();
                    try {
                        inFlight.remove(key);
                        capacityOrStop.signalAll();
                    } finally {
                        lock.unlock();
                    }
                }
            });
            return true;
        } catch (RejectedExecutionException ex) {
            lock.lock();
            try {
                inFlight.remove(key);
                capacityOrStop.signalAll();
            } finally {
                lock.unlock();
            }
            log.warn("Worker pool rejected job {} (shutting down or queue full)", key);
            return false;
        }
    }

    @Override
    public void start() {
        if (!workerProps.enabled() || running) {
            return;
        }
        int poolSize = workerProps.poolSize();
        int queueCapacity = Math.max(poolSize * 2, workerProps.batchSize() * 2);
        this.executor = new ThreadPoolExecutor(
                poolSize,
                poolSize,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(queueCapacity),
                new WorkerThreadFactory());
        this.running = true;
        this.readerThread = new Thread(this::readLoop, "eval-stream-reader");
        this.readerThread.start();
        log.info("Started EvalStreamConsumer '{}' on stream '{}' group '{}' (poolSize={}, batchSize={})",
                workerProps.consumerName(), streamProps.jobStream(), streamProps.consumerGroup(),
                poolSize, workerProps.batchSize());
    }

    @Override
    public void stop() {
        if (!running) {
            return;
        }
        log.info("Stopping EvalStreamConsumer '{}'...", workerProps.consumerName());
        lock.lock();
        try {
            running = false;
            capacityOrStop.signalAll();
        } finally {
            lock.unlock();
        }

        if (readerThread != null) {
            // Do not interrupt unconditionally mid-socket if avoidable, wait for current XREADGROUP block to return.
            try {
                readerThread.join(workerProps.blockTimeoutMs() + 5_000L);
                if (readerThread.isAlive()) {
                    readerThread.interrupt();
                    readerThread.join(2_000L);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }

        if (executor != null) {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                    log.warn("Timed out waiting for in-flight jobs to complete; forcing shutdown");
                    executor.shutdownNow();
                }
            } catch (InterruptedException ex) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
        log.info("EvalStreamConsumer '{}' stopped (remaining inFlight={})",
                workerProps.consumerName(), inFlight.size());
    }

    @Override
    public void stop(Runnable callback) {
        stop();
        callback.run();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        // Stop before RedisConnectionFactory and TransactionManager so in-flight jobs finish cleanly.
        return Integer.MAX_VALUE;
    }

    private void readLoop() {
        Consumer consumer = Consumer.from(streamProps.consumerGroup(), workerProps.consumerName());
        StreamOffset<String> offset = StreamOffset.create(streamProps.jobStream(), ReadOffset.lastConsumed());

        while (running) {
            try {
                int available = awaitCapacity();
                if (!running || available <= 0) {
                    break;
                }
                int count = Math.min(workerProps.batchSize(), available);
                StreamReadOptions options = StreamReadOptions.empty()
                        .count(count)
                        .block(workerProps.blockTimeout());

                @SuppressWarnings("unchecked")
                List<MapRecord<String, Object, Object>> records = redis.opsForStream().read(consumer, options, offset);
                if (!running) {
                    // Graceful shutdown began while XREADGROUP was blocking; leave unsubmitted entries pending.
                    break;
                }
                if (records == null || records.isEmpty()) {
                    continue;
                }
                for (MapRecord<String, Object, Object> record : records) {
                    if (!running) {
                        break;
                    }
                    // Initial delivery via XREADGROUP '>' always has Redis PEL delivery count = 1.
                    tryDispatch(record, 1);
                }
            } catch (RuntimeException ex) {
                if (!running) {
                    break;
                }
                if (isNoGroup(ex)) {
                    try {
                        streamInitializer.ensureGroupExists();
                    } catch (RuntimeException initEx) {
                        log.warn("Failed to re-create consumer group: {}", initEx.getClass().getSimpleName());
                    }
                } else {
                    log.warn("Error reading from stream '{}': {}",
                            streamProps.jobStream(), ex.getClass().getSimpleName());
                    awaitQuietly(250);
                }
            }
        }
    }

    private int awaitCapacity() {
        lock.lock();
        try {
            while (running && inFlight.size() >= workerProps.poolSize()) {
                capacityOrStop.await();
            }
            if (!running) {
                return 0;
            }
            return Math.max(1, workerProps.poolSize() - inFlight.size());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return 0;
        } finally {
            lock.unlock();
        }
    }

    private void awaitQuietly(long millis) {
        lock.lock();
        try {
            if (running) {
                capacityOrStop.await(millis, TimeUnit.MILLISECONDS);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } finally {
            lock.unlock();
        }
    }

    private static boolean isNoGroup(Throwable ex) {
        Throwable cursor = ex;
        int depth = 0;
        while (cursor != null && depth < 10) {
            String msg = cursor.getMessage();
            if (msg != null && msg.contains("NOGROUP")) {
                return true;
            }
            cursor = cursor.getCause();
            depth++;
        }
        return false;
    }

    private static final class WorkerThreadFactory implements ThreadFactory {
        private final AtomicInteger counter = new AtomicInteger(1);

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "eval-worker-" + counter.getAndIncrement());
            t.setDaemon(false);
            return t;
        }
    }
}
