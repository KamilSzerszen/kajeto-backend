package pl.kajeto.jobs.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class PaymentDataTest {

  private static final LocalDate DAY = LocalDate.of(2026, 12, 1);

  @Test
  void kindDefaultsToPaymentAndBlankNoteBecomesNull() {
    PaymentData data = new PaymentData(Money.of("100"), DAY, null, "  ");

    assertThat(data.kind()).isEqualTo(PaymentKind.PAYMENT);
    assertThat(data.note()).isNull();
  }

  @Test
  void zeroAmountIsRejected() {
    assertThatThrownBy(() -> new PaymentData(Money.zero(), DAY, PaymentKind.ADVANCE, null))
        .isInstanceOf(InvalidRequestException.class);
  }

  @Test
  void missingAmountOrDateIsRejected() {
    assertThatThrownBy(() -> new PaymentData(null, DAY, null, null))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new PaymentData(Money.of("1"), null, null, null))
        .isInstanceOf(NullPointerException.class);
  }

  @Test
  void paymentKeepsItsFieldsAndUpdateReplacesThem() {
    TenantId owner = new TenantId(java.util.UUID.randomUUID());
    Client client =
        new Client(
            java.util.UUID.randomUUID(), owner, new ClientData("A", "600123456", null, null, null));
    Job job =
        new Job(
            java.util.UUID.randomUUID(),
            owner,
            client,
            new JobData("t", null, null, null, Money.of("10"), null, null));
    Payment payment =
        new Payment(
            java.util.UUID.randomUUID(),
            owner,
            job,
            new PaymentData(Money.of("5"), DAY, PaymentKind.ADVANCE, "x"));

    payment.update(new PaymentData(Money.of("7.50"), DAY.plusDays(1), null, null));

    assertThat(payment.getJob()).isSameAs(job);
    assertThat(payment.getAmount()).isEqualByComparingTo("7.50");
    assertThat(payment.getPaidOn()).isEqualTo(DAY.plusDays(1));
    assertThat(payment.getKind()).isEqualTo(PaymentKind.PAYMENT);
    assertThat(payment.getNote()).isNull();
  }
}
