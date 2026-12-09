package eu.bbmri_eric.negotiator.lifecycle;

import java.util.List;
import java.util.Optional;
import org.springframework.lang.Nullable;

/**
 * What a Definition Version shows people: the label and description of each State and Event, each
 * State's Progress Order, and the Transitions between them.
 *
 * <p>Anything about one Lifecycle is read through its Definition Version Pin, never the active
 * version, so a label always comes from the version that Lifecycle runs. A lookup through a
 * Lifecycle answers the way {@link LifecycleEvents} does when it cannot read the pin: {@link
 * UnstartedLifecycleException} for a link with no pin, and {@code EntityNotFoundException} when the
 * ids name no Negotiation, or no Resource of it.
 *
 * <p>Labels are read from the rows on every call, because a label can be edited.
 */
public interface LifecycleDescriptions {

  /**
   * The Lifecycle's pinned Definition Version, for a caller that reads several labels of one
   * Lifecycle. The pin is read once, at the first lookup, and every later lookup reads that
   * version; a lookup through the Lifecycle reads the pin each time.
   *
   * <p>Nothing is read until the first lookup, so a caller with nothing to look up never fails. The
   * first lookup fails as a lookup through the Lifecycle does.
   */
  PinnedVersion pinnedVersion(LifecycleRef lifecycle);

  /**
   * The Event of this name as the Lifecycle's pinned Definition Version declares it.
   *
   * @return empty if that version declares no Event of this name
   */
  default Optional<Description> event(LifecycleRef lifecycle, String event) {
    return pinnedVersion(lifecycle).event(event);
  }

  /**
   * The Event of this name in the Definition Version an Event named for this Lifecycle is checked
   * against: its pinned version, or the active version of its Definition Scope when the link has no
   * pin or the ids name nothing.
   *
   * <p>It never fails for a missing pin or row, so a caller can refuse an Event name nothing
   * declares before it checks who is asking or whether the Lifecycle exists. It names an Event; it
   * judges no move.
   *
   * @return empty if that version declares no Event of this name
   * @throws LifecycleConfigurationException if the fallback needs Definition Resolution and it
   *     cannot name the active version
   */
  Optional<Description> eventPinnedOrActive(LifecycleRef lifecycle, String event);

  /**
   * The State of this name as the Lifecycle's pinned Definition Version declares it.
   *
   * @return empty if that version declares no State of this name
   */
  default Optional<Description> state(LifecycleRef lifecycle, String state) {
    return pinnedVersion(lifecycle).state(state);
  }

  /**
   * Whether any Negotiation-scope Definition Version declares a State of this name. A filter over
   * Negotiations spans every version they are pinned to, so it accepts a name any of them declares.
   */
  boolean isNegotiationStateName(String name);

  /**
   * The Resource Lifecycle that new work runs: the active version of the Global Default Family. It
   * describes no Lifecycle in flight, so only a caller that names none, such as the public metadata
   * endpoints, reads it.
   *
   * @throws LifecycleConfigurationException if Definition Resolution cannot name that version, or
   *     its rows do not form a graph
   */
  DefinitionDescription activeResourceDefinition();

  /** One Lifecycle's pinned Definition Version, from {@link #pinnedVersion}. */
  interface PinnedVersion {

    /**
     * The Event of this name as this version declares it.
     *
     * @return empty if this version declares no Event of this name
     */
    Optional<Description> event(String event);

    /**
     * The State of this name as this version declares it.
     *
     * @return empty if this version declares no State of this name
     */
    Optional<Description> state(String state);
  }

  /** A State or an Event as people see it. */
  record Description(String name, String label, @Nullable String description) {}

  /**
   * A State with its place along the Lifecycle.
   *
   * @param progressOrder the Progress Order, or null if the State has none
   */
  record StateDescription(
      String name, String label, @Nullable String description, @Nullable Integer progressOrder) {}

  /** One Transition, by the names of its States and its Event. */
  record TransitionDescription(String fromState, String event, String toState) {}

  /**
   * One Definition Version as people see it.
   *
   * @param states every State it declares, Legacy States included, lowest Progress Order first
   * @param transitions every Transition, in no promised order
   */
  record DefinitionDescription(
      String initialState, List<StateDescription> states, List<TransitionDescription> transitions) {

    public DefinitionDescription {
      states = List.copyOf(states);
      transitions = List.copyOf(transitions);
    }

    /** The State of this name, empty if this version declares none. */
    public Optional<StateDescription> state(String name) {
      return states.stream().filter(state -> state.name().equals(name)).findFirst();
    }
  }
}
