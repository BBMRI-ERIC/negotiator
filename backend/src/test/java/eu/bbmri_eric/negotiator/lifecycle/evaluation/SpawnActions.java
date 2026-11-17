package eu.bbmri_eric.negotiator.lifecycle.evaluation;

import eu.bbmri_eric.negotiator.lifecycle.Spawn;
import java.util.Set;

/** Builds the Spawn Action for tests that need only its type key and params type. */
final class SpawnActions {

  private SpawnActions() {}

  /** A Spawn Action whose Spawn starts nothing. */
  static SpawnResourceLifecyclesAction startingNothing() {
    return new SpawnResourceLifecyclesAction(
        negotiationId -> new Spawn.Started(Set.of(), Set.of()), event -> {});
  }
}
