package eu.bbmri_eric.negotiator.lifecycle;

import java.util.Set;
import org.springframework.lang.Nullable;

/**
 * Event Firing for code outside the Lifecycle, on behalf of the person making the current request.
 *
 * <p>A caller names the Lifecycle by the ids it already holds and the Event by its name. Everything
 * else is read here: the Definition Version Pin, the current State, the creator and the
 * representatives, and who is asking. The person is the one signed in, with the granted authorities
 * on their token, so no caller assembles who is firing and no caller can fire as the system.
 *
 * <p>Every method answers the same way when it cannot judge the Lifecycle at all:
 *
 * <ul>
 *   <li>{@link UnstartedLifecycleException} when the Resource's link carries no Definition Version
 *       Pin. Only a missing pin means this; a Negotiation's own Lifecycle is never unstarted.
 *   <li>{@link LifecycleConfigurationException} when the configuration is broken: a pinned
 *       Definition Version that does not exist or does not compile, or Definition Resolution that
 *       an Action needs and that cannot name one version.
 *   <li>a plain {@link IllegalStateException} when the rows of work in flight are broken: a pinned
 *       link in no State, or a Negotiation in no State. At Negotiation scope this covers every
 *       sibling Resource too.
 *   <li>{@code EntityNotFoundException} when the ids name no Negotiation, or no Resource of it.
 *   <li>{@code AuthenticationCredentialsNotFoundException} when no person is signed in. It is
 *       thrown before anything is read.
 * </ul>
 */
public interface LifecycleEvents {

  /**
   * Fires {@code event} at the Lifecycle {@code lifecycle} names.
   *
   * <p>A permitted move is committed by the time this returns: the State and one Lifecycle Record
   * are written, the Transition's Actions have run in order, and one state-change event is
   * published, with no Post id. It joins the caller's transaction, so a caller that throws after a
   * {@link FiringOutcome.Moved} undoes the move, and the state change is delivered to after-commit
   * listeners only once that transaction commits. An Action that throws undoes the move and
   * publishes nothing.
   *
   * <p>A refused move writes, runs and publishes nothing.
   *
   * @param event the Event's name. A name the pinned Definition Version does not declare is refused
   *     as {@link FailureCategory#NO_TRANSITION}, not thrown.
   */
  FiringOutcome fire(LifecycleRef lifecycle, String event);

  /**
   * Fires {@code event} at a Negotiation's own Lifecycle as {@link #fire(LifecycleRef, String)}
   * does, and the published state change names {@code postId}, the Post that gives the reason for
   * the move.
   *
   * <p>The Post is the caller's to write, inside the same transaction and before firing, so a
   * refusal the caller turns into an exception undoes it with everything else.
   *
   * @param postId the Post's id, or null when the move comes with no Post
   * @throws IllegalArgumentException if {@code postId} is not null and {@code lifecycle} names a
   *     Resource's Lifecycle, whose state change carries no Post. Thrown before anything is read.
   */
  FiringOutcome fire(LifecycleRef lifecycle, String event, @Nullable String postId);

  /**
   * The Possible Events of this Lifecycle for the signed-in person: the Events whose move would be
   * permitted now. Writes nothing and runs no Action.
   */
  Set<String> possibleEvents(LifecycleRef lifecycle);

  /**
   * The Events the signed-in person could fire at this Lifecycle once every Information Requirement
   * on them is met. Required Authority and the Guards still leave Events out. A Requirement Hint is
   * worth showing only for an Event in this set. Writes nothing and runs no Action.
   */
  Set<String> possibleEventsIfRequirementsMet(LifecycleRef lifecycle);
}
