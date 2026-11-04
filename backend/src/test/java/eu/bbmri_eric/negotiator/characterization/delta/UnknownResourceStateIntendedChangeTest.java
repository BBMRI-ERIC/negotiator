package eu.bbmri_eric.negotiator.characterization.delta;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import eu.bbmri_eric.negotiator.util.IntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * {@code GET /v3/resource-lifecycle/states/{state}} reads the active Resource Definition Version,
 * so an unknown name no longer fails while binding a Java enum. Under Spring Statemachine the 400's
 * detail was {@code Enum.valueOf}'s message, {@code No enum constant <fully qualified enum
 * class>.NOT_A_STATE}; it now names the Resource State and no class. Status, title and content type
 * stay, and the name still matches case-sensitively.
 *
 * <p>The Negotiation State endpoint still binds its enum, so {@code LifecycleMetadataEndpointsTest}
 * keeps pinning the old detail there.
 */
@IntegrationTest(loadTestData = true)
@AutoConfigureMockMvc
@Tag(IntendedDelta.TAG)
class UnknownResourceStateIntendedChangeTest {

  private static final String RESOURCE_STATES = "/v3/resource-lifecycle/states";

  @Autowired MockMvc mockMvc;

  @Test
  @DisplayName("an unknown Resource State is a 400 that names the State and no enum class")
  void unknownResourceState_namesTheStateAndNoClass() throws Exception {
    mockMvc
        .perform(MockMvcRequestBuilders.get(RESOURCE_STATES + "/NOT_A_STATE"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentType("application/json"))
        .andExpect(jsonPath("$.title").value("Bad request."))
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.detail").value("Unknown Resource State: NOT_A_STATE"));
  }
}
