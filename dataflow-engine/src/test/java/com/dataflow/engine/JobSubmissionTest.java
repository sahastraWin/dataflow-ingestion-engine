package com.dataflow.engine;

import com.dataflow.engine.dto.JobSubmissionRequest;
import com.dataflow.engine.model.DataType;
import com.dataflow.engine.model.JobStatus;
import com.dataflow.engine.observer.JobEventListener;
import com.dataflow.engine.service.JobService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class JobSubmissionTest {

    /**
     * Makes any transaction that is open during submission slow to commit, as a
     * busy database would. Without this an in-memory database hides the race.
     */
    @TestConfiguration
    static class SlowCommit {
        @Bean
        JobEventListener slowCommitListener() {
            return (job, status) -> {
                if (status == JobStatus.PENDING && TransactionSynchronizationManager.isSynchronizationActive()) {
                    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                        @Override
                        public void beforeCommit(boolean readOnly) {
                            try {
                                Thread.sleep(100);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                        }
                    });
                }
            };
        }
    }

    @Autowired
    private JobService jobService;

    /** The worker must only start once the job row is committed. */
    @Test
    void everySubmittedJobIsPickedUpByAWorker() throws InterruptedException {
        String csv = "transaction_id,product_id,customer_id,price,quantity\nT1,P1,C1,9.99,1";

        List<Long> ids = IntStream.range(0, 25)
                .mapToObj(i -> jobService.submitJob(
                        new JobSubmissionRequest("job-" + i, DataType.CSV, csv, 1), "test-client").getJobId())
                .toList();

        Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
        while (Instant.now().isBefore(deadline)
                && ids.stream().anyMatch(id -> jobService.getJobStatus(id).getStatus() != JobStatus.COMPLETED)) {
            Thread.sleep(100);
        }

        assertThat(ids).allSatisfy(id ->
                assertThat(jobService.getJobStatus(id).getStatus()).isEqualTo(JobStatus.COMPLETED));
    }
}
