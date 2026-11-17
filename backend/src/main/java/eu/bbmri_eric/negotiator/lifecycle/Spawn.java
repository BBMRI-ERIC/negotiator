package eu.bbmri_eric.negotiator.lifecycle;

import java.util.Set;

/**
 * Spawn: starts a Negotiation's Resource Lifecycles.
 *
 * <p>It pins every Resource of the Negotiation that has no Definition Version Pin yet, and sets a
 * State on every Resource that has none: {@code REPRESENTATIVE_CONTACTED} when the Resource has a
 * representative, {@code REPRESENTATIVE_UNREACHABLE} when it has none, or the pinned definition's
 * initial State when that definition lacks the Well-known State. A Resource that already holds a
 * pin or a State keeps it, so running Spawn again starts only what earlier runs did not.
 *
 * <p>Starting a Lifecycle writes the State and its Lifecycle Record, but publishes no {@code
 * ResourceStateChangeEvent}: it is not a move between States. Telling anyone about it is the
 * caller's business.
 *
 * <p>A Negotiation with no pin of its own predates pinning. Its Resources are started as before,
 * and Spawn leaves them without a pin.
 */
public interface Spawn {

  /**
   * Starts every Resource Lifecycle of the Negotiation that has not started.
   *
   * <p>Runs in the caller's transaction, and resolves the Definition Version before it writes
   * anything, so a resolution failure leaves no Resource partially started.
   *
   * @throws eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException if no Negotiation
   *     has this id
   * @throws eu.bbmri_eric.negotiator.lifecycle.definition.DefinitionResolutionException if a
   *     Resource needs a pin and no Definition Version can be resolved for it
   */
  Started startResourceLifecycles(String negotiationId);

  /**
   * What one run started.
   *
   * @param resources the source ids of the Resources this run gave a State
   * @param contactedRepresentatives the person ids of the representatives of those Resources
   */
  record Started(Set<String> resources, Set<Long> contactedRepresentatives) {

    public Started {
      resources = Set.copyOf(resources);
      contactedRepresentatives = Set.copyOf(contactedRepresentatives);
    }

    public boolean isEmpty() {
      return resources.isEmpty();
    }
  }
}
