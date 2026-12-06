package pl.kajeto.jobs.service;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.kajeto.jobs.domain.ConflictException;
import pl.kajeto.jobs.domain.Job;
import pl.kajeto.jobs.domain.ResourceNotFoundException;
import pl.kajeto.jobs.domain.ShoppingItem;
import pl.kajeto.jobs.domain.ShoppingItemData;
import pl.kajeto.jobs.domain.TenantId;
import pl.kajeto.jobs.domain.TenantProvider;
import pl.kajeto.jobs.persistence.ShoppingItemRepository;
import pl.kajeto.jobs.persistence.ShoppingItemSpecifications;

/**
 * Shopping items of the current tenant. The owner always comes from {@link TenantProvider}. An item
 * of someone else, a deleted item and an item that points to a job of someone else all give {@code
 * 404} (the job lookup is owner-scoped too).
 */
@Service
public class ShoppingItemService {

  /** Fields the "in the shop" list may be sorted by. */
  static final Set<String> SORTABLE = Set.of("name", "store", "createdAt", "updatedAt");

  private static final Sort DEFAULT_SORT =
      Sort.by("store", "name").and(Sort.by("createdAt")).and(Sort.by("id"));

  private final ShoppingItemRepository repository;
  private final JobService jobService;
  private final TenantProvider tenantProvider;

  public ShoppingItemService(
      ShoppingItemRepository repository, JobService jobService, TenantProvider tenantProvider) {
    this.repository = repository;
    this.jobService = jobService;
    this.tenantProvider = tenantProvider;
  }

  /**
   * @param id chosen by the app (offline use), or {@code null} to let the server generate one
   * @param jobId optional; when given it must be a job of the caller
   * @throws ResourceNotFoundException when the job is not the caller's
   * @throws ConflictException when the id is already taken
   */
  @Transactional
  public ShoppingItem create(UUID id, UUID jobId, ShoppingItemData data) {
    TenantId owner = tenantProvider.currentTenant();
    ShoppingItem item =
        new ShoppingItem(id != null ? id : UUID.randomUUID(), owner, optionalJob(jobId), data);
    try {
      return repository.saveAndFlush(item);
    } catch (DataIntegrityViolationException e) {
      throw new ConflictException("A shopping item with this id already exists");
    }
  }

  @Transactional(readOnly = true)
  public ShoppingItem get(UUID id) {
    return find(id);
  }

  /** The list of one job, not bought first. */
  @Transactional(readOnly = true)
  public List<ShoppingItem> listForJob(UUID jobId) {
    TenantId owner = tenantProvider.currentTenant();
    jobService.get(jobId); // 404 for a job of someone else, instead of an empty list
    return repository.findByJobIdAndOwnerIdAndDeletedAtIsNullOrderByBoughtAscCreatedAtAscIdAsc(
        jobId, owner.value());
  }

  /** Everything not bought yet, over all jobs, optionally for one store. */
  @Transactional(readOnly = true)
  public Page<ShoppingItem> searchOpen(String store, Pageable pageable) {
    TenantId owner = tenantProvider.currentTenant();
    return repository.findAll(
        ShoppingItemSpecifications.openForOwner(owner.value(), store),
        PageableSupport.restrict(pageable, SORTABLE, DEFAULT_SORT));
  }

  /**
   * @throws ObjectOptimisticLockingFailureException (409) when the item changed in the meantime
   */
  @Transactional
  public ShoppingItem update(UUID id, long expectedVersion, UUID jobId, ShoppingItemData data) {
    ShoppingItem item = find(id);
    checkVersion(item, expectedVersion);
    item.update(optionalJob(jobId), data);
    return repository.saveAndFlush(item);
  }

  /**
   * @throws ObjectOptimisticLockingFailureException (409) when the item changed in the meantime
   */
  @Transactional
  public ShoppingItem setBought(UUID id, long expectedVersion, boolean bought) {
    ShoppingItem item = find(id);
    checkVersion(item, expectedVersion);
    item.markBought(bought);
    return repository.saveAndFlush(item);
  }

  /** Soft delete: the row stays, so that synchronization knows what disappeared. */
  @Transactional
  public void delete(UUID id) {
    ShoppingItem item = find(id);
    item.markDeleted();
    repository.saveAndFlush(item);
  }

  private Job optionalJob(UUID jobId) {
    return jobId == null ? null : jobService.get(jobId);
  }

  private ShoppingItem find(UUID id) {
    TenantId owner = tenantProvider.currentTenant();
    return repository
        .findByIdAndOwnerIdAndDeletedAtIsNull(id, owner.value())
        .orElseThrow(() -> new ResourceNotFoundException("Shopping item not found"));
  }

  private static void checkVersion(ShoppingItem item, long expectedVersion) {
    if (item.getVersion() == null || item.getVersion() != expectedVersion) {
      throw new ObjectOptimisticLockingFailureException(ShoppingItem.class, item.getId());
    }
  }
}
