package pl.kajeto.jobs.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static pl.kajeto.jobs.domain.JobStatus.CANCELLED;
import static pl.kajeto.jobs.domain.JobStatus.DONE;
import static pl.kajeto.jobs.domain.JobStatus.IN_PROGRESS;
import static pl.kajeto.jobs.domain.JobStatus.PLANNED;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** All 16 pairs: exactly the documented transitions are allowed, nothing else. */
class JobStatusTest {

  private static final Map<JobStatus, Set<JobStatus>> ALLOWED =
      Map.of(
          PLANNED, Set.of(IN_PROGRESS, CANCELLED),
          IN_PROGRESS, Set.of(DONE, CANCELLED, PLANNED),
          DONE, Set.of(IN_PROGRESS),
          CANCELLED, Set.of(PLANNED));

  @Test
  void everyPairIsAllowedExactlyWhenDocumented() {
    for (JobStatus from : JobStatus.values()) {
      for (JobStatus to : JobStatus.values()) {
        assertThat(from.canMoveTo(to))
            .as("%s -> %s", from, to)
            .isEqualTo(ALLOWED.get(from).contains(to));
      }
    }
  }

  @Test
  void aStatusCannotMoveToItself() {
    for (JobStatus status : JobStatus.values()) {
      assertThat(status.canMoveTo(status)).isFalse();
    }
  }
}
