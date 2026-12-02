package pl.kajeto.jobs.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import pl.kajeto.jobs.domain.Job;

/**
 * Lookups always carry the owner. Lists go through {@link JobSpecifications#forOwner}, which cannot
 * be built without one.
 */
public interface JobRepository extends JpaRepository<Job, UUID>, JpaSpecificationExecutor<Job> {

  /** The client is loaded together with the job: responses show its name. */
  @EntityGraph(attributePaths = "client")
  Optional<Job> findByIdAndOwnerIdAndDeletedAtIsNull(UUID id, UUID ownerId);

  /** Does the client still have jobs (not deleted)? Then it must not be deleted either. */
  boolean existsByClientIdAndOwnerIdAndDeletedAtIsNull(UUID clientId, UUID ownerId);
}
