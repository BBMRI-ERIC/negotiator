package eu.bbmri_eric.negotiator.negotiation.state_machine.resource;

import eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException;
import eu.bbmri_eric.negotiator.common.exceptions.WrongRequestException;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

/**
 * This interface provides a specification for Lifecycle management operations on a Resource level.
 *
 * <p>States and Events pass through this interface as names, so callers never touch a Lifecycle
 * enum.
 */
public interface ResourceLifecycleService {

  /**
   * Returns the names of all possible events that can be sent for this resource negotiation
   *
   * @param negotiationId that is of interest
   * @param resourceId that is of interest
   * @return a set of all possible event names
   */
  Set<String> getPossibleEvents(String negotiationId, String resourceId)
      throws EntityNotFoundException;

  /**
   * Returns the names of the events that could be sent for this resource negotiation once every
   * Information Requirement on them is met. A Requirement Hint is shown only for an event in this
   * set, so a caller is never pointed at a form for an event they would not be offered anyway.
   *
   * @param negotiationId that is of interest
   * @param resourceId that is of interest
   * @return the event names, answered for the same cases as {@link #getPossibleEvents}
   */
  Set<String> getPossibleEventsIfRequirementsMet(String negotiationId, String resourceId)
      throws EntityNotFoundException;

  /**
   * Send an event to a particular resource negotiation
   *
   * @param event the name of the Lifecycle Event to send
   * @return the name of the new state
   * @throws NoSuchElementException In case the combination of Negotiation and Resource was not
   *     found
   */
  String sendEvent(String negotiationId, String resourceId, String event)
      throws WrongRequestException, EntityNotFoundException;

  /**
   * Get a tree like diagram of the state machine configuration.
   *
   * @return a nested object
   */
  public Map<String, Object> getStateMachineDiagram();
}
