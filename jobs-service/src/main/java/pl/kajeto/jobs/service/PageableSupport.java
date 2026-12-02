package pl.kajeto.jobs.service;

import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import pl.kajeto.jobs.domain.InvalidRequestException;

/** Shared rules for list endpoints: sort only by allowed fields, keep pages stable. */
final class PageableSupport {

  private PageableSupport() {}

  /**
   * @param allowed the only properties a caller may sort by; anything else is rejected (400), not
   *     silently ignored
   * @param defaultSort used when the caller did not ask for a sort; must end with {@code id}
   */
  static Pageable restrict(Pageable pageable, Set<String> allowed, Sort defaultSort) {
    Sort sort = pageable.getSort();
    for (Sort.Order order : sort) {
      if (!allowed.contains(order.getProperty())) {
        throw new InvalidRequestException(
            "Cannot sort by '" + order.getProperty() + "'; allowed: " + allowed);
      }
    }
    // "id" as the last key keeps pages stable when the other keys are equal
    Sort effective = sort.isSorted() ? sort.and(Sort.by("id")) : defaultSort;
    return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), effective);
  }
}
