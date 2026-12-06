package pl.kajeto.jobs.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Schema(description = "A shopping item of the logged-in tradesperson")
public record ShoppingItemResponse(
    UUID id,
    @Schema(description = "The job the item is for, if any") UUID jobId,
    @Schema(example = "Tile adhesive") String name,
    @Schema(example = "5") BigDecimal quantity,
    @Schema(example = "bags") String unit,
    @Schema(example = "Castorama") String store,
    boolean bought,
    @Schema(description = "Send it back in PUT and PATCH", example = "0") Long version,
    Instant createdAt,
    Instant updatedAt) {}
