package eu.bbmri_eric.negotiator.lifecycle.firing;

import eu.bbmri_eric.negotiator.lifecycle.LifecycleRef;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleReferences;
import eu.bbmri_eric.negotiator.lifecycle.evaluation.EvaluationOutcome;
import eu.bbmri_eric.negotiator.lifecycle.evaluation.TransitionEvaluator;
import eu.bbmri_eric.negotiator.lifecycle.graph.ActionContext;
import eu.bbmri_eric.negotiator.lifecycle.graph.ActionStep;
import eu.bbmri_eric.negotiator.lifecycle.graph.CompiledTransition;
import eu.bbmri_eric.negotiator.lifecycle.graph.EvaluationContext;
import eu.bbmri_eric.negotiator.negotiation.Negotiation;
import eu.bbmri_eric.negotiator.negotiation.NegotiationRepository;
import eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation.NegotiationStateChangeEvent;
import eu.bbmri_eric.negotiator.negotiation.state_machine.resource.ResourceStateChangeEvent;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads rows into a context, has the Transition Evaluator judge it, and commits the move only when
 * it is permitted.
 *
 * <p>This is the only writer in the Lifecycle packages. The Transition Evaluator reports the Action
 * chain and this class runs it.
 *
 * <p>The methods are public because Spring's transaction proxy silently ignores package-private
 * methods.
 */
@Service
@RequiredArgsConstructor
class EventFiringImpl implements EventFiring {

  private final LifecycleContextAssembler assembler;
  private final TransitionEvaluator evaluator;
  private final NegotiationRepository negotiations;
  private final ApplicationEventPublisher publisher;
  private final LifecycleReferences lifecycleReferences;

  /**
   * One transaction covers the read, the judgement and the commit. The commit writes through the
   * Negotiation the assembler loaded, so a shorter transaction would judge one snapshot and commit
   * to another.
   */
  @Override
  @Transactional
  public EvaluationOutcome fire(
      LifecycleRef lifecycle, String event, EvaluationContext.Caller caller) {
    return fire(lifecycle, event, caller, null);
  }

  /** Transactional for the same reason as the overload without a Post. */
  @Override
  @Transactional
  public EvaluationOutcome fire(
      LifecycleRef lifecycle,
      String event,
      EvaluationContext.Caller caller,
      @Nullable String postId) {
    if (postId != null && lifecycle instanceof LifecycleRef.ResourceLifecycle) {
      throw new IllegalArgumentException("A Resource's state change carries no Post");
    }
    AssembledEvaluation assembled = assembler.assemble(lifecycle, caller);
    EvaluationOutcome outcome = evaluator.evaluate(assembled.graph(), event, assembled.context());
    if (outcome instanceof EvaluationOutcome.Permitted permitted) {
      commit(lifecycle, permitted, assembled, postId);
    }
    return outcome;
  }

  /**
   * Read-only, so Hibernate does not flush a dirtied entity. The Transition Evaluator only reports
   * Actions, so the dry run runs none.
   */
  @Override
  @Transactional(readOnly = true)
  public Set<String> possibleEvents(LifecycleRef lifecycle, EvaluationContext.Caller caller) {
    AssembledEvaluation assembled = assembler.assemble(lifecycle, caller);
    return evaluator.possibleEvents(assembled.graph(), assembled.context());
  }

  /** Read-only for the same reason as {@link #possibleEvents}. */
  @Override
  @Transactional(readOnly = true)
  public Set<String> possibleEventsIfRequirementsMet(
      LifecycleRef lifecycle, EvaluationContext.Caller caller) {
    AssembledEvaluation assembled = assembler.assemble(lifecycle, caller);
    return evaluator.possibleEventsIfRequirementsMet(assembled.graph(), assembled.context());
  }

  /**
   * Writes the new State and the Lifecycle Record, runs the Actions, then publishes the state
   * change, so an Action can read the State it reacts to and a failed Action publishes nothing.
   *
   * <p>{@code Negotiation.setStateForResource} and {@code Negotiation.setCurrentState} each write
   * the State and its Lifecycle Record in one call, so the rule that arriving at the initial State
   * appends no record lives in one place.
   *
   * <p>The Lifecycle Record references the State reached in the Definition Version the Lifecycle is
   * pinned to, the version this move was judged against.
   *
   * <p>Only this commit publishes a {@code ResourceStateChangeEvent}. Spawn, an Action, starts
   * Resource Lifecycles without one.
   *
   * <p>The Negotiation and subject come from the assembled move, so the row written is the row the
   * Evaluation Pipeline judged.
   */
  private void commit(
      LifecycleRef lifecycle,
      EvaluationOutcome.Permitted permitted,
      AssembledEvaluation assembled,
      @Nullable String postId) {
    CompiledTransition transition = permitted.transition();
    Negotiation negotiation = assembled.negotiation();

    switch (lifecycle) {
      case LifecycleRef.ResourceLifecycle resource ->
          negotiation.setStateForResource(
              resource.resourceId(), transition.toState(), lifecycleReferences);
      case LifecycleRef.NegotiationLifecycle ignored ->
          negotiation.setCurrentState(transition.toState(), lifecycleReferences);
    }
    negotiations.save(negotiation);

    runActions(permitted, assembled.context(), transition);

    publisher.publishEvent(stateChangeOf(lifecycle, transition, postId));
  }

  /**
   * The same event the old path publishes for this scope, as names. The Negotiation event names the
   * caller's Post, if any; a Resource event never has one.
   */
  private Object stateChangeOf(
      LifecycleRef lifecycle, CompiledTransition transition, @Nullable String postId) {
    return switch (lifecycle) {
      case LifecycleRef.ResourceLifecycle resource ->
          new ResourceStateChangeEvent(
              this,
              resource.negotiationId(),
              resource.resourceId(),
              transition.fromState(),
              transition.toState(),
              transition.event());
      case LifecycleRef.NegotiationLifecycle negotiation ->
          new NegotiationStateChangeEvent(
              this,
              negotiation.negotiationId(),
              transition.fromState(),
              transition.toState(),
              transition.event(),
              postId);
    };
  }

  /**
   * Runs every Action in configured order.
   *
   * <p>Actions run inside the same database transaction as the move, so an Action that throws rolls
   * back the State and the Lifecycle Record. This never leaves a moved Lifecycle with half its
   * Actions run, but the caller cannot tell an Action failure from a refusal. Whether an Action may
   * fail without undoing the move is still open.
   */
  private static void runActions(
      EvaluationOutcome.Permitted permitted,
      EvaluationContext context,
      CompiledTransition transition) {
    ActionContext actionContext = new ActionContext(context, transition);
    for (ActionStep action : permitted.actions()) {
      action.run(actionContext);
    }
  }
}
