package pl.kajeto.jobs.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import pl.kajeto.jobs.domain.JobStatus;

@Schema(description = "A job of the logged-in tradesperson")
public record JobResponse(
    UUID id,
    UUID clientId,
    @Schema(example = "Jan Kowalski") String clientName,
    @Schema(example = "Bathroom renovation") String title,
    String address,
    JobStatus status,
    LocalDate plannedStart,
    LocalDate plannedEnd,
    @Schema(example = "6000.00") BigDecimal agreedPrice,
    @Schema(example = "2000.00") BigDecimal deposit,
    @Schema(
            description =
                "Deposit plus all payments (a payment of kind ADVANCE counts as a payment)",
            example = "2000.00")
        BigDecimal paidTotal,
    @Schema(
            description = "Agreed price minus paidTotal; never negative (see overpaid)",
            example = "4000.00")
        BigDecimal toPay,
    @Schema(
            description = "How much more than the price the client has paid; 0.00 if not",
            example = "0.00")
        BigDecimal overpaid,
    String note,
    @Schema(description = "Send it back in PUT and in the status change", example = "0")
        Long version,
    Instant createdAt,
    Instant updatedAt) {}
