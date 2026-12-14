package com.dataflow.engine.dto;

import com.dataflow.engine.model.JobLog;
import lombok.*;
import java.time.LocalDateTime;

@Data @NoArgsConstructor @AllArgsConstructor @Builder
public class JobLogResponse {
    private Long id;
    private JobLog.LogLevel logLevel;
    private String message;
    private String stage;
    private Integer recordCount;
    private LocalDateTime createdAt;
}
