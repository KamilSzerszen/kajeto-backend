package pl.kajeto.jobs.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import pl.kajeto.jobs.domain.JobStatus;

@Schema(description = "Move a job to another status")
public record JobStatusRequest(
    @Schema(
            description =
                "PLANNED -> IN_PROGRESS, CANCELLED; IN_PROGRESS -> DONE, CANCELLED, PLANNED;"
                    + " DONE -> IN_PROGRESS; CANCELLED -> PLANNED. Anything else gives 409.",
            example = "IN_PROGRESS")
        @NotNull
        JobStatus status,
    @Schema(description = "Version from the last response", example = "0") @NotNull Long version) {}
