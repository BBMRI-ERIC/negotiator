package eu.bbmri_eric.negotiator.common.exceptions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The generic 500 for an {@link IllegalStateException}, which is how broken data and broken
 * configuration surface: a server fault the caller cannot fix. The internal message names rows, ids
 * and State names, so it goes to the log, never into the response.
 */
@ExtendWith(OutputCaptureExtension.class)
class NegotiatorExceptionHandlerTest {

  private static final String INTERNAL_MESSAGE =
      "Resource biobank:1:collection:1 of Negotiation negotiation-1 is in no State";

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

  @RestController
  static class Thrower {

    @GetMapping("/broken")
    String broken() {
      throw new IllegalStateException(INTERNAL_MESSAGE);
    }
  }
}
