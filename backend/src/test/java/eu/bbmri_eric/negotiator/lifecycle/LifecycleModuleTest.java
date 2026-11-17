package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;

import eu.bbmri_eric.negotiator.NegotiatorApplication;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/**
 * The Lifecycle is a closed Spring Modulith module: only the types in its base package are its
 * interface. Its subpackages, the definition rows, the Compiled Graph, the Transition Evaluator and
 * Event Firing's internals, are its implementation, and no other module may name them.
 */
class LifecycleModuleTest {

  @Test
  void otherModulesUseTheLifecycleOnlyThroughItsBasePackage() {
    var violations = ApplicationModules.of(NegotiatorApplication.class).detectViolations();

    assertThat(violations.getMessages())
        .filteredOn(message -> message.contains("non-exposed type"))
        .filteredOn(message -> message.contains("within module 'lifecycle'"))
        .isEmpty();
  }
}
