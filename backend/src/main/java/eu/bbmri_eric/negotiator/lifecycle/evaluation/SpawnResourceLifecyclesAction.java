package eu.bbmri_eric.negotiator.lifecycle.evaluation;

import eu.bbmri_eric.negotiator.lifecycle.ResourceLifecyclesSpawnedEvent;
import eu.bbmri_eric.negotiator.lifecycle.Spawn;
import eu.bbmri_eric.negotiator.lifecycle.graph.ActionContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Runs {@link Spawn} for the Negotiation whose Transition committed.
 *
 * <p>It is wired on every Transition that starts Resource work, including a resume, not only on
 * approval. Spawn starts only the Resources earlier runs did not, so a resume leaves running
 * Resources where they are.
 *
 * <p>When it started anything, it publishes one {@link ResourceLifecyclesSpawnedEvent} naming the
 * representatives it contacted, and never a {@code ResourceStateChangeEvent}.
 *
 * <p>It takes no params because the Negotiation's own Resources decide what to spawn, and
 * Resource-scope definitions carry no Spawn configuration.
 */
@Component
class SpawnResourceLifecyclesAction implements Action<NoParams> {

  static final String TYPE_KEY = "SPAWN_RESOURCE_LIFECYCLES";

  private final Spawn spawn;
  private final ApplicationEventPublisher publisher;

  /**
   * {@code spawn} is lazy because Spawn resolves Definition Versions, Definition Compilation needs
   * the Action catalogue, and the catalogue holds this Action. An eager reference would close that
   * loop at startup.
   */
  SpawnResourceLifecyclesAction(@Lazy Spawn spawn, ApplicationEventPublisher publisher) {
    this.spawn = spawn;
    this.publisher = publisher;
  }

  @Override
  public String typeKey() {
    return TYPE_KEY;
  }

  @Override
  public Class<NoParams> paramsType() {
    return NoParams.class;
  }

  @Override
  public void run(ActionContext context, NoParams params) {
    String negotiationId = context.evaluation().subject().negotiationId();
    Spawn.Started started = spawn.startResourceLifecycles(negotiationId);
    if (!started.isEmpty()) {
      publisher.publishEvent(
          new ResourceLifecyclesSpawnedEvent(
              this, negotiationId, started.contactedRepresentatives()));
    }
  }
}
