package pl.kajeto.jobs.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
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
}
