package eu.bbmri_eric.negotiator.common.exceptions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import eu.bbmri_eric.negotiator.lifecycle.LifecycleConfigurationException;
import eu.bbmri_eric.negotiator.lifecycle.graph.InvalidGraphException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The fixed 500s for a server fault the caller cannot fix: the generic one for an {@link
 * IllegalStateException}, which is how broken data surfaces, and the Lifecycle's own for broken
 * configuration. The internal message names rows, ids and State names, so it goes to the log, never
 * into the response.
 */
@ExtendWith(OutputCaptureExtension.class)
class NegotiatorExceptionHandlerTest {

  private static final String INTERNAL_MESSAGE =
      "Resource biobank:1:collection:1 of Negotiation negotiation-1 is in no State";

  private static final String CONFIGURATION_MESSAGE =
      "Definition Version 7 does not declare State IN_PROGRESS";

  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    mvc =
        MockMvcBuilders.standaloneSetup(new Thrower())
            .setControllerAdvice(new NegotiatorExceptionHandler())
            .build();
  }

  @Test
  @DisplayName("an IllegalStateException answers a fixed 500 ProblemDetail")
  void illegalState_answersAFixedProblemDetail() throws Exception {
    mvc.perform(get("/broken"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.status").value(500))
        .andExpect(jsonPath("$.title").value("Internal Server Error"))
        .andExpect(jsonPath("$.detail").value("An internal error occurred."));
  }

  @Test
  @DisplayName("an IllegalStateException is logged as an error, with its message and stack trace")
  void illegalState_isLogged(CapturedOutput output) throws Exception {
    mvc.perform(get("/broken"));

    assertThat(output.getAll())
        .contains("ERROR")
        .contains(INTERNAL_MESSAGE)
        .contains("at " + Thrower.class.getName());
  }

  /**
   * A corrupt pin surfaces as {@link InvalidGraphException}, a failed Definition Resolution as
   * {@code DefinitionResolutionException}. Code outside the Lifecycle can name neither, only their
   * base-package supertype, so the second is stood in for by another subtype of it.
   */
  @ParameterizedTest
  @ValueSource(strings = {"/invalid-graph", "/unresolvable-definition"})
  @DisplayName("broken lifecycle configuration answers its own fixed 500 ProblemDetail")
  void brokenConfiguration_answersAFixedProblemDetail(String path) throws Exception {
    mvc.perform(get(path))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.status").value(500))
        .andExpect(jsonPath("$.title").value("Lifecycle configuration error"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "The lifecycle configuration on the server is broken. Please contact an"
                        + " administrator."));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/invalid-graph", "/unresolvable-definition"})
  @DisplayName("broken lifecycle configuration is logged as an error, with its stack trace")
  void brokenConfiguration_isLogged(String path, CapturedOutput output) throws Exception {
    mvc.perform(get(path));

    assertThat(output.getAll())
        .contains("ERROR")
        .contains("Lifecycle configuration error")
        .contains(CONFIGURATION_MESSAGE)
        .contains("at " + Thrower.class.getName());
  }

  @RestController
  static class Thrower {

    @GetMapping("/broken")
    String broken() {
      throw new IllegalStateException(INTERNAL_MESSAGE);
    }

    @GetMapping("/invalid-graph")
    String invalidGraph() {
      throw new InvalidGraphException(CONFIGURATION_MESSAGE);
    }

    @GetMapping("/unresolvable-definition")
    String unresolvableDefinition() {
      throw new UnresolvableDefinition(CONFIGURATION_MESSAGE);
    }
  }

  private static final class UnresolvableDefinition extends LifecycleConfigurationException {
    UnresolvableDefinition(String message) {
      super(message);
    }
  }
}
