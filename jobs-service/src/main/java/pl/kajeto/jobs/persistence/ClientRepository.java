package pl.kajeto.jobs.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import pl.kajeto.jobs.domain.Client;

/**
 * Lookups always carry the owner. Lists go through {@link ClientSpecifications#forOwner}, which
 * cannot be built without one.
 */
public interface ClientRepository
    extends JpaRepository<Client, UUID>, JpaSpecificationExecutor<Client> {

  Optional<Client> findByIdAndOwnerIdAndDeletedAtIsNull(UUID id, UUID ownerId);
}
