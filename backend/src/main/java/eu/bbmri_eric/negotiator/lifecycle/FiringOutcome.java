package eu.bbmri_eric.negotiator.lifecycle;

import java.util.Map;
import lombok.NonNull;

/**
 * What firing an Event at a Lifecycle came to: the Lifecycle moved, or the Evaluation Pipeline
 * refused the move.
 *
 * <p>A refusal is data, not an exception, so each caller decides what it answers. Anything that
 * keeps the move from being judged at all is an exception instead: see {@link
 * LifecycleEvents#fire}.
 */
public sealed interface FiringOutcome {

  /**
   * The move is committed: the Lifecycle is in {@code toState}, its Lifecycle Record is written,
   * the Transition's Actions have run and the state change is published.
   */
  record Moved(@NonNull String fromState, @NonNull String toState) implements FiringOutcome {}

  /**
   * The move was refused, and nothing was written, run or published.
   *
   * @param category which stage of the Evaluation Pipeline refused
   * @param reasonCode a stable key naming the specific refusal within that category, such as {@code
   *     REQUIRED_AUTHORITY_NOT_HELD}
   * @param details what a caller needs to explain the refusal, supplied by the refusing stage or
   *     Guard; never null, often empty
   */
  record Refused(
      @NonNull FailureCategory category, @NonNull String reasonCode, Map<String, Object> details)
      implements FiringOutcome {

    public Refused {
      details = Map.copyOf(details);
    }
  }
}
