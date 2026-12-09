package eu.bbmri_eric.negotiator.lifecycle.firing;

import eu.bbmri_eric.negotiator.lifecycle.LifecycleRef;
import eu.bbmri_eric.negotiator.lifecycle.graph.EvaluationContext;
import eu.bbmri_eric.negotiator.negotiation.Negotiation;
import eu.bbmri_eric.negotiator.negotiation.NegotiationRepository;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The Orchestration Trigger: tries a Negotiation's System Events again from its current State, and
 * lets the Evaluation Pipeline decide whether one fires. Nothing configures which Event; whatever
 * the system may fire from here is tried.
 *
 * <p>Pulls for one Negotiation take turns: each holds a lock on the Negotiation's row until it
 * commits, so the next one judges the State the previous one left, and a Negotiation that already
 * concluded has no automatic conclusion left to fire.
 *
 * <p>It fires at most one System Event per pull, the first by name of those the pipeline lets
 * through, so a definition whose System Events lead into each other cannot loop.
 */
@Service
@RequiredArgsConstructor
class OrchestrationTrigger {

  private final NegotiationRepository negotiations;
  private final EventFiring firing;

  /**
   * Runs in a transaction of its own, so a failure here never undoes the write that pulled the
   * trigger.
   *
   * <p>A Negotiation with no Definition Version Pin or no State has no graph to judge against, so
   * nothing is tried. Such a Negotiation predates pinning, or has not been created through the
   * Lifecycle.
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void retrySystemEvents(String negotiationId) {
    Optional<Negotiation> negotiation = negotiations.findAndLockById(negotiationId);
    if (negotiation.isEmpty() || !negotiation.get().hasStartedLifecycle()) {
      return;
    }
    LifecycleRef lifecycle = LifecycleRef.negotiation(negotiationId);
    EvaluationContext.Caller system = EvaluationContext.Caller.system();
    firing.possibleEvents(lifecycle, system).stream()
        .sorted()
        .findFirst()
        .ifPresent(event -> firing.fire(lifecycle, event, system));
  }
}
