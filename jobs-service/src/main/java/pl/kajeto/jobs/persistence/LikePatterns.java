package pl.kajeto.jobs.persistence;

import java.util.Locale;

/** Building blocks for {@code LIKE} searches typed by users. */
final class LikePatterns {

  /** Escape character to pass to {@code CriteriaBuilder.like}. */
  static final char ESCAPE = '\\';

  private LikePatterns() {}

  /** {@code %text%} with the user's own {@code %}, {@code _} and {@code \} made literal. */
  static String contains(String text) {
    return "%" + escape(text) + "%";
  }

  /** The same for a case-insensitive search against {@code lower(column)}. */
  static String containsIgnoreCase(String text) {
    return contains(text.toLowerCase(Locale.ROOT));
  }

  private static String escape(String value) {
    return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
