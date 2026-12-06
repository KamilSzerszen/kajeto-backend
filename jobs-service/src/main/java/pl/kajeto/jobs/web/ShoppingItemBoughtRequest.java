package pl.kajeto.jobs.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "Tick an item off (or put it back)")
public record ShoppingItemBoughtRequest(
    @Schema(example = "true") @NotNull Boolean bought,
    @Schema(description = "Version from the last response", example = "0") @NotNull Long version) {}
