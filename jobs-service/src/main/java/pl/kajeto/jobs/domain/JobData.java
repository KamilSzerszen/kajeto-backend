package pl.kajeto.jobs.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * The editable fields of a job as the service layer sees them (the client is passed separately).
 * Prices default to zero; the rules between fields live here, so no caller can skip them.
 */
public record JobData(
    String title,
    String address,
    LocalDate plannedStart,
    LocalDate plannedEnd,
    Money agreedPrice,
    Money deposit,
    String note) {

  public JobData {
    title = Objects.requireNonNull(title, "title").trim();
    address = blankToNull(address);
    note = blankToNull(note);
    agreedPrice = agreedPrice == null ? Money.zero() : agreedPrice;
    deposit = deposit == null ? Money.zero() : deposit;
    if (deposit.amount().compareTo(agreedPrice.amount()) > 0) {
      throw new InvalidRequestException("The deposit must not be higher than the agreed price");
    }
    if (plannedStart != null && plannedEnd != null && plannedStart.isAfter(plannedEnd)) {
      throw new InvalidRequestException("The planned start must not be after the planned end");
    }
  }

  private static String blankToNull(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    return value.trim();
  }
}
