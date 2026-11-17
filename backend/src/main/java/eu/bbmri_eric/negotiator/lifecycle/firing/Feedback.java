package eu.bbmri_eric.negotiator.lifecycle.firing;

import eu.bbmri_eric.negotiator.common.AuthenticatedUserContext;
import eu.bbmri_eric.negotiator.negotiation.state_machine.resource.ResourceStateChangeEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Feedback: after a Resource State write commits, pulls the {@link OrchestrationTrigger} for its
 * Negotiation, so a Negotiation whose Resources have all finished can conclude by itself.
 *
 * <p>It hears every {@link ResourceStateChangeEvent}: a move through Event Firing and an Override
 * alike. It names no Event; the Negotiation's own definition says what the system may fire.
 *
 * <p>It runs as the system user, so the Negotiation's Lifecycle Record is attributed to the system,
 * not to whoever moved the Resource.
 */
@Component
@RequiredArgsConstructor
class Feedback {

  private final OrchestrationTrigger trigger;
  private final AuthenticatedUserContext userContext;

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onResourceStateChange(ResourceStateChangeEvent event) {
    userContext.runAsSystemUser(() -> trigger.retrySystemEvents(event.getNegotiationId()));
  }
}
