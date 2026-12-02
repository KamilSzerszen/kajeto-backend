package pl.kajeto.jobs.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

@Schema(description = "A client of the logged-in tradesperson")
public record ClientResponse(
    UUID id,
    @Schema(example = "Jan Kowalski") String name,
    @Schema(example = "+48600123456") String phone,
    String email,
    String address,
    String note,
    @Schema(description = "Send it back in PUT; changes on every edit", example = "0") Long version,
    Instant createdAt,
    Instant updatedAt) {}
