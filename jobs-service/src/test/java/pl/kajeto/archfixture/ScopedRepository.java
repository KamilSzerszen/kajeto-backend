package pl.kajeto.archfixture;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import pl.kajeto.jobs.domain.Job;

/** Fixture for the ArchUnit rule tests; deliberately outside the application base package. */
public interface ScopedRepository extends JpaRepository<Job, UUID>, JpaSpecificationExecutor<Job> {

  Optional<Job> findByIdAndOwnerId(UUID id, UUID ownerId);
}
