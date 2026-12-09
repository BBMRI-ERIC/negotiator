package eu.bbmri_eric.negotiator.negotiation.state_machine;

import eu.bbmri_eric.negotiator.common.exceptions.ForbiddenRequestException;
import eu.bbmri_eric.negotiator.common.exceptions.LifecycleConflictException;
import eu.bbmri_eric.negotiator.common.exceptions.LifecycleProblemType;
import eu.bbmri_eric.negotiator.lifecycle.FiringOutcome;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleRef;
import eu.bbmri_eric.negotiator.negotiation.NegotiationRepository;
import eu.bbmri_eric.negotiator.negotiation.state_machine.EnumBackedLifecycleCatalog.Element;
import eu.bbmri_eric.negotiator.negotiation.state_machine.EnumBackedLifecycleCatalog.Scope;
import java.util.Collection;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Turns a refused move into the exception the REST layer answers with, for both lifecycle services.
 *
 * <p>The Failure Category picks the status: {@code AUTHORIZATION} is a 403 ({@link
 * ForbiddenRequestException}), every other category a 409 ({@link LifecycleConflictException}) with
 * the {@link LifecycleProblemType} of the same name. The reason code and its details pick the
 * sentence, which names States and Events by their labels. A reason code without a sentence of its
 * own gets a fixed sentence of its category, so no reason code, Guard or id reaches the caller.
 *
 * <p>An Event the label source does not know fails with {@link IllegalArgumentException}, as the
 * services always have.
 */
@Component
@RequiredArgsConstructor
public class LifecycleRefusals {

  private static final String NO_TRANSITION_FOR_EVENT = "NO_TRANSITION_FOR_EVENT";
  private static final String UNKNOWN_EVENT = "UNKNOWN_EVENT";
  private static final String REQUIRED_AUTHORITY_NOT_HELD = "REQUIRED_AUTHORITY_NOT_HELD";
  private static final String INFORMATION_REQUIREMENT_NOT_SATISFIED =
      "INFORMATION_REQUIREMENT_NOT_SATISFIED";
  private static final String PARENT_NEGOTIATION_NOT_IN_PROGRESS =
      "PARENT_NEGOTIATION_NOT_IN_PROGRESS";

  private final EnumBackedLifecycleCatalog catalog;
  private final NegotiationRepository negotiationRepository;

  /**
   * The exception to throw for {@code refused}, which firing {@code event} at {@code lifecycle}
   * came to. It is returned, not thrown, so the caller throws it inside its own transaction.
   */
  public RuntimeException exceptionFor(
      LifecycleRef lifecycle, String event, FiringOutcome.Refused refused) {
    return switch (refused.category()) {
      case AUTHORIZATION -> new ForbiddenRequestException(forbidden(lifecycle, event, refused));
      case NO_TRANSITION ->
          new LifecycleConflictException(
              LifecycleProblemType.NO_TRANSITION, noTransition(lifecycle, event, refused));
      case UNMET_REQUIREMENT ->
          new LifecycleConflictException(
              LifecycleProblemType.UNMET_REQUIREMENT, unmetRequirement(lifecycle, event, refused));
      case DOMAIN_STATE_CONFLICT ->
          new LifecycleConflictException(
              LifecycleProblemType.DOMAIN_STATE_CONFLICT,
              domainStateConflict(lifecycle, event, refused));
    };
  }

  private String forbidden(LifecycleRef lifecycle, String event, FiringOutcome.Refused refused) {
    if (!REQUIRED_AUTHORITY_NOT_HELD.equals(refused.reasonCode())) {
      return "You are not allowed to perform this action";
    }
    String action = eventLabel(lifecycle, event).toLowerCase();
    return switch (lifecycle) {
      case LifecycleRef.NegotiationLifecycle n ->
          "You are not allowed to %s the Negotiation".formatted(action);
      case LifecycleRef.ResourceLifecycle r ->
          "You are not allowed to %s for this Resource".formatted(action);
    };
  }

