package pl.kajeto.jobs.domain;

import java.util.regex.Pattern;

/** Polish phone numbers: 9 digits with an optional {@code +48}; spaces and hyphens are ignored. */
public final class PhoneNumber {

  /** Valid after {@link #stripSeparators(String)}. */
  public static final String PATTERN = "^(\\+48)?\\d{9}$";

  private static final Pattern VALID = Pattern.compile(PATTERN);
  private static final Pattern SEPARATORS = Pattern.compile("[\\s-]");
  private static final String PREFIX = "+48";

  private PhoneNumber() {}

  /** Removes spaces and hyphens; {@code null} stays {@code null}. */
  public static String stripSeparators(String raw) {
    return raw == null ? null : SEPARATORS.matcher(raw).replaceAll("");
  }

  public static boolean isValid(String raw) {
    String stripped = stripSeparators(raw);
    return stripped != null && VALID.matcher(stripped).matches();
  }

  /**
   * The one stored form, {@code +48XXXXXXXXX}, so that {@code 600123456} and {@code +48600123456}
   * are the same number for search.
   *
   * @throws IllegalArgumentException when the number is not a valid Polish number
   */
  public static String canonical(String raw) {
    if (!isValid(raw)) {
      throw new IllegalArgumentException("Not a valid Polish phone number");
    }
    String stripped = stripSeparators(raw);
    return stripped.startsWith(PREFIX) ? stripped : PREFIX + stripped;
  }
}
