package com.dataflow.engine.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * ============================================================
 * AsyncConfig — Custom Thread Pool Configuration
 * ============================================================
 *
 * This class configures the ThreadPool that processes ingestion jobs.
 * This is the most important architectural component — it's what
 * makes our engine "distributed" and prevents it from crashing
 * under high load.
 *
 * ============================================================
 * HOW JAVA THREAD POOLS WORK:
 * ============================================================
 *
 *   ┌─────────────────────────────────────────────────────┐
 *   │                  Thread Pool                         │
 *   │                                                      │
 *   │  ┌──────────┐  ┌──────────┐  ┌──────────┐          │
 *   │  │ Thread 1 │  │ Thread 2 │  │ Thread 3 │  ...     │  ← Core Threads
 *   │  │ (busy)   │  │ (idle)   │  │ (busy)   │          │
 *   │  └──────────┘  └──────────┘  └──────────┘          │
 *   │                                                      │
 *   │  ┌─────────────────────────────────────────┐        │
 *   │  │           Work Queue (capacity=500)      │        │
 *   │  │  [Job5] [Job6] [Job7] [Job8] ...         │        │
 *   │  └─────────────────────────────────────────┘        │
 *   └─────────────────────────────────────────────────────┘
 *
 * HOW IT HANDLES REQUESTS:
 *   1. Job submitted → assign to idle core thread (if any)
 *   2. All core threads busy → add to queue
 *   3. Queue full → create additional thread (up to maxPoolSize)
 *   4. At max threads AND queue full → REJECT (throw exception or discard)
 *
 * ============================================================
 * RACE CONDITIONS AND HOW WE PREVENT THEM:
 * ============================================================
 *
 * Race Condition Example:
 *   Thread A reads: processedRecords = 500
 *   Thread B reads: processedRecords = 500  (before A writes)
 *   Thread A writes: processedRecords = 501
 *   Thread B writes: processedRecords = 501  (should be 502!)
 *   → Count is WRONG. We lost an increment.
 *
 * Our Solution:
 *   1. Each job is processed by EXACTLY ONE worker thread.
 *      Two threads never process the same job simultaneously.
 *      This is enforced by our JobQueue (each job dequeued once).
 *
 *   2. Database updates use @Transactional with optimistic locking.
 *      If two threads somehow updated the same row, one would
 *      fail and retry (via @Version field — future enhancement).
 *
 *   3. Atomic counters: We use synchronized DB updates, not in-memory counters.
 *      The DB is the single source of truth.
 * ============================================================
 *
 * @Configuration: This class contains @Bean definitions
 * AsyncConfigurer: Lets us tell Spring which executor to use for @Async methods
 * ============================================================
 */
@Slf4j
@Configuration
public class AsyncConfig implements AsyncConfigurer {

    // Values read from application.properties
    // @Value("${property.key:defaultValue}") — the part after : is the default
    @Value("${dataflow.async.core-pool-size:5}")
    private int corePoolSize;

    @Value("${dataflow.async.max-pool-size:20}")
    private int maxPoolSize;

    @Value("${dataflow.async.queue-capacity:500}")
    private int queueCapacity;

    @Value("${dataflow.async.thread-name-prefix:DataFlow-Worker-}")
    private String threadNamePrefix;

    /**
     * ============================================================
     * THE MAIN THREAD POOL BEAN
     * ============================================================
     *
     * @Bean: Tells Spring "this method returns an object that
     * should be managed as a Spring bean in the ApplicationContext."
     *
     * OTHER CLASSES CAN INJECT THIS BEAN:
     *   @Autowired
     *   @Qualifier("jobTaskExecutor")
     *   private Executor executor;
     *
     * ThreadPoolTaskExecutor wraps Java's ThreadPoolExecutor,
     * adding Spring lifecycle management (start/stop/monitor).
     */
    @Bean(name = "jobTaskExecutor")
    public ThreadPoolTaskExecutor jobTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();

        /*
         * CORE POOL SIZE = 5
         * These threads are ALWAYS alive, even when idle.
         * They're the "standing army" ready to take new jobs.
         * Trade-off: wastes memory when idle, but eliminates
         * thread-creation latency for incoming jobs.
         */
        executor.setCorePoolSize(corePoolSize);

        /*
         * MAX POOL SIZE = 20
         * When the queue is full AND we have < 20 threads,
         * create a new thread. This handles traffic spikes.
         * Once burst subsides, excess threads terminate after
         * keepAliveSeconds (default: 60).
         */
        executor.setMaxPoolSize(maxPoolSize);

        /*
         * QUEUE CAPACITY = 500
         * The BlockingQueue that holds waiting jobs.
         * If 500 jobs are already waiting AND maxPoolSize threads
         * are all busy, new submissions are REJECTED.
         * This is the "backpressure" mechanism — we refuse work
         * rather than accepting unlimited jobs and crashing.
         */
        executor.setQueueCapacity(queueCapacity);

        /*
         * THREAD NAME PREFIX
         * Every thread in this pool will be named:
         * "DataFlow-Worker-1", "DataFlow-Worker-2", etc.
         * When you look at a stack trace or thread dump in a
         * production crash, you can immediately identify which
         * threads belong to this pool. Invaluable for debugging.
         */
        executor.setThreadNamePrefix(threadNamePrefix);

        /*
         * WAIT FOR TASKS ON SHUTDOWN
         * When the application is stopping (Ctrl+C or SIGTERM),
         * don't kill running jobs immediately. Wait for them to finish.
         * This is "graceful shutdown" — critical for data integrity.
         */
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60); // Max wait = 60 seconds

        /*
         * REJECTION POLICY — What happens when queue AND threads are full?
         *
         * Options:
         *   AbortPolicy (default): Throw RejectedExecutionException
         *   CallerRunsPolicy: Run on the calling thread (slows down submitter)
         *   DiscardPolicy: Silently drop the task (DANGEROUS — lose data)
         *   DiscardOldestPolicy: Drop oldest queued task (also risky)
         *
         * We use CallerRunsPolicy — if the pool is overwhelmed,
         * the HTTP request thread itself processes the job.
         * This naturally slows down inbound requests (backpressure).
         */
        executor.setRejectedExecutionHandler((runnable, poolExecutor) -> {
            log.warn("Thread pool SATURATED. Queue={}, Active Threads={}/{}. Applying backpressure.",
                    poolExecutor.getQueue().size(),
                    poolExecutor.getActiveCount(),
                    poolExecutor.getMaximumPoolSize());
            // CallerRunsPolicy: run on the submitting thread
            if (!poolExecutor.isShutdown()) {
                runnable.run();
            } else {
                throw new RejectedExecutionException("Executor is shut down");
            }
        });

        /*
         * INITIALIZE the executor.
         * Without this, the thread pool is lazy-initialized on first use.
         * initialize() creates the core threads eagerly on startup,
         * so the first job doesn't pay the thread-creation cost.
         */
        executor.initialize();

        log.info("DataFlow Thread Pool initialized: core={}, max={}, queue={}",
                corePoolSize, maxPoolSize, queueCapacity);

        return executor;
    }

    /**
     * Tell Spring's @Async mechanism to use our custom executor.
     * Without this override, @Async uses a SimpleAsyncTaskExecutor
     * that creates a NEW thread for every single @Async call — very wasteful.
     */
    @Override
    public Executor getAsyncExecutor() {
        return jobTaskExecutor();
    }
}
