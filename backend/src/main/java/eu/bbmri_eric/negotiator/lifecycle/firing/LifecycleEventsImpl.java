package eu.bbmri_eric.negotiator.lifecycle.firing;

import eu.bbmri_eric.negotiator.common.AuthenticatedUserContext;
import eu.bbmri_eric.negotiator.lifecycle.FiringOutcome;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleEvents;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleRef;
import eu.bbmri_eric.negotiator.lifecycle.evaluation.EvaluationOutcome;
import eu.bbmri_eric.negotiator.lifecycle.graph.EvaluationContext;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

/**
 * Builds the Caller from the security context and hands the rest to {@link EventFiring}, which owns
 * the transaction, the judgement and the commit.
 *
 * <p>Code inside the Lifecycle that fires as the system, such as the Orchestration Trigger, calls
 * {@link EventFiring} directly.
 */
@Service
@RequiredArgsConstructor
class LifecycleEventsImpl implements LifecycleEvents {

  private final EventFiring firing;

  @Override
  public FiringOutcome fire(LifecycleRef lifecycle, String event) {
    return fire(lifecycle, event, null);
  }

  @Override
  public FiringOutcome fire(LifecycleRef lifecycle, String event, @Nullable String postId) {
    return switch (firing.fire(lifecycle, event, signedInPerson(), postId)) {
      case EvaluationOutcome.Permitted permitted ->
          new FiringOutcome.Moved(
              permitted.transition().fromState(), permitted.transition().toState());
      case EvaluationOutcome.Refused refused ->
          new FiringOutcome.Refused(refused.category(), refused.reasonCode(), refused.details());
    };
  }

  @Override
  public Set<String> possibleEvents(LifecycleRef lifecycle) {
    return firing.possibleEvents(lifecycle, signedInPerson());
  }

  @Override
  public Set<String> possibleEventsIfRequirementsMet(LifecycleRef lifecycle) {
    return firing.possibleEventsIfRequirementsMet(lifecycle, signedInPerson());
  }

  /** Reads no person: the Override judges nothing. */
  @Override
  public void override(LifecycleRef.ResourceLifecycle lifecycle, String toState) {
    firing.override(lifecycle, toState);
  }

  /**
   * The person id comes first: it throws {@code AuthenticationCredentialsNotFoundException} when no
   * person is signed in, before the roles are read from an authentication that may be absent.
   */
  private static EvaluationContext.Caller signedInPerson() {
    long personId = AuthenticatedUserContext.getCurrentlyAuthenticatedUserInternalId();
    return EvaluationContext.Caller.person(
        personId, Set.copyOf(AuthenticatedUserContext.getRoles()));
  }
}
