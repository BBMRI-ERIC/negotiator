package eu.bbmri_eric.negotiator.lifecycle.evaluation;

import eu.bbmri_eric.negotiator.lifecycle.graph.EvaluationContext;
import eu.bbmri_eric.negotiator.lifecycle.graph.GuardVerdict;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * The parent Negotiation must be in one of the States its params name before any of its Resource
 * Lifecycles will move.
 *
 * <p>The seeded Resource definition names {@code IN_PROGRESS} alone, which reproduces the check in
 * {@code ResourceLifecycleServiceImpl}: it offers nothing unless the parent is in progress. It does
 * not port {@code NegotiationIsApprovedGuard}, which no Transition ever used.
 *
 * <p>It reads the parent's State from the evaluation context, so it needs no port and does no I/O.
 *
 * <p>One Wiring row per Resource-scope Definition Version applies it to every Transition, so a
 * Transition added later cannot miss it. It stays a wired Guard rather than part of the evaluator
 * because a Network may want Resource work to begin before approval.
 */
@Component
class NegotiationApprovedGuard implements Guard<NegotiationApprovedGuard.Params> {

  static final String TYPE_KEY = "NEGOTIATION_APPROVED";

  /**
   * The parent Negotiation States in which Resource Events may fire.
   *
   * <p>At least one State is required: a gate naming none would refuse every Resource Event, so it
   * is a broken configuration and fails Definition Compilation. The names are not checked against a
   * Negotiation definition, because a Resource definition is compiled without knowing which
   * Negotiation definition its parents are pinned to. A name no parent can reach makes the gate
   * refuse.
   */
  record Params(List<String> parentStates) {

    Params {
      if (parentStates == null || parentStates.isEmpty()) {
        throw new IllegalArgumentException("parentStates must name at least one Negotiation State");
      }
      if (parentStates.stream().anyMatch(state -> state == null || state.isBlank())) {
        throw new IllegalArgumentException("parentStates must not contain a blank name");
      }
      parentStates = List.copyOf(parentStates);
    }
  }

  @Override
  public String typeKey() {
    return TYPE_KEY;
  }

  @Override
  public Class<Params> paramsType() {
    return Params.class;
  }

  @Override
  public GuardVerdict check(EvaluationContext context, Params params) {
    String parentState = context.parentNegotiationState();
    if (parentState != null && params.parentStates().contains(parentState)) {
      return GuardVerdict.pass();
    }
    return GuardVerdict.fail(
        "PARENT_NEGOTIATION_NOT_IN_PROGRESS",
        Map.of(
            "parentNegotiationState",
            parentState == null ? "none" : parentState,
            "requiredParentState",
            params.parentStates()));
  }
}
