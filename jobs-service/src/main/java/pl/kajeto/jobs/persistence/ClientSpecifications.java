package pl.kajeto.jobs.persistence;

import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.lang.Nullable;
import pl.kajeto.jobs.domain.Client;
import pl.kajeto.jobs.domain.PhoneNumber;

/** The only place that builds client list queries; the owner is a mandatory argument. */
public final class ClientSpecifications {

  private static final char ESCAPE = '\\';
  private static final Pattern PHONE_FRAGMENT = Pattern.compile("\\+?\\d+");

  private ClientSpecifications() {}

  /**
   * Clients of {@code ownerId} that are not deleted, optionally narrowed by {@code q}: a
   * case-insensitive part of the name, or a part of the phone number (digits only).
   */
  public static Specification<Client> forOwner(UUID ownerId, @Nullable String q) {
    Objects.requireNonNull(ownerId, "ownerId");
    return (root, query, cb) -> {
      List<Predicate> all = new ArrayList<>();
      all.add(cb.equal(root.get("ownerId"), ownerId));
      all.add(cb.isNull(root.get("deletedAt")));
      if (q != null && !q.isBlank()) {
        String text = q.trim();
        Predicate byName =
            cb.like(
                cb.lower(root.get("name")),
                "%" + escape(text.toLowerCase(Locale.ROOT)) + "%",
                ESCAPE);
        String digits = PhoneNumber.stripSeparators(text);
        if (PHONE_FRAGMENT.matcher(digits).matches()) {
          Predicate byPhone = cb.like(root.get("phone"), "%" + escape(digits) + "%", ESCAPE);
          all.add(cb.or(byName, byPhone));
        } else {
          all.add(byName);
        }
      }
      return cb.and(all.toArray(Predicate[]::new));
    };
  }

  private static String escape(String value) {
    return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
