package eu.bbmri_eric.negotiator.lifecycle;

/**
 * What code outside the Lifecycle may know of its Definition Versions: the ids it stores and the
 * names behind them. A Negotiation and its links store a Definition Version Pin, and a Lifecycle
 * Record stores the id of the State it reached, each as a plain id rather than an association, so
 * no read path outside the Lifecycle traverses into a Definition Version's graph.
 *
 * <p>A State name the version does not declare is a broken configuration, not a refusal, so the
 * lookups by name throw an {@link IllegalStateException} ({@code InvalidGraphException}) rather
 * than return an absence. Definition Resolution that cannot name exactly one version throws {@code
 * DefinitionResolutionException}. Neither is mapped to a status, so a caller answers 500.
 */
public interface LifecycleReferences {

  /**
   * The Definition Version a new Negotiation's Lifecycle runs under, to be recorded as its
   * Definition Version Pin: the active version of the sole Negotiation-scope Definition Family.
   */
  long pinForNewNegotiation();

  /**
   * The Definition Version a Resource's Lifecycle runs under, to be recorded as the Definition
   * Version Pin of its NegotiationResourceLink when that Lifecycle begins: the active version of
   * the Global Default Family.
   */
  long pinForNewResourceLink();

  /**
   * The row id of the State named {@code stateName} in one Definition Version, typically a
   * Definition Version Pin.
   *
   * @throws IllegalStateException if that version declares no State of that name
   */
  long stateId(long definitionVersionId, String stateName);

  /**
   * The row id of the State named {@code stateName} in the active Definition Version of the
   * Resource's family, for a Record on an Unstarted Lifecycle, which has no pin to look in. The
   * State names history only: nothing is pinned.
   *
   * @throws IllegalStateException if that version declares no State of that name
   */
  long stateIdInActiveResourceVersion(String stateName);

  /**
   * The name and label of the State with this row id, as they are now, so editing a label changes
   * past timeline text.
   *
   * @throws IllegalStateException if no State has this id
   */
  NamedState state(long stateId);

  /**
   * A State as history shows it.
   *
   * @param name the key code compares against, such as a Well-known State
   * @param label what people see
   */
  record NamedState(String name, String label) {}
}
