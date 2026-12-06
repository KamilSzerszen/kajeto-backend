package pl.kajeto.jobs.domain;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * The editable fields of a shopping item as the service layer sees them (the job is passed
 * separately; "bought" has its own operation). Quantity is optional but must be positive.
 */
public record ShoppingItemData(String name, BigDecimal quantity, String unit, String store) {

  public ShoppingItemData {
    name = Objects.requireNonNull(name, "name").trim();
    if (name.isEmpty()) {
      throw new InvalidRequestException("The name of an item must not be blank");
    }
    if (quantity != null && quantity.signum() <= 0) {
      throw new InvalidRequestException("The quantity must be greater than zero");
    }
    unit = blankToNull(unit);
    store = blankToNull(store);
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
