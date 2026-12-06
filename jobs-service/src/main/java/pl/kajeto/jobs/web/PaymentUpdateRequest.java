package pl.kajeto.jobs.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import pl.kajeto.jobs.domain.PaymentKind;

/** Body of {@code PUT /api/v1/payments/{id}}. The job of a payment cannot be changed. */
@Schema(description = "A full replacement of a payment's editable fields")
public record PaymentUpdateRequest(
    @Schema(
            description = "Version from the last response; a different current version gives 409",
            example = "0")
        @NotNull
        Long version,
    @Schema(example = "1500.00") @NotNull @Positive @Digits(integer = 10, fraction = 2)
        BigDecimal amount,
    @Schema(description = "Empty = today (Poland); the future is rejected", example = "2026-12-05")
        LocalDate paidOn,
    @Schema(description = "A label only; empty = PAYMENT", example = "PAYMENT") PaymentKind kind,
    @Schema(example = "Bank transfer") @Size(max = 500) String note) {}
