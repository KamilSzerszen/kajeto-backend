package pl.kajeto.jobs.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PhoneNumberTest {

  @ParameterizedTest
  @ValueSource(
      strings = {"600123456", "+48600123456", "600 123 456", "600-123-456", " +48 600 123 456 "})
  void acceptsPolishNumbersAndStoresOneForm(String raw) {
    assertThat(PhoneNumber.isValid(raw)).isTrue();
    assertThat(PhoneNumber.canonical(raw)).isEqualTo("+48600123456");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "48600123456",
        "123",
        "",
        "60012345a",
        "+49600123456",
        "6001234567",
        "++48600123456"
      })
  void rejectsEverythingElse(String raw) {
    assertThat(PhoneNumber.isValid(raw)).isFalse();
    assertThatThrownBy(() -> PhoneNumber.canonical(raw))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void nullIsInvalid() {
    assertThat(PhoneNumber.isValid(null)).isFalse();
    assertThat(PhoneNumber.stripSeparators(null)).isNull();
  }
}
