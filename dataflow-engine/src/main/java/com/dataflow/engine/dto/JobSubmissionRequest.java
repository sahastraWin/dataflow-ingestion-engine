package com.dataflow.engine.dto;

import com.dataflow.engine.model.DataType;
import jakarta.validation.constraints.*;
import lombok.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class JobSubmissionRequest {
    @NotBlank(message = "jobName is required and cannot be blank")
    @Size(max = 255, message = "jobName cannot exceed 255 characters")
    private String jobName;

    @NotNull(message = "dataType is required (CSV or JSON)")
    private DataType dataType;

    @NotBlank(message = "rawContent is required — provide the CSV or JSON data to ingest")
    private String rawContent;

    @Min(value = 1, message = "Priority must be at least 1")
    @Max(value = 3, message = "Priority cannot exceed 3")
    private Integer priority;
}
