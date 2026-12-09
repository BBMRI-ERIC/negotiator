package eu.bbmri_eric.negotiator.lifecycle.definition;

import eu.bbmri_eric.negotiator.lifecycle.LifecycleConfigurationException;

/**
 * Definition Resolution could not name exactly one Definition Version for a piece of new work.
 *
 * <p>Resolution should always succeed, so this means the Definition Versions are misconfigured or
 * not seeded. It is thrown before anything is pinned or moved, so nothing is left half started.
 *
 * <p>The class is public so code within the Lifecycle can tell it apart from other runtime
 * failures. Code outside the Lifecycle catches its supertype, {@link
 * LifecycleConfigurationException}. The constructor is package-private so only resolution can throw
 * it. It is an {@link IllegalStateException}, so a caller gets a rolled-back 500.
 */
public class DefinitionResolutionException extends LifecycleConfigurationException {

  DefinitionResolutionException(String message) {
    super(message);
  }
}
