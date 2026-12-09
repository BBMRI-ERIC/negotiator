package eu.bbmri_eric.negotiator.lifecycle.firing;

import eu.bbmri_eric.negotiator.lifecycle.LifecycleRef;
import eu.bbmri_eric.negotiator.lifecycle.UnstartedLifecycleException;
import eu.bbmri_eric.negotiator.lifecycle.evaluation.EvaluationOutcome;
import eu.bbmri_eric.negotiator.lifecycle.graph.EvaluationContext;
import java.util.Set;

/**
 * Event Firing: ids and a Caller in, a judged move out, committed when permitted.
 *
 * <p>The Transition Evaluator only judges. This owns everything around it: reading the Definition
 * Version Pin, resolving the graph, assembling the {@link EvaluationContext}, and after a permitted
 * move, writing the State and the Lifecycle Record and running the Actions. One implementation
 * serves both Definition Scopes so the assembly cannot drift between them.
 *
 * <p>{@link #possibleEvents} is a dry run of {@link #fire} over the Events out of the current
 * State, against a context built by the same code. That keeps the listing and the gate in
 * agreement.
 *
 * <p>Code outside the Lifecycle reaches this through {@code LifecycleEvents}, which fires as the
 * signed-in person. Code inside the Lifecycle that fires as the system calls this directly.
 *
 * <p>No controller calls Event Firing. Requests go through the Spring Statemachine path. Whoever
 * routes them here must also carry what the old Negotiation path does around the move: it creates a
 * Post from the request's message and puts its id on the published event, and it resets the
 * creation date on arriving at {@code SUBMITTED}. Neither happens here.
 */
public interface EventFiring {

  /**
   * Fires {@code event} at the Lifecycle {@code lifecycle} names, on behalf of {@code caller}.
   *
   * <p>When the Evaluation Pipeline permits the move, this method has already committed it by the
   * time it returns: it has written the new State, appended one Lifecycle Record, then run the
   * Transition's Actions in order, and finally published one {@code NegotiationStateChangeEvent} or
   * {@code ResourceStateChangeEvent}, whichever the scope calls for, with no Post id. An Action
   * that throws rolls the move back and nothing is published. When it refuses, nothing is written,
   * no Action runs, nothing is published, and the returned {@link EvaluationOutcome.Refused}
   * carries the category and reason code.
   *
   * <p>A refusal is a return value, not an exception, so each caller maps the category to its own
   * HTTP status. Exceptions mean the data cannot be judged: an Unstarted Lifecycle, broken rows, or
   * a graph that cannot compile.
   *
   * @throws UnstartedLifecycleException if the Resource's link carries no Definition Version Pin,
   *     so there is no graph to judge the move against. At Negotiation scope a sibling Resource
   *     with no pin is judged unfinished, not refused.
   * @throws IllegalStateException if the rows are broken: a pinned link in no State, or a
   *     Negotiation in no State. At Negotiation scope this covers every sibling Resource too.
   * @throws eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException if the ids name no
   *     Negotiation, or no Resource of it
   * @throws eu.bbmri_eric.negotiator.lifecycle.graph.InvalidGraphException if the pinned Definition
   *     Version does not exist or does not compile
   */
  EvaluationOutcome fire(LifecycleRef lifecycle, String event, EvaluationContext.Caller caller);

  /**
   * The Events {@code caller} could fire at this Lifecycle right now.
   *
   * <p>It leaves out any Event blocked by Required Authority, an unmet Information Requirement or a
   * Guard. It writes nothing and runs no Action, because only {@link #fire} runs Actions.
   *
   * <p>An empty set means nothing is available, such as in a terminal State. Every failure to
   * answer throws instead.
   *
   * @throws UnstartedLifecycleException if the Resource's link carries no Definition Version Pin
   * @throws IllegalStateException if a pinned link or a Negotiation is in no State
   * @throws eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException if the ids name no
   *     Negotiation, or no Resource of it
   * @throws eu.bbmri_eric.negotiator.lifecycle.graph.InvalidGraphException if the pinned Definition
   *     Version does not exist or does not compile
   */
  Set<String> possibleEvents(LifecycleRef lifecycle, EvaluationContext.Caller caller);

  /**
   * The Events {@code caller} could fire at this Lifecycle once every Information Requirement on
   * them is met.
   *
   * <p>The same dry run as {@link #possibleEvents}, over the same assembly, with the Information
   * Requirement stage passing for every Event. Required Authority and the Guards still leave Events
   * out. A Requirement Hint is worth showing only for an Event in this set: the caller would be
   * offered it once the form is on file.
   *
   * @throws UnstartedLifecycleException if the Resource's link carries no Definition Version Pin
   * @throws IllegalStateException if a pinned link or a Negotiation is in no State
   * @throws eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException if the ids name no
   *     Negotiation, or no Resource of it
   * @throws eu.bbmri_eric.negotiator.lifecycle.graph.InvalidGraphException if the pinned Definition
   *     Version does not exist or does not compile
   */
  Set<String> possibleEventsIfRequirementsMet(
      LifecycleRef lifecycle, EvaluationContext.Caller caller);
}
