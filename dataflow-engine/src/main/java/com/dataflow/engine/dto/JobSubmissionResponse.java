package com.dataflow.engine.dto;

import com.dataflow.engine.model.JobStatus;
import lombok.*;
import java.time.LocalDateTime;

@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class JobSubmissionResponse {
    private Long jobId;
    private String jobName;
    private JobStatus status;
    private String message;
    private LocalDateTime submittedAt;
}
