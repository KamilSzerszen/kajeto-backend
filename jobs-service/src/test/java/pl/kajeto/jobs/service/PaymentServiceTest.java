package pl.kajeto.jobs.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import pl.kajeto.jobs.domain.Client;
import pl.kajeto.jobs.domain.ClientData;
import pl.kajeto.jobs.domain.ConflictException;
import pl.kajeto.jobs.domain.InvalidRequestException;
import pl.kajeto.jobs.domain.Job;
import pl.kajeto.jobs.domain.JobData;
import pl.kajeto.jobs.domain.Money;
import pl.kajeto.jobs.domain.Payment;
import pl.kajeto.jobs.domain.PaymentData;
import pl.kajeto.jobs.domain.PaymentKind;
import pl.kajeto.jobs.domain.ResourceNotFoundException;
import pl.kajeto.jobs.domain.TenantId;
import pl.kajeto.jobs.domain.TenantProvider;
import pl.kajeto.jobs.persistence.PaymentRepository;
import pl.kajeto.jobs.service.PaymentService.PaymentInput;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

  private static final TenantId ME = new TenantId(UUID.randomUUID());
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);

  @Mock private PaymentRepository repository;
  @Mock private JobService jobService;
  @Mock private TenantProvider tenantProvider;

  private PaymentService service;
  private Job job;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(Instant.parse("2026-12-06T10:00:00Z"), ZoneId.of("Europe/Warsaw"));
    service = new PaymentService(repository, jobService, tenantProvider, clock);
    lenient().when(tenantProvider.currentTenant()).thenReturn(ME);
    Client client =
        new Client(UUID.randomUUID(), ME, new ClientData("A", "600123456", null, null, null));
    job =
        new Job(
            UUID.randomUUID(),
            ME,
            client,
            new JobData("t", null, null, null, Money.of("100"), null, null));
    lenient().when(jobService.get(job.getId())).thenReturn(job);
    lenient().when(repository.saveAndFlush(any(Payment.class))).thenAnswer(i -> i.getArgument(0));
  }

  private static PaymentInput input(String amount, LocalDate day) {
    return new PaymentInput(Money.of(amount), day, null, null);
  }

  private Payment stored(long version) {
    Payment payment =
        new Payment(
            UUID.randomUUID(),
            ME,
            job,
            new PaymentData(Money.of("10"), TODAY, PaymentKind.PAYMENT, null));
    org.springframework.test.util.ReflectionTestUtils.setField(payment, "version", version);
    return payment;
  }

  @Test
  void createUsesTheCallerAsOwnerAndTodayAsTheDefaultDate() {
    Payment created = service.create(null, job.getId(), input("25.50", null));

    assertThat(created.getOwnerId()).isEqualTo(ME.value());
    assertThat(created.getJob()).isSameAs(job);
    assertThat(created.getPaidOn()).isEqualTo(TODAY);
    assertThat(created.getAmount()).isEqualByComparingTo(new BigDecimal("25.50"));
    assertThat(created.getId()).isNotNull();
  }

  @Test
  void createKeepsTheIdChosenByTheApp() {
    UUID id = UUID.randomUUID();

    assertThat(service.create(id, job.getId(), input("1", TODAY)).getId()).isEqualTo(id);
  }

  @Test
  void aDateInTheFutureIsRejectedButTodayIsFine() {
    assertThatThrownBy(() -> service.create(null, job.getId(), input("1", TODAY.plusDays(1))))
        .isInstanceOf(InvalidRequestException.class);
    assertThat(service.create(null, job.getId(), input("1", TODAY)).getPaidOn()).isEqualTo(TODAY);
  }

  @Test
  void aJobOfSomeoneElseGivesNotFound() {
    UUID foreign = UUID.randomUUID();
    when(jobService.get(foreign)).thenThrow(new ResourceNotFoundException("Job not found"));

    assertThatThrownBy(() -> service.create(null, foreign, input("1", null)))
        .isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> service.listForJob(foreign))
        .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  void aTakenIdGivesConflict() {
    when(repository.saveAndFlush(any(Payment.class)))
        .thenThrow(new DataIntegrityViolationException("duplicate"));

    assertThatThrownBy(() -> service.create(UUID.randomUUID(), job.getId(), input("1", null)))
        .isInstanceOf(ConflictException.class);
  }

  @Test
  void getAndDeleteAreScopedToTheOwner() {
    Payment payment = stored(0);
    UUID id = payment.getId();
    when(repository.findByIdAndOwnerIdAndDeletedAtIsNull(id, ME.value()))
        .thenReturn(Optional.of(payment));

    assertThat(service.get(id)).isSameAs(payment);
    service.delete(id);

    assertThat(payment.isDeleted()).isTrue();
    verify(repository).saveAndFlush(payment);
  }

  @Test
  void anUnknownPaymentGivesNotFound() {
    UUID id = UUID.randomUUID();
    when(repository.findByIdAndOwnerIdAndDeletedAtIsNull(id, ME.value()))
        .thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.get(id)).isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> service.delete(id)).isInstanceOf(ResourceNotFoundException.class);
    assertThatThrownBy(() -> service.update(id, 0, input("1", null)))
        .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  void updateReplacesTheFieldsWhenTheVersionMatches() {
    Payment payment = stored(3);
    when(repository.findByIdAndOwnerIdAndDeletedAtIsNull(payment.getId(), ME.value()))
        .thenReturn(Optional.of(payment));

    Payment updated = service.update(payment.getId(), 3, input("99", TODAY));

    assertThat(updated.getAmount()).isEqualByComparingTo("99");
  }

  @Test
  void updateWithAStaleVersionGivesAnOptimisticLockError() {
    Payment payment = stored(3);
    when(repository.findByIdAndOwnerIdAndDeletedAtIsNull(payment.getId(), ME.value()))
        .thenReturn(Optional.of(payment));

    assertThatThrownBy(() -> service.update(payment.getId(), 2, input("99", TODAY)))
        .isInstanceOf(ObjectOptimisticLockingFailureException.class);
  }

  @Test
  void listChecksTheJobAndAsksForTheOwnersRows() {
    Payment payment = stored(0);
    when(repository.findByJobIdAndOwnerIdAndDeletedAtIsNullOrderByPaidOnAscCreatedAtAsc(
            job.getId(), ME.value()))
        .thenReturn(List.of(payment));

    assertThat(service.listForJob(job.getId())).containsExactly(payment);
  }

  @Test
  void summaryWrapsTheRowOfTheOwner() {
    PaymentRepository.ToCollectRow row =
        new PaymentRepository.ToCollectRow() {
          @Override
          public BigDecimal getToCollect() {
            return new BigDecimal("1234.5");
          }

          @Override
          public long getClientsCount() {
            return 3;
          }
        };
    when(repository.toCollect(ME.value())).thenReturn(row);

    PaymentService.Summary summary = service.summary();

    assertThat(summary.toCollect().amount()).isEqualByComparingTo("1234.50");
    assertThat(summary.clientsCount()).isEqualTo(3);
  }
}
