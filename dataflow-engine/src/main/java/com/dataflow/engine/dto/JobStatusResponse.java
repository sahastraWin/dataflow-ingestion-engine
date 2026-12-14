package com.dataflow.engine.dto;

import com.dataflow.engine.model.DataType;
import com.dataflow.engine.model.JobStatus;
import lombok.*;
import java.time.LocalDateTime;

@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class JobStatusResponse {
    private Long jobId;
    private String jobName;
    private DataType dataType;
    private JobStatus status;
    private String clientId;
    private Integer totalRecords;
    private Integer processedRecords;
    private Integer failedRecords;
    private Double successRate;
    private String errorMessage;
    private LocalDateTime submittedAt;
    private LocalDateTime startedAt;
    private LocalDateTime completedAt;
    private Long durationSeconds;
}
