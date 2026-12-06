package pl.kajeto.jobs.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

@Schema(description = "The \"To collect\" tile of the home screen")
public record PaymentSummaryResponse(
    @Schema(
            description = "Sum of toPay over jobs that are not cancelled and still owe something",
            example = "7250.00")
        BigDecimal toCollect,
    @Schema(description = "How many different clients owe it", example = "3") long clientsCount) {}
