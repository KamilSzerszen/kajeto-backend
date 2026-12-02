package pl.kajeto.jobs.domain;

import java.util.Objects;

/**
 * The editable fields of a client, as the service layer sees them (the web layer maps its DTOs to
 * this type). Text is trimmed, optional fields that are blank become {@code null}, the phone is
 * stored in its canonical form.
 */
public record ClientData(String name, String phone, String email, String address, String note) {

  public ClientData {
    name = Objects.requireNonNull(name, "name").trim();
    phone = PhoneNumber.canonical(Objects.requireNonNull(phone, "phone"));
    email = blankToNull(email);
    address = blankToNull(address);
    note = blankToNull(note);
  }

  private static String blankToNull(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    return value.trim();
  }
}
