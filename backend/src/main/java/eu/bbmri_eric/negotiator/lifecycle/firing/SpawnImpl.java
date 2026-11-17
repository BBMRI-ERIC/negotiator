package eu.bbmri_eric.negotiator.lifecycle.firing;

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

/**
 * Writes the pins and States Spawn sets, through the Negotiation, so the State and its Lifecycle
 * Record are written by the same call as on every other path.
 *
 * <p>The method is public because Spring's transaction proxy silently ignores package-private
 * methods.
 */
@Service
@RequiredArgsConstructor
class SpawnImpl implements Spawn {

  private final NegotiationRepository negotiations;
  private final LifecycleDefinitions definitions;

  @Override
  @Transactional
  public Started startResourceLifecycles(String negotiationId) {
    Negotiation negotiation =
        negotiations
            .findById(negotiationId)
            .orElseThrow(() -> new EntityNotFoundException(negotiationId));
    pinUnpinnedResources(negotiation);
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
    return new Started(started, contacted);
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
   * Negotiation whose Resources are all pinned never depends on resolution succeeding.
   */
  private void pinUnpinnedResources(Negotiation negotiation) {
    if (negotiation.getLifecycleDefinitionId() == null) {
      return;
    }
    List<String> unpinned =
        negotiation.getResources().stream()
            .map(Resource::getSourceId)
            .filter(id -> negotiation.getLifecycleDefinitionIdForResource(id) == null)
            .toList();
    if (unpinned.isEmpty()) {
      return;
    }
    long version = definitions.resolveForResource();
    unpinned.forEach(id -> negotiation.pinResource(id, version));
  }
}
