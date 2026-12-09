package eu.bbmri_eric.negotiator.lifecycle.firing;

import eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleRef;
import eu.bbmri_eric.negotiator.lifecycle.UnstartedLifecycleException;
import eu.bbmri_eric.negotiator.lifecycle.definition.LifecycleDefinitions;
import eu.bbmri_eric.negotiator.lifecycle.graph.CompiledGraph;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Reads the pin the way Event Firing does, through {@link LifecycleContextAssembler}, and the rows
 * of the pinned version through {@link LifecycleDefinitions}. Transitions come from the Compiled
 * Graph, the one place that holds them by name.
 */
@Service
class LifecycleDescriptionsImpl implements LifecycleDescriptions {

  private final LifecycleContextAssembler assembler;
  private final LifecycleDefinitions definitions;
  private final TransactionTemplate readOnly;

  LifecycleDescriptionsImpl(
      LifecycleContextAssembler assembler,
      LifecycleDefinitions definitions,
      PlatformTransactionManager transactionManager) {
    this.assembler = assembler;
    this.definitions = definitions;
    this.readOnly = new TransactionTemplate(transactionManager);
    this.readOnly.setReadOnly(true);
  }

  @Override
  public PinnedVersion pinnedVersion(LifecycleRef lifecycle) {
    return new LazilyPinnedVersion(lifecycle);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Description> eventPinnedOrActive(LifecycleRef lifecycle, String event) {
    long version;
    try {
      version = assembler.pinOf(lifecycle);
    } catch (UnstartedLifecycleException | EntityNotFoundException e) {
      version =
          switch (lifecycle) {
            case LifecycleRef.NegotiationLifecycle n -> definitions.resolveForNegotiation();
            case LifecycleRef.ResourceLifecycle r -> definitions.resolveForResource();
          };
    }
    return definitions.event(version, event);
  }

  @Override
  public boolean isNegotiationStateName(String name) {
    return definitions.anyNegotiationVersionDeclaresState(name);
  }

  @Override
  public DefinitionDescription activeResourceDefinition() {
    long version = definitions.resolveForResource();
    CompiledGraph graph = definitions.graphFor(version);
    List<TransitionDescription> transitions =
        graph.states().stream()
            .flatMap(state -> graph.transitionsFrom(state).stream())
            .map(t -> new TransitionDescription(t.fromState(), t.event(), t.toState()))
            .toList();
    return new DefinitionDescription(
        graph.initialState(), definitions.states(version), transitions);
  }

  /**
   * Reads the pin at its first lookup, in a read-only transaction (joining the caller's, if any)
   * because the pin of a Resource's link sits behind the Negotiation's lazy Resources, and keeps it
   * for every later lookup. A failed read is not kept, so every lookup after one fails the same way.
   */
  private final class LazilyPinnedVersion implements PinnedVersion {

    private final LifecycleRef lifecycle;
    private Long version;

    private LazilyPinnedVersion(LifecycleRef lifecycle) {
      this.lifecycle = lifecycle;
    }

    @Override
    public Optional<Description> event(String event) {
      return definitions.event(version(), event);
    }

    @Override
    public Optional<Description> state(String state) {
      return definitions.state(version(), state);
    }

    private long version() {
      if (version == null) {
        version = readOnly.execute(status -> assembler.pinOf(lifecycle));
      }
      return version;
    }
  }
}
