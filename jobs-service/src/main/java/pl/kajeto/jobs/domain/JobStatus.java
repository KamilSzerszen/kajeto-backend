package pl.kajeto.jobs.domain;

import java.util.EnumSet;
import java.util.Set;

/**
 * Where a job is in its life. Only the transitions below are allowed:
 *
 * <pre>
 * PLANNED     -> IN_PROGRESS, CANCELLED
 * IN_PROGRESS -> DONE, CANCELLED, PLANNED   (PLANNED = put on hold)
 * DONE        -> IN_PROGRESS                (fixes after hand-over)
 * CANCELLED   -> PLANNED                    (restored)
 * </pre>
 */
public enum JobStatus {
  PLANNED,
  IN_PROGRESS,
  DONE,
  CANCELLED;

  public Set<JobStatus> allowedNext() {
    return switch (this) {
      case PLANNED -> EnumSet.of(IN_PROGRESS, CANCELLED);
      case IN_PROGRESS -> EnumSet.of(DONE, CANCELLED, PLANNED);
      case DONE -> EnumSet.of(IN_PROGRESS);
      case CANCELLED -> EnumSet.of(PLANNED);
    };
  }

  public boolean canMoveTo(JobStatus next) {
    return allowedNext().contains(next);
  }
}
