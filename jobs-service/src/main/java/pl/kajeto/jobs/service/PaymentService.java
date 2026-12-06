package pl.kajeto.jobs.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.kajeto.jobs.domain.ConflictException;
import pl.kajeto.jobs.domain.InvalidRequestException;
import pl.kajeto.jobs.domain.Job;
import pl.kajeto.jobs.domain.Money;
import pl.kajeto.jobs.domain.Payment;
import pl.kajeto.jobs.domain.PaymentData;
import pl.kajeto.jobs.domain.ResourceNotFoundException;
import pl.kajeto.jobs.domain.TenantId;
import pl.kajeto.jobs.domain.TenantProvider;
import pl.kajeto.jobs.persistence.PaymentRepository;

/**
 * Payments of the current tenant. The owner always comes from {@link TenantProvider}. A payment of
 * someone else, a deleted payment, and a payment for a job of someone else all give {@code 404}
 * (the job lookup is owner-scoped too).
 */
@Service
public class PaymentService {

  private final PaymentRepository repository;
  private final JobService jobService;
  private final TenantProvider tenantProvider;
  private final Clock clock;

  public PaymentService(
      PaymentRepository repository,
      JobService jobService,
      TenantProvider tenantProvider,
      Clock clock) {
    this.repository = repository;
    this.jobService = jobService;
    this.tenantProvider = tenantProvider;
    this.clock = clock;
  }

  /** What is still owed, and by how many clients (the "To collect" tile). */
  public record Summary(Money toCollect, long clientsCount) {}

  /**
   * @param id chosen by the app (offline use), or {@code null} to let the server generate one
   * @param paidOn the day of the payment; {@code null} means today
   * @throws ResourceNotFoundException when the job is not the caller's
   * @throws ConflictException when the id is already taken
   * @throws InvalidRequestException when the date is in the future
   */
  @Transactional
  public Payment create(UUID id, UUID jobId, PaymentInput input) {
    TenantId owner = tenantProvider.currentTenant();
    Job job = jobService.get(jobId);
    Payment payment =
        new Payment(id != null ? id : UUID.randomUUID(), owner, job, input.toData(today()));
    try {
      return repository.saveAndFlush(payment);
    } catch (DataIntegrityViolationException e) {
      throw new ConflictException("A payment with this id already exists");
    }
  }

  @Transactional(readOnly = true)
  public Payment get(UUID id) {
    return find(id);
  }

  @Transactional(readOnly = true)
  public List<Payment> listForJob(UUID jobId) {
    TenantId owner = tenantProvider.currentTenant();
    jobService.get(jobId); // 404 for a job of someone else, instead of an empty list
    return repository.findByJobIdAndOwnerIdAndDeletedAtIsNullOrderByPaidOnAscCreatedAtAsc(
        jobId, owner.value());
  }

  /**
   * @throws ObjectOptimisticLockingFailureException (409) when the payment changed in the meantime
   */
  @Transactional
  public Payment update(UUID id, long expectedVersion, PaymentInput input) {
    Payment payment = find(id);
    if (payment.getVersion() == null || payment.getVersion() != expectedVersion) {
      throw new ObjectOptimisticLockingFailureException(Payment.class, id);
    }
    payment.update(input.toData(today()));
    return repository.saveAndFlush(payment);
  }

  /** Soft delete: the row stays, so that synchronization knows what disappeared. */
  @Transactional
  public void delete(UUID id) {
    Payment payment = find(id);
    payment.markDeleted();
    repository.saveAndFlush(payment);
  }

  @Transactional(readOnly = true)
  public Summary summary() {
    TenantId owner = tenantProvider.currentTenant();
    PaymentRepository.ToCollectRow row = repository.toCollect(owner.value());
    return new Summary(new Money(row.getToCollect()), row.getClientsCount());
  }

  private Payment find(UUID id) {
    TenantId owner = tenantProvider.currentTenant();
    return repository
        .findByIdAndOwnerIdAndDeletedAtIsNull(id, owner.value())
        .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
  }

  private LocalDate today() {
    return LocalDate.now(clock);
  }

  /** The fields a caller may set; the date is optional and checked against today. */
  public record PaymentInput(
      Money amount, LocalDate paidOn, pl.kajeto.jobs.domain.PaymentKind kind, String note) {

    PaymentData toData(LocalDate today) {
      LocalDate day = paidOn == null ? today : paidOn;
      if (day.isAfter(today)) {
        throw new InvalidRequestException("The date of a payment must not be in the future");
      }
      return new PaymentData(amount, day, kind, note);
    }
  }
}
