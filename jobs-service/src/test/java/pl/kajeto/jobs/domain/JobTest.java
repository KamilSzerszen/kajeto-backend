package pl.kajeto.jobs.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JobTest {

  private static final TenantId OWNER = new TenantId(UUID.randomUUID());

  private static Client client(String address) {
    return new Client(
        UUID.randomUUID(), OWNER, new ClientData("Jan Kowalski", "600123456", null, address, null));
  }

  private static JobData data(String address, String price, String deposit) {
    return new JobData("Bathroom", address, null, null, Money.of(price), Money.of(deposit), null);
  }

  @Test
  void newJobIsPlannedAndBelongsToTheOwner() {
    Job job = new Job(UUID.randomUUID(), OWNER, client(null), data(null, "6000", "2000"));

    assertThat(job.getStatus()).isEqualTo(JobStatus.PLANNED);
    assertThat(job.getOwnerId()).isEqualTo(OWNER.value());
  }

  @Test
  void emptyAddressIsCopiedFromTheClient() {
    Job job = new Job(UUID.randomUUID(), OWNER, client("ul. Długa 5"), data(null, "0", "0"));

    assertThat(job.getAddress()).isEqualTo("ul. Długa 5");
  }

  @Test
  void ownAddressWinsOverTheClients() {
    Job job =
        new Job(UUID.randomUUID(), OWNER, client("ul. Długa 5"), data("ul. Krótka 1", "0", "0"));

    assertThat(job.getAddress()).isEqualTo("ul. Krótka 1");
  }

  @Test
  void addressIsACopyLaterChangesOfTheClientDoNotRewriteTheJob() {
    Client client = client("ul. Długa 5");
    Job job = new Job(UUID.randomUUID(), OWNER, client, data(null, "0", "0"));

    client.update(new ClientData("Jan Kowalski", "600123456", null, "ul. Nowa 9", null));

    assertThat(job.getAddress()).isEqualTo("ul. Długa 5");
  }

  @Test
  void updateReplacesFieldsButNotTheStatus() {
    Job job = new Job(UUID.randomUUID(), OWNER, client(null), data(null, "6000", "2000"));
    job.changeStatus(JobStatus.IN_PROGRESS);
    Client other = client("ul. Inna 2");

    job.update(other, data(null, "7000", "0"));

    assertThat(job.getClient()).isSameAs(other);
    assertThat(job.getAgreedPrice()).isEqualByComparingTo("7000");
    assertThat(job.getAddress()).isEqualTo("ul. Inna 2");
    assertThat(job.getStatus()).isEqualTo(JobStatus.IN_PROGRESS);
  }

  @Test
  void allowedTransitionChangesTheStatus() {
    Job job = new Job(UUID.randomUUID(), OWNER, client(null), data(null, "0", "0"));

    job.changeStatus(JobStatus.IN_PROGRESS);
    job.changeStatus(JobStatus.DONE);
    job.changeStatus(JobStatus.IN_PROGRESS);

    assertThat(job.getStatus()).isEqualTo(JobStatus.IN_PROGRESS);
  }

  @Test
  void forbiddenTransitionIsAConflictAndKeepsTheStatus() {
    Job job = new Job(UUID.randomUUID(), OWNER, client(null), data(null, "0", "0"));

    assertThatThrownBy(() -> job.changeStatus(JobStatus.DONE))
        .isInstanceOf(ConflictException.class)
        .hasMessageContaining("PLANNED")
        .hasMessageContaining("DONE");
    assertThat(job.getStatus()).isEqualTo(JobStatus.PLANNED);
  }

  @Test
  void depositCountsAsPaidSoToPayIsPriceMinusDepositMinusPayments() {
    Job job = new Job(UUID.randomUUID(), OWNER, client(null), data(null, "6000", "2000"));

    assertThat(job.paidTotal(Money.zero())).isEqualByComparingTo("2000");
    assertThat(job.toPay(Money.zero())).isEqualByComparingTo("4000");
    assertThat(job.paidTotal(Money.of("1000"))).isEqualByComparingTo("3000");
    assertThat(job.toPay(Money.of("1000"))).isEqualByComparingTo("3000");
  }

  @Test
  void overpaymentShowsZeroToPayAndTheSurplusSeparately() {
    Job job = new Job(UUID.randomUUID(), OWNER, client(null), data(null, "1000", "0"));

    assertThat(job.toPay(Money.of("1200.50"))).isEqualByComparingTo("0");
    assertThat(job.overpaid(Money.of("1200.50"))).isEqualByComparingTo(new BigDecimal("200.50"));
  }

  @Test
  void exactPaymentOwesNothingAndHasNoSurplus() {
    Job job = new Job(UUID.randomUUID(), OWNER, client(null), data(null, "1000", "400"));

    assertThat(job.toPay(Money.of("600"))).isEqualByComparingTo("0");
    assertThat(job.overpaid(Money.of("600"))).isEqualByComparingTo("0");
  }

  @Test
  void underpaymentHasNoSurplus() {
    Job job = new Job(UUID.randomUUID(), OWNER, client(null), data(null, "1000", "400"));

    assertThat(job.overpaid(Money.of("100"))).isEqualByComparingTo("0");
    assertThat(job.toPay(Money.of("100"))).isEqualByComparingTo("500");
  }

  @Test
  void aFreshJobCountsOnlyTheDepositAsPaid() {
    Job job = new Job(UUID.randomUUID(), OWNER, client(null), data(null, "6000", "2000"));

    assertThat(job.paidTotal()).isEqualByComparingTo("2000");
    assertThat(job.toPay()).isEqualByComparingTo("4000");
    assertThat(job.overpaid()).isEqualByComparingTo("0");
  }

  @Test
  void jobWithoutPriceOwesNothing() {
    Job job = new Job(UUID.randomUUID(), OWNER, client(null), data(null, "0", "0"));

    assertThat(job.toPay(Money.zero())).isEqualByComparingTo("0");
  }
}