  /**
   * An Event the definition does not declare is the same conflict to the caller as one with no
   * Transition from the current State. Its refusal names no State, and since a refused move writes
   * nothing, the State read now is the one the move was judged from.
   */
  private String noTransition(LifecycleRef lifecycle, String event, FiringOutcome.Refused refused) {
    Optional<String> fromState =
        switch (refused.reasonCode()) {
          case NO_TRANSITION_FOR_EVENT -> stringDetail(refused, "fromState");
          case UNKNOWN_EVENT -> currentState(lifecycle);
          default -> Optional.empty();
        };
    if (fromState.isEmpty()) {
      return "No Transition leaves the current State on this Event.";
    }
    String eventLabel = eventLabel(lifecycle, event);
    return switch (lifecycle) {
      case LifecycleRef.NegotiationLifecycle n ->
          "The Negotiation is %s, and no Transition leaves that State on %s."
              .formatted(label(Scope.NEGOTIATION, Element.STATE, fromState.get()), eventLabel);
      case LifecycleRef.ResourceLifecycle r ->
          "The Resource is %s, and no Transition leaves that State on %s."
              .formatted(label(Scope.RESOURCE, Element.STATE, fromState.get()), eventLabel);
    };
  }

  private String unmetRequirement(
      LifecycleRef lifecycle, String event, FiringOutcome.Refused refused) {
    if (lifecycle instanceof LifecycleRef.ResourceLifecycle
        && INFORMATION_REQUIREMENT_NOT_SATISFIED.equals(refused.reasonCode())) {
      return "%s cannot fire for this Resource until its Information Requirement form is submitted."
          .formatted(eventLabel(lifecycle, event));
    }
    return "An Information Requirement on this Event is not met.";
  }

  private String domainStateConflict(
      LifecycleRef lifecycle, String event, FiringOutcome.Refused refused) {
    Optional<String> parentState = stringDetail(refused, "parentNegotiationState");
    Optional<Collection<?>> requiredStates = listDetail(refused, "requiredParentState");
    if (lifecycle instanceof LifecycleRef.ResourceLifecycle
        && PARENT_NEGOTIATION_NOT_IN_PROGRESS.equals(refused.reasonCode())
        && parentState.filter(this::isNegotiationState).isPresent()
        && requiredStates.filter(this::areNegotiationStates).isPresent()) {
      return "%s cannot fire while the Negotiation is %s, only while it is %s."
          .formatted(
              eventLabel(lifecycle, event),
              label(Scope.NEGOTIATION, Element.STATE, parentState.get()),
              requiredStates.get().stream()
                  .map(state -> label(Scope.NEGOTIATION, Element.STATE, (String) state))
                  .collect(Collectors.joining(" or ")));
    }
    return "This Event cannot fire in the current state of the Negotiation.";
  }

  private Optional<String> currentState(LifecycleRef lifecycle) {
    return switch (lifecycle) {
      case LifecycleRef.NegotiationLifecycle n ->
          negotiationRepository.findNegotiationStateById(n.negotiationId());
      case LifecycleRef.ResourceLifecycle r ->
          negotiationRepository.findNegotiationResourceStateById(r.negotiationId(), r.resourceId());
    };
  }

  private boolean isNegotiationState(Object name) {
    return name instanceof String state
        && catalog.nameExists(Scope.NEGOTIATION, Element.STATE, state);
  }

  private boolean areNegotiationStates(Collection<?> names) {
    return !names.isEmpty() && names.stream().allMatch(this::isNegotiationState);
  }

  private String eventLabel(LifecycleRef lifecycle, String event) {
    Scope scope =
        lifecycle instanceof LifecycleRef.ResourceLifecycle ? Scope.RESOURCE : Scope.NEGOTIATION;
    return label(scope, Element.EVENT, event);
  }

  private String label(Scope scope, Element element, String name) {
    return catalog.label(scope, element, name);
  }

  private static Optional<String> stringDetail(FiringOutcome.Refused refused, String key) {
    return refused.details().get(key) instanceof String value
        ? Optional.of(value)
        : Optional.empty();
  }

  private static Optional<Collection<?>> listDetail(FiringOutcome.Refused refused, String key) {
    return refused.details().get(key) instanceof Collection<?> value
        ? Optional.of(value)
        : Optional.empty();
  }
}
