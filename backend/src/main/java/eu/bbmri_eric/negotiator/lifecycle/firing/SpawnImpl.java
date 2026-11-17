package eu.bbmri_eric.negotiator.lifecycle.firing;

import eu.bbmri_eric.negotiator.common.AuthenticatedUserContext;
import eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException;
import eu.bbmri_eric.negotiator.governance.resource.Resource;
import eu.bbmri_eric.negotiator.lifecycle.Spawn;
import eu.bbmri_eric.negotiator.lifecycle.WellKnownResourceStates;
import eu.bbmri_eric.negotiator.lifecycle.definition.LifecycleDefinitions;
import eu.bbmri_eric.negotiator.lifecycle.graph.CompiledGraph;
import eu.bbmri_eric.negotiator.negotiation.Negotiation;
import eu.bbmri_eric.negotiator.negotiation.NegotiationRepository;
import eu.bbmri_eric.negotiator.user.Person;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Writes the pins and States Spawn sets, through the Negotiation, so the State and its Lifecycle
 * Record are written by the same call as on every other path.
 *
 * <p>When it wrote a pin or a State, it pulls the {@link OrchestrationTrigger} for the Negotiation
 * after they commit, as the system, like Feedback does. A Resource that finished before Spawn pinned
 * it counted as unfinished until now, so its pin may be the last thing the Negotiation's automatic
 * conclusion waited for. A Spawn that wrote nothing changed nothing the conclusion depends on, so it
 * pulls nothing.
 *
 * <p>The method is public because Spring's transaction proxy silently ignores package-private
 * methods.
 */
@Service
@RequiredArgsConstructor
class SpawnImpl implements Spawn {

  private final NegotiationRepository negotiations;
  private final LifecycleDefinitions definitions;
  private final OrchestrationTrigger trigger;
  private final AuthenticatedUserContext userContext;

  @Override
  @Transactional
  public Started startResourceLifecycles(String negotiationId) {
    Negotiation negotiation =
        negotiations
            .findById(negotiationId)
            .orElseThrow(() -> new EntityNotFoundException(negotiationId));
    boolean pinned = pinUnpinnedResources(negotiation);
    Set<String> started = new HashSet<>();
    Set<Long> contacted = new HashSet<>();
    for (Resource resource : negotiation.getResources()) {
      String resourceId = resource.getSourceId();
      if (negotiation.getCurrentStateForResource(resourceId) != null) {
        continue;
      }
      negotiation.setStateForResource(resourceId, startStateOf(negotiation, resource));
      started.add(resourceId);
      resource.getRepresentatives().stream()
          .map(Person::getId)
          .filter(Objects::nonNull)
          .forEach(contacted::add);
    }
    if (pinned || !started.isEmpty()) {
      pullTheTriggerAfterCommit(negotiationId);
    }
    return new Started(started, contacted);
  }

  private void pullTheTriggerAfterCommit(String negotiationId) {
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            userContext.runAsSystemUser(() -> trigger.retrySystemEvents(negotiationId));
          }
        });
  }

  /**
   * The Well-known State that says whether a representative was reached, or the pinned definition's
   * initial State when it does not declare that one. A Resource with no pin is started at the
   * Well-known State, as before pinning existed.
   */
  private String startStateOf(Negotiation negotiation, Resource resource) {
    String wellKnown =
        resource.getRepresentatives().isEmpty()
            ? WellKnownResourceStates.REPRESENTATIVE_UNREACHABLE
            : WellKnownResourceStates.REPRESENTATIVE_CONTACTED;
    Long pin = negotiation.getLifecycleDefinitionIdForResource(resource.getSourceId());
    if (pin == null) {
      return wellKnown;
    }
    CompiledGraph graph = definitions.graphFor(pin);
    return graph.declaresState(wellKnown) ? wellKnown : graph.initialState();
  }

  /**
   * Resolves once, before anything is written, and only when some Resource needs a pin, so a
   * Negotiation whose Resources are all pinned never depends on resolution succeeding. Answers
   * whether it pinned anything.
   */
  private boolean pinUnpinnedResources(Negotiation negotiation) {
    if (negotiation.getLifecycleDefinitionId() == null) {
      return false;
    }
    List<String> unpinned =
        negotiation.getResources().stream()
            .map(Resource::getSourceId)
            .filter(id -> negotiation.getLifecycleDefinitionIdForResource(id) == null)
            .toList();
    if (unpinned.isEmpty()) {
      return false;
    }
    long version = definitions.resolveForResource();
    unpinned.forEach(id -> negotiation.pinResource(id, version));
    return true;
  }
}
