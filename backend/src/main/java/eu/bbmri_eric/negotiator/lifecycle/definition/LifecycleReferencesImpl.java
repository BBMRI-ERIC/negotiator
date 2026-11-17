package eu.bbmri_eric.negotiator.lifecycle.definition;

import eu.bbmri_eric.negotiator.lifecycle.LifecycleReferences;
import eu.bbmri_eric.negotiator.lifecycle.graph.InvalidGraphException;
import org.springframework.stereotype.Service;

/**
 * Answers from the State rows and Definition Resolution alone. It never compiles a graph, so it
 * needs neither catalogue, and the services that write Lifecycle Records can depend on it without
 * closing a loop through the Actions that call them.
 */
@Service
class LifecycleReferencesImpl implements LifecycleReferences {

  private final DefinitionResolver resolution;
  private final StateRepository states;

  LifecycleReferencesImpl(DefinitionResolver resolution, StateRepository states) {
    this.resolution = resolution;
    this.states = states;
  }

  @Override
  public long pinForNewNegotiation() {
    return resolution.resolveForNegotiation();
  }

  @Override
  public long pinForNewResourceLink() {
    return resolution.resolveForResource();
  }

  @Override
  public long stateId(long definitionVersionId, String stateName) {
    return states
        .findByLifecycleDefinitionIdAndName(definitionVersionId, stateName)
        .map(State::getId)
        .orElseThrow(
            () ->
                new InvalidGraphException(
                    "Definition Version %d declares no State named %s"
                        .formatted(definitionVersionId, stateName)));
  }

  @Override
  public long stateIdInActiveResourceVersion(String stateName) {
    return stateId(resolution.resolveForResource(), stateName);
  }

  @Override
  public NamedState state(long stateId) {
    return states
        .findById(stateId)
        .map(state -> new NamedState(state.getName(), state.getLabel()))
        .orElseThrow(() -> new InvalidGraphException("No State has id %d".formatted(stateId)));
  }
}
