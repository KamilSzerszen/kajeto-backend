package pl.kajeto.jobs.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Body of {@code PUT /api/v1/jobs/{id}}: all editable fields (not the status) plus the version. */
@Schema(description = "A full replacement of a job's editable fields")
public record JobUpdateRequest(
    @Schema(
            description = "Version from the last response; a different current version gives 409",
            example = "0")
        @NotNull
        Long version,
    @Schema(description = "One of your own clients; someone else's client gives 404") @NotNull
        UUID clientId,
    @Schema(example = "Bathroom renovation") @NotBlank @Size(max = 200) String title,
    @Schema(
            description = "Empty = the client's address at this moment",
            example = "ul. Długa 5, Warszawa")
        @Size(max = 300)
        String address,
    @Schema(example = "2026-12-10") LocalDate plannedStart,
    @Schema(example = "2026-12-20") LocalDate plannedEnd,
    @Schema(description = "PLN, at most 2 decimal places; empty = 0.00", example = "6000.00")
        @PositiveOrZero
        @Digits(integer = 10, fraction = 2)
        BigDecimal agreedPrice,
    @Schema(
            description = "Deposit in PLN; must not exceed the agreed price; empty = 0.00",
            example = "2000.00")
        @PositiveOrZero
        @Digits(integer = 10, fraction = 2)
        BigDecimal deposit,
    @Schema(example = "Tiles chosen by the client") @Size(max = 2000) String note) {}
