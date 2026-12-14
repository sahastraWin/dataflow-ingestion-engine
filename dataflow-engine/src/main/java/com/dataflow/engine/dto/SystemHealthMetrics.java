package com.dataflow.engine.dto;

import lombok.*;
import java.time.LocalDateTime;

@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class SystemHealthMetrics {
    private String healthStatus;
    private Long queueDepth;
    private Long activeJobs;
    private Long failedJobsTotal;
    private Long completedJobsTotal;
    private Long recentFailuresLastHour;
    private Long jvmMaxMemoryMb;
    private Long jvmUsedMemoryMb;
    private Double jvmMemoryUsagePercent;
    private Integer activeThreadCount;
    private LocalDateTime timestamp;
}
