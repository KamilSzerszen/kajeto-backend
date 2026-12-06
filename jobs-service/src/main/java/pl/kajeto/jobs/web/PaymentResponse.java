package pl.kajeto.jobs.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import pl.kajeto.jobs.domain.PaymentKind;

@Schema(description = "A payment for a job of the logged-in tradesperson")
public record PaymentResponse(
    UUID id,
    UUID jobId,
    @Schema(example = "1500.00") BigDecimal amount,
    LocalDate paidOn,
    PaymentKind kind,
    String note,
    @Schema(description = "Send it back in PUT", example = "0") Long version,
    Instant createdAt,
    Instant updatedAt) {}
