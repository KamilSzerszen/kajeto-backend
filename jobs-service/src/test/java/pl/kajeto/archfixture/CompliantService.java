package pl.kajeto.archfixture;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import pl.kajeto.jobs.domain.Job;

/** Fixture: always scopes by owner. The rule must accept it. */
public class CompliantService {

  private final ScopedRepository repository;

  public CompliantService(ScopedRepository repository) {
    this.repository = repository;
  }

  public Job load(UUID id, UUID ownerId) {
    return repository.findByIdAndOwnerId(id, ownerId).orElseThrow();
  }

  /** The specification is expected to come from an owner-scoped factory. */
  public Page<Job> search(Specification<Job> scopedToOwner, Pageable pageable) {
    return repository.findAll(scopedToOwner, pageable);
  }
}
