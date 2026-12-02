package pl.kajeto.jobs.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class JobDataTest {

  @Test
  void trimsTextTurnsBlankOptionalsIntoNullAndDefaultsPricesToZero() {
    JobData data = new JobData("  Bathroom  ", " ", null, null, null, null, "");

    assertThat(data.title()).isEqualTo("Bathroom");
    assertThat(data.address()).isNull();
    assertThat(data.note()).isNull();
    assertThat(data.agreedPrice()).isEqualTo(Money.zero());
    assertThat(data.deposit()).isEqualTo(Money.zero());
  }

  @Test
  void depositEqualToThePriceIsFine() {
    JobData data =
        new JobData("Job", null, null, null, Money.of("1000"), Money.of("1000.00"), null);

    assertThat(data.deposit()).isEqualTo(data.agreedPrice());
  }

  @Test
  void depositAboveThePriceIsRejected() {
    assertThatThrownBy(
            () -> new JobData("Job", null, null, null, Money.of("1000"), Money.of("1000.01"), null))
        .isInstanceOf(InvalidRequestException.class)
        .hasMessageContaining("deposit");
  }

  @Test
  void depositWithoutAPriceIsRejected() {
    assertThatThrownBy(() -> new JobData("Job", null, null, null, null, Money.of("1"), null))
        .isInstanceOf(InvalidRequestException.class);
  }

  @Test
  void startAfterEndIsRejectedButSameDayAndOpenEndsAreFine() {
    LocalDate day = LocalDate.of(2026, 12, 10);

    assertThatThrownBy(() -> new JobData("Job", null, day.plusDays(1), day, null, null, null))
        .isInstanceOf(InvalidRequestException.class)
        .hasMessageContaining("start");
    assertThat(new JobData("Job", null, day, day, null, null, null).plannedEnd()).isEqualTo(day);
    assertThat(new JobData("Job", null, day, null, null, null, null).plannedStart()).isEqualTo(day);
    assertThat(new JobData("Job", null, null, day, null, null, null).plannedEnd()).isEqualTo(day);
  }
}
