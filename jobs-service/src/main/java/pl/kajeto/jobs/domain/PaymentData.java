package pl.kajeto.jobs.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * The editable fields of a payment as the service layer sees them. The amount must be positive
 * ({@link Money} alone allows zero); the kind defaults to {@link PaymentKind#PAYMENT}.
 */
public record PaymentData(Money amount, LocalDate paidOn, PaymentKind kind, String note) {

  public PaymentData {
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(paidOn, "paidOn");
    if (amount.amount().signum() <= 0) {
      throw new InvalidRequestException("The amount of a payment must be greater than zero");
    }
    kind = kind == null ? PaymentKind.PAYMENT : kind;
    note = note == null || note.isBlank() ? null : note.trim();
  }
}
