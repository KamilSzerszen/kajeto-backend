package pl.kajeto.jobs.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

/** Body of {@code PUT /api/v1/shopping-items/{id}}: all editable fields, but not "bought". */
@Schema(description = "A full replacement of an item's editable fields")
public record ShoppingItemUpdateRequest(
    @Schema(
            description = "Version from the last response; a different current version gives 409",
            example = "0")
        @NotNull
        Long version,
    @Schema(description = "Optional; empty detaches the item from its job") UUID jobId,
    @Schema(example = "Tile adhesive") @NotBlank @Size(max = 200) String name,
    @Schema(example = "5") @Positive @Digits(integer = 7, fraction = 3) BigDecimal quantity,
    @Schema(example = "bags") @Size(max = 20) String unit,
    @Schema(example = "Castorama") @Size(max = 100) String store) {}
