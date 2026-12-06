package pl.kajeto.jobs.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import pl.kajeto.jobs.domain.ShoppingItem;

/**
 * Lookups always carry the owner. Lists across jobs go through {@link
 * ShoppingItemSpecifications#openForOwner}, which cannot be built without one.
 */
public interface ShoppingItemRepository
    extends JpaRepository<ShoppingItem, UUID>, JpaSpecificationExecutor<ShoppingItem> {

  Optional<ShoppingItem> findByIdAndOwnerIdAndDeletedAtIsNull(UUID id, UUID ownerId);

  /** The list of one job: what is still to buy first, then by creation. */
  List<ShoppingItem> findByJobIdAndOwnerIdAndDeletedAtIsNullOrderByBoughtAscCreatedAtAscIdAsc(
      UUID jobId, UUID ownerId);

  /**
   * Soft-deletes every shopping item of a job that is going away. One statement, owner-scoped;
   * version and updated_at change like on any other write, so synchronization notices.
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "UPDATE ShoppingItem e SET e.deletedAt = :now, e.updatedAt = :now, e.version = e.version + 1"
          + " WHERE e.job.id = :jobId AND e.ownerId = :ownerId AND e.deletedAt IS NULL")
  int softDeleteByJob(
      @Param("jobId") UUID jobId, @Param("ownerId") UUID ownerId, @Param("now") Instant now);
}
