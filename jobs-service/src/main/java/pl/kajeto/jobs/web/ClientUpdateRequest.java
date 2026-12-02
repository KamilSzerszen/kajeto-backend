package pl.kajeto.jobs.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import pl.kajeto.jobs.domain.PhoneNumber;

/** Body of {@code PUT /api/v1/clients/{id}}: all fields, plus the version the caller last saw. */
@Schema(description = "A full replacement of a client")
public record ClientUpdateRequest(
    @Schema(
            description = "Version from the last response; a different current version gives 409",
            example = "0")
        @NotNull
        Long version,
    @Schema(example = "Jan Kowalski") @NotBlank @Size(max = 200) String name,
    @Schema(example = "+48600123456")
        @NotBlank
        @Pattern(regexp = PhoneNumber.PATTERN, message = "must be a Polish phone number")
        String phone,
    @Schema(example = "jan@example.com") @Email @Size(max = 254) String email,
    @Schema(example = "ul. Długa 5, Warszawa") @Size(max = 300) String address,
    @Schema(example = "Prefers calls after 16:00") @Size(max = 2000) String note) {

  public ClientUpdateRequest {
    phone = PhoneNumber.stripSeparators(phone);
  }
}
