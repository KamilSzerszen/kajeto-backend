package pl.kajeto.jobs.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.kajeto.jobs.domain.Client;
import pl.kajeto.jobs.domain.ConflictException;
import pl.kajeto.jobs.domain.Job;
import pl.kajeto.jobs.domain.JobData;
import pl.kajeto.jobs.domain.JobStatus;
import pl.kajeto.jobs.domain.ResourceNotFoundException;
import pl.kajeto.jobs.domain.TenantId;
import pl.kajeto.jobs.domain.TenantProvider;
import pl.kajeto.jobs.persistence.JobRepository;
import pl.kajeto.jobs.persistence.JobSpecifications;
import pl.kajeto.jobs.persistence.PaymentRepository;
import pl.kajeto.jobs.persistence.ShoppingItemRepository;

/**
 * Jobs of the current tenant. The owner always comes from {@link TenantProvider}. A job of someone
 * else, a deleted job and an unknown id all give {@code 404}; so does a job that points to a client
 * of someone else (the client lookup is owner-scoped too).
 */
@Service
public class JobService {

  /** Fields a list may be sorted by (everything else is rejected, not silently ignored). */
  static final Set<String> SORTABLE =
      Set.of("title", "status", "plannedStart", "plannedEnd", "createdAt", "updatedAt");

  private static final Sort DEFAULT_SORT =
      Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("id"));

  private final JobRepository repository;
  private final ClientService clientService;
  private final PaymentRepository paymentRepository;
  private final ShoppingItemRepository shoppingItemRepository;
  private final TenantProvider tenantProvider;
  private final Clock clock;

  public JobService(
      JobRepository repository,
      ClientService clientService,
      PaymentRepository paymentRepository,
      ShoppingItemRepository shoppingItemRepository,
      TenantProvider tenantProvider,
      Clock clock) {
    this.repository = repository;
    this.clientService = clientService;
    this.paymentRepository = paymentRepository;
    this.shoppingItemRepository = shoppingItemRepository;
    this.tenantProvider = tenantProvider;
    this.clock = clock;
  }

  /**
   * @param id chosen by the app (offline use), or {@code null} to let the server generate one
   * @throws ResourceNotFoundException when the client is not the caller's
   * @throws ConflictException when the id is already taken
   */
  @Transactional
  public Job create(UUID id, UUID clientId, JobData data) {
    TenantId owner = tenantProvider.currentTenant();
    Client client = clientService.get(clientId);
    Job job = new Job(id != null ? id : UUID.randomUUID(), owner, client, data);
    try {
      return repository.saveAndFlush(job);
    } catch (DataIntegrityViolationException e) {
      throw new ConflictException("A job with this id already exists");
    }
  }

  /** The tenant of the current request (used by the token check endpoint). */
  public TenantId currentOwner() {
    return tenantProvider.currentTenant();
  }

  @Transactional(readOnly = true)
  public Job get(UUID id) {
    return find(id);
  }

  /**
   * Replaces the editable fields; the status is changed only by {@link #changeStatus}.
   *
   * @throws ObjectOptimisticLockingFailureException (409) when the job changed in the meantime
   */
  @Transactional
  public Job update(UUID id, long expectedVersion, UUID clientId, JobData data) {
    Job job = find(id);
    checkVersion(job, expectedVersion);
    job.update(clientService.get(clientId), data);
    return repository.saveAndFlush(job);
  }

  /**
   * @throws ConflictException (409) when the transition is not allowed
   * @throws ObjectOptimisticLockingFailureException (409) when the job changed in the meantime
   */
  @Transactional
  public Job changeStatus(UUID id, long expectedVersion, JobStatus next) {
    Job job = find(id);
    checkVersion(job, expectedVersion);
    job.changeStatus(next);
    return repository.saveAndFlush(job);
  }

  /**
   * Soft delete: the rows stay, so that synchronization knows what disappeared. The job's payments
   * and shopping items go with it, in the same transaction (all of it or nothing).
   */
  @Transactional
  public void delete(UUID id) {
    Job job = find(id);
    Instant now = Instant.now(clock);
    job.markDeleted();
    repository.saveAndFlush(job);
    UUID owner = tenantProvider.currentTenant().value();
    paymentRepository.softDeleteByJob(id, owner, now);
    shoppingItemRepository.softDeleteByJob(id, owner, now);
  }

  @Transactional(readOnly = true)
  public Page<Job> search(JobStatus status, String q, Pageable pageable) {
    TenantId owner = tenantProvider.currentTenant();
    return repository.findAll(
        JobSpecifications.forOwner(owner.value(), status, q),
        PageableSupport.restrict(pageable, SORTABLE, DEFAULT_SORT));
  }

  private Job find(UUID id) {
    TenantId owner = tenantProvider.currentTenant();
    return repository
        .findByIdAndOwnerIdAndDeletedAtIsNull(id, owner.value())
        .orElseThrow(() -> new ResourceNotFoundException("Job not found"));
  }

  private static void checkVersion(Job job, long expectedVersion) {
    if (job.getVersion() == null || job.getVersion() != expectedVersion) {
      throw new ObjectOptimisticLockingFailureException(Job.class, job.getId());
    }
  }
}
