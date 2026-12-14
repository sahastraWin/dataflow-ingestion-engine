package com.dataflow.engine.dto;

import lombok.*;
import java.time.LocalDateTime;

@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class JobEfficiencyMetrics {
    private Long totalJobs;
    private Long completedJobs;
    private Long failedJobs;
    private Long pendingJobs;
    private Long runningJobs;
    private Long cancelledJobs;
    private Double overallSuccessRate;
    private Double averageProcessingRatePerSecond;
    private Long totalRecordsProcessed;
    private LocalDateTime computedAt;
}
