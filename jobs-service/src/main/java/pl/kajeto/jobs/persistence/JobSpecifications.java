package pl.kajeto.jobs.persistence;

import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.lang.Nullable;
import pl.kajeto.jobs.domain.Client;
import pl.kajeto.jobs.domain.Job;
import pl.kajeto.jobs.domain.JobStatus;

/** The only place that builds job list queries; the owner is a mandatory argument. */
public final class JobSpecifications {

  private JobSpecifications() {}

  /**
   * Jobs of {@code ownerId} that are not deleted, optionally only in {@code status} and/or matching
   * {@code q}: a case-insensitive part of the job title or of the client's name. The client is
   * fetched in the same query, so a page of jobs costs one SELECT, not one per row.
   */
  public static Specification<Job> forOwner(
      UUID ownerId, @Nullable JobStatus status, @Nullable String q) {
    Objects.requireNonNull(ownerId, "ownerId");
    return (root, query, cb) -> {
      Join<Job, Client> client = clientJoin(root, query.getResultType());
      List<Predicate> all = new ArrayList<>();
      all.add(cb.equal(root.get("ownerId"), ownerId));
      all.add(cb.isNull(root.get("deletedAt")));
      if (status != null) {
        all.add(cb.equal(root.get("status"), status));
      }
      if (q != null && !q.isBlank()) {
        String pattern = LikePatterns.containsIgnoreCase(q.trim());
        all.add(
            cb.or(
                cb.like(cb.lower(root.get("title")), pattern, LikePatterns.ESCAPE),
                cb.like(cb.lower(client.get("name")), pattern, LikePatterns.ESCAPE)));
      }
      return cb.and(all.toArray(Predicate[]::new));
    };
  }

  /** A fetch join for the page query, a plain join for the count query (it cannot fetch). */
  @SuppressWarnings("unchecked")
  private static Join<Job, Client> clientJoin(
      jakarta.persistence.criteria.Root<Job> root, Class<?> resultType) {
    if (Long.class.equals(resultType) || long.class.equals(resultType)) {
      return root.join("client");
    }
    // Hibernate's fetch is also a join, so it can be filtered on
    Object fetch = root.fetch("client");
    return (Join<Job, Client>) fetch;
  }
}
