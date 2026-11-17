package eu.bbmri_eric.negotiator.util;

import eu.bbmri_eric.negotiator.lifecycle.LifecycleReferences;
import jakarta.persistence.EntityManager;
import java.util.List;

/**
 * The Definition Versions the migrations seed, for tests that build and store Negotiations by hand
 * in a context that has only the persistence layer. Every stored Negotiation carries a Definition
 * Version Pin, and every Lifecycle Record references a State row, so such a test needs both.
 */
public final class SeededLifecycle {

  private SeededLifecycle() {}

  /** The row id of the active Negotiation Definition Version, to pin a Negotiation to. */
  public static long negotiationVersion(EntityManager entityManager) {
    return ((Number)
            entityManager
                .createNativeQuery(
                    "SELECT id FROM lifecycle_definition WHERE scope = 'NEGOTIATION' AND active")
                .getSingleResult())
        .longValue();
  }

  /** The row id of the active version of the Global Default Family. */
  public static long resourceVersion(EntityManager entityManager) {
    return ((Number)
            entityManager
                .createNativeQuery(
                    "SELECT id FROM lifecycle_definition"
                        + " WHERE scope = 'RESOURCE' AND active AND is_global_default")
                .getSingleResult())
        .longValue();
  }

  /**
   * Answers what the application's {@link LifecycleReferences} answers, over the stored rows, for a
   * context without the Lifecycle's services.
   */
  public static LifecycleReferences lifecycleReferences(EntityManager entityManager) {
    return new LifecycleReferences() {
      @Override
      public long pinForNewNegotiation() {
        return negotiationVersion(entityManager);
      }

      @Override
      public long pinForNewResourceLink() {
        return resourceVersion(entityManager);
      }

      @Override
      public long stateId(long definitionVersionId, String stateName) {
        List<?> ids =
            entityManager
                .createNativeQuery(
                    "SELECT id FROM state WHERE lifecycle_definition_id = ?1 AND name = ?2")
                .setParameter(1, definitionVersionId)
                .setParameter(2, stateName)
                .getResultList();
        if (ids.isEmpty()) {
          throw new IllegalStateException(
              "Definition Version %d declares no State named %s"
                  .formatted(definitionVersionId, stateName));
        }
        return ((Number) ids.getFirst()).longValue();
      }

      @Override
      public long stateIdInActiveResourceVersion(String stateName) {
        return stateId(resourceVersion(entityManager), stateName);
      }

      @Override
      public NamedState state(long stateId) {
        Object[] row =
            (Object[])
                entityManager
                    .createNativeQuery("SELECT name, label FROM state WHERE id = ?1")
                    .setParameter(1, stateId)
                    .getSingleResult();
        return new NamedState((String) row[0], (String) row[1]);
      }
    };
  }
}
