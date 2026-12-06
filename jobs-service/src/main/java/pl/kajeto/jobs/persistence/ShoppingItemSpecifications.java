package pl.kajeto.jobs.persistence;

import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.lang.Nullable;
import pl.kajeto.jobs.domain.ShoppingItem;

/** The only place that builds shopping list queries; the owner is a mandatory argument. */
public final class ShoppingItemSpecifications {

  private ShoppingItemSpecifications() {}

  /**
   * Items of {@code ownerId} that are not deleted and not bought yet (the "in the shop" view),
   * optionally only those for {@code store} (the whole name, ignoring case).
   */
  public static Specification<ShoppingItem> openForOwner(UUID ownerId, @Nullable String store) {
    Objects.requireNonNull(ownerId, "ownerId");
    return (root, query, cb) -> {
      List<Predicate> all = new ArrayList<>();
      all.add(cb.equal(root.get("ownerId"), ownerId));
      all.add(cb.isNull(root.get("deletedAt")));
      all.add(cb.isFalse(root.get("bought")));
      if (store != null && !store.isBlank()) {
        all.add(cb.equal(cb.lower(root.get("store")), store.trim().toLowerCase(Locale.ROOT)));
      }
      return cb.and(all.toArray(Predicate[]::new));
    };
  }
}
