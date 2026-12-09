package eu.bbmri_eric.negotiator.lifecycle.firing;

import eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException;
import eu.bbmri_eric.negotiator.governance.resource.Resource;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleRef;
import eu.bbmri_eric.negotiator.lifecycle.UnstartedLifecycleException;
import eu.bbmri_eric.negotiator.lifecycle.definition.LifecycleDefinitions;
import eu.bbmri_eric.negotiator.lifecycle.graph.CompiledGraph;
import eu.bbmri_eric.negotiator.lifecycle.graph.EvaluationContext;
import eu.bbmri_eric.negotiator.negotiation.Negotiation;
import eu.bbmri_eric.negotiator.negotiation.NegotiationRepository;
import eu.bbmri_eric.negotiator.user.Person;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Turns a {@link LifecycleRef} into what the Transition Evaluator takes: the Compiled Graph of the
 * pinned Definition Version and an {@link EvaluationContext} filled in from the rows the ids name.
 *
 * <p>{@link EventFiring#fire} and {@link EventFiring#possibleEvents} both use this assembly, so
 * Possible Events and the gate judge the same context.
 *
 * <p>It reads the Definition Version Pin and never runs Definition Resolution. A Lifecycle in
 * flight is judged against the version pinned when it started, or publishing a new version would
 * move work already under way.
 */
@Component
@RequiredArgsConstructor
class LifecycleContextAssembler {

  private final NegotiationRepository negotiations;
  private final LifecycleDefinitions definitions;

  /**
   * Reads the rows {@code lifecycle} names and pairs the context with the graph that judges it.
   *
   * <p>It runs inside the caller's transaction, because it traverses lazy associations and the
   * entity it reads is the one a permitted move writes through.
   */
  AssembledEvaluation assemble(LifecycleRef lifecycle, EvaluationContext.Caller caller) {
    return switch (lifecycle) {
      case LifecycleRef.ResourceLifecycle resource -> assembleResource(resource, caller);
      case LifecycleRef.NegotiationLifecycle negotiation ->
          assembleNegotiation(negotiation, caller);
    };
  }

  /**
   * The Definition Version Pin of the Lifecycle {@code lifecycle} names, refused as {@link
   * #assemble} refuses it: no Negotiation or no such Resource of it is not found, and a link with
   * no pin is an Unstarted Lifecycle. It reads no State.
   */
  long pinOf(LifecycleRef lifecycle) {
    Negotiation negotiation = negotiationOf(lifecycle);
    return switch (lifecycle) {
      case LifecycleRef.NegotiationLifecycle ignored -> pinOf(negotiation);
      case LifecycleRef.ResourceLifecycle resource -> {
        resourceOf(negotiation, resource.resourceId());
        yield pinOf(negotiation, resource);
      }
    };
  }

  private AssembledEvaluation assembleNegotiation(
      LifecycleRef.NegotiationLifecycle lifecycle, EvaluationContext.Caller caller) {
    Negotiation negotiation = negotiationOf(lifecycle);
    CompiledGraph graph = definitions.graphFor(pinOf(negotiation));
    EvaluationContext.Subject subject =
        EvaluationContext.Subject.negotiation(
            negotiation.getId(), stateOf(negotiation), creatorIdOf(negotiation));
    return new AssembledEvaluation(
        graph,
        EvaluationContext.forNegotiation(caller, subject, siblingsOf(negotiation)),
        negotiation);
  }

  /**
   * Every Resource of the Negotiation, each paired with the graph of its own pin. The graphs are
   * resolved in one call, since several Resources usually share a version.
   *
   * <p>A Resource with no pin is carried as not started rather than left out or refused. Before
   * Spawn none of them has started, and the Negotiation must still move. Leaving them out would let
   * {@code TERMINAL_AGGREGATION} conclude without them.
   *
   * <p>A pinned Resource with no State is broken data and fails the whole evaluation: counted as
   * unfinished, it would hold the Negotiation open for ever without anyone noticing.
   */
  private List<EvaluationContext.SiblingResource> siblingsOf(Negotiation negotiation) {
    Set<Long> pins =
        negotiation.getResources().stream()
            .map(
                resource -> negotiation.getLifecycleDefinitionIdForResource(resource.getSourceId()))
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    Map<Long, CompiledGraph> graphs = definitions.graphsFor(pins);
    return negotiation.getResources().stream()
        .map(resource -> siblingOf(negotiation, resource, graphs))
        .toList();
  }

  private static EvaluationContext.SiblingResource siblingOf(
      Negotiation negotiation, Resource resource, Map<Long, CompiledGraph> graphs) {
    Long pin = negotiation.getLifecycleDefinitionIdForResource(resource.getSourceId());
    if (pin == null) {
      return new EvaluationContext.SiblingResource.Unstarted(resource.getId());
    }
    String state = stateOfPinnedLink(negotiation, resource.getSourceId());
    return new EvaluationContext.SiblingResource.Started(resource.getId(), state, graphs.get(pin));
  }

  private AssembledEvaluation assembleResource(
      LifecycleRef.ResourceLifecycle lifecycle, EvaluationContext.Caller caller) {
    Negotiation negotiation = negotiationOf(lifecycle);
    Resource resource = resourceOf(negotiation, lifecycle.resourceId());

    CompiledGraph graph = definitions.graphFor(pinOf(negotiation, lifecycle));
    EvaluationContext.Subject subject =
        EvaluationContext.Subject.resource(
            negotiation.getId(),
            resource.getSourceId(),
            currentStateOf(negotiation, lifecycle),
            creatorIdOf(negotiation),
            representativeIdsOf(resource));
    return new AssembledEvaluation(
        graph,
        EvaluationContext.forResource(caller, subject, parentStateOf(negotiation)),
        negotiation);
  }

  private Negotiation negotiationOf(LifecycleRef lifecycle) {
    return negotiations
        .findById(lifecycle.negotiationId())
        .orElseThrow(() -> new EntityNotFoundException(lifecycle.negotiationId()));
  }

  /**
   * The Negotiation's own Definition Version Pin, refused when absent, for the same reason as a
   * Resource's.
   */
  private static long pinOf(Negotiation negotiation) {
    Long pin = negotiation.getLifecycleDefinitionId();
    if (pin == null) {
      throw new UnstartedLifecycleException(
          ("Negotiation %s carries no Definition Version Pin, so there is no graph to judge a move"
                  + " against. It predates the pin and has not been backfilled.")
              .formatted(negotiation.getId()));
    }
    return pin;
  }

  /**
   * The State a Negotiation-scope move starts from. A Negotiation takes its first State right after
   * its pin, so one in no State is broken data, not an Unstarted Lifecycle.
   */
  private static String stateOf(Negotiation negotiation) {
    String state = negotiation.getCurrentState();
    if (state == null) {
      throw new IllegalStateException(
          "Negotiation %s is in no State, so no move has anywhere to start from."
              .formatted(negotiation.getId()));
    }
    return state;
  }

  /**
   * The Resource as this Negotiation links it, found by source id. A Resource not linked to this
   * Negotiation has no Lifecycle here, so the lookup goes through the Negotiation.
   */
  private static Resource resourceOf(Negotiation negotiation, String resourceId) {
    return negotiation.getResources().stream()
        .filter(candidate -> candidate.getSourceId().equals(resourceId))
        .findFirst()
        .orElseThrow(() -> new EntityNotFoundException(resourceId));
  }

  /**
   * The Definition Version Pin, refused when absent. Falling back to the active version would judge
   * a Lifecycle in flight against a graph published after it started.
   */
  private static long pinOf(Negotiation negotiation, LifecycleRef.ResourceLifecycle lifecycle) {
    Long pin = negotiation.getLifecycleDefinitionIdForResource(lifecycle.resourceId());
    if (pin == null) {
      throw new UnstartedLifecycleException(
          ("Resource %s of Negotiation %s carries no Definition Version Pin, so there is no graph to"
                  + " judge a move against. Its Lifecycle has not been spawned, or predates the"
                  + " pin and has not been backfilled.")
              .formatted(lifecycle.resourceId(), lifecycle.negotiationId()));
    }
    return pin;
  }

  /**
   * The parent Negotiation's own State. One in no State is broken data, as in {@link #stateOf}.
   *
   * <p>The column is nullable, and without this check a null would surface as a bare {@code
   * NullPointerException} from the context factory. Guards read this State, so a default would
   * decide them instead of refusing.
   */
  private static String parentStateOf(Negotiation negotiation) {
    String parentState = negotiation.getCurrentState();
    if (parentState == null) {
      throw new IllegalStateException(
          ("Negotiation %s is in no State, so a move of one of its Resources cannot be judged: a"
                  + " Resource-scope evaluation is gated partly on where its parent Negotiation"
                  + " has got to.")
              .formatted(negotiation.getId()));
    }
    return parentState;
  }

  /** The State the move starts from. The caller has already found the link pinned. */
  private static String currentStateOf(
      Negotiation negotiation, LifecycleRef.ResourceLifecycle lifecycle) {
    return stateOfPinnedLink(negotiation, lifecycle.resourceId());
  }

  /**
   * The State of a link that carries a Definition Version Pin. The pin and the first State are
   * written together, so a pinned link in no State is broken data, not an Unstarted Lifecycle.
   */
  private static String stateOfPinnedLink(Negotiation negotiation, String resourceId) {
    String state = negotiation.getCurrentStateForResource(resourceId);
    if (state == null) {
      throw new IllegalStateException(
          ("Resource %s of Negotiation %s carries a Definition Version Pin but is in no State."
                  + " The pin and the first State are written together, so the row is broken.")
              .formatted(resourceId, negotiation.getId()));
    }
    return state;
  }

  /**
   * Null when the creator row is gone. Then {@code IS_CREATOR} holds for nobody and every other
   * authority still answers.
   */
  private static Long creatorIdOf(Negotiation negotiation) {
    return negotiation.getCreatedBy() == null ? null : negotiation.getCreatedBy().getId();
  }

  private static Set<Long> representativeIdsOf(Resource resource) {
    return resource.getRepresentatives().stream()
        .map(Person::getId)
        .collect(Collectors.toUnmodifiableSet());
  }
}
