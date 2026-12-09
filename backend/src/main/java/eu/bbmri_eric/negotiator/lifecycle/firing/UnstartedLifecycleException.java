package eu.bbmri_eric.negotiator.lifecycle.firing;

/**
 * A Resource Lifecycle was asked to move before it started: its link carries no Definition Version
 * Pin.
 *
 * <p>This is not a refusal. With no graph the Evaluation Pipeline cannot run, so there is no
 * Failure Category to report, and {@code NO_TRANSITION} would blame the caller's Event for a
 * problem in the row.
 *
 * <p>Only a missing pin makes a Lifecycle unstarted. Spawn writes the pin and the first State
 * together, so a pinned link in no State, or a Negotiation in no State, is broken data and fails
 * with an {@link IllegalStateException} instead.
 */
public class UnstartedLifecycleException extends RuntimeException {

  UnstartedLifecycleException(String message) {
    super(message);
  }
}
