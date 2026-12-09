package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import eu.bbmri_eric.negotiator.common.exceptions.EntityNotFoundException;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions.Description;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions.PinnedVersion;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions.StateDescription;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleDescriptions.TransitionDescription;
import eu.bbmri_eric.negotiator.negotiation.NegotiationRepository;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * What the seeded v1 Definition Versions show people, read through a Lifecycle's pin or, for the
 * public metadata, from the active Resource version.
 *
 * <p>The subjects are the seeded {@code negotiation-1}, IN_PROGRESS, whose one Resource {@code
 * biobank:1:collection:1} is pinned, and {@code negotiation-5}, SUBMITTED, whose Resource {@code
 * biobank:1:collection:2} has no pin.
 */
@IntegrationTest(loadTestData = true)
class LifecycleDescriptionsIntegrationTest {

  private static final String RUNNING = "negotiation-1";
  private static final String PINNED_RESOURCE = "biobank:1:collection:1";
  private static final String UNDER_REVIEW = "negotiation-5";
  private static final String UNPINNED_RESOURCE = "biobank:1:collection:2";

  @Autowired LifecycleDescriptions descriptions;
  @Autowired JdbcTemplate jdbc;
  @MockitoSpyBean NegotiationRepository negotiations;

  @Test
  @DisplayName("a Negotiation's Event and State are read through its pin")
  void negotiationEventAndState_areReadThroughThePin() {
    LifecycleRef negotiation = LifecycleRef.negotiation(RUNNING);

    assertThat(descriptions.event(negotiation, "APPROVE"))
        .contains(new Description("APPROVE", "Approve", "Approve the negotiation"));
    assertThat(descriptions.state(negotiation, "SUBMITTED"))
        .contains(
            new Description(
                "SUBMITTED", "Under review", "The negotiation has been submitted for review"));
  }

  @Test
  @DisplayName("a Resource's Event and State are read through its link's pin")
  void resourceEventAndState_areReadThroughTheLinksPin() {
    LifecycleRef resource = LifecycleRef.resource(RUNNING, PINNED_RESOURCE);

    assertThat(descriptions.event(resource, "STEP_AWAY"))
        .contains(
            new Description(
                "STEP_AWAY", "Step Away", "Step away. Not interested in collaboration"));
    assertThat(descriptions.state(resource, "RESOURCE_UNAVAILABLE_WILLING_TO_COLLECT"))
        .contains(
            new Description(
                "RESOURCE_UNAVAILABLE_WILLING_TO_COLLECT",
                "Resource Unavailable, Willing to Collect",
                "The resource is unavailable at this time, but the organization is willing to"
                    + " collect it and make it available for access"));
  }

  @Test
  @DisplayName(
      "a name the pinned version does not declare, or declares in the other scope, is empty")
  void undeclaredNames_areEmpty() {
    LifecycleRef negotiation = LifecycleRef.negotiation(RUNNING);
    LifecycleRef resource = LifecycleRef.resource(RUNNING, PINNED_RESOURCE);

    assertThat(descriptions.event(negotiation, "START")).isEmpty();
    assertThat(descriptions.event(negotiation, "CONTACT")).isEmpty();
    assertThat(descriptions.event(resource, "RETURN_FOR_RESUBMISSION")).isEmpty();
    assertThat(descriptions.state(resource, "IN_PROGRESS")).isEmpty();
  }

  @Test
  @DisplayName("an edited label shows on the next read")
  @DirtiesContext
  void anEditedLabel_showsOnTheNextRead() {
    jdbc.update(
        "UPDATE state SET label = 'Talking to the biobank' WHERE name = 'REPRESENTATIVE_CONTACTED'");

    assertThat(
            descriptions
                .state(LifecycleRef.resource(RUNNING, PINNED_RESOURCE), "REPRESENTATIVE_CONTACTED")
                .map(Description::label))
        .contains("Talking to the biobank");
  }

  @Test
  @DisplayName("a link with no pin is an Unstarted Lifecycle, and unknown ids are not found")
  void unpinnedOrUnknown_failAsLifecycleEventsDoes() {
    assertThatThrownBy(
            () ->
                descriptions.event(
                    LifecycleRef.resource(UNDER_REVIEW, UNPINNED_RESOURCE), "CONTACT"))
        .isInstanceOf(UnstartedLifecycleException.class);
    assertThatThrownBy(() -> descriptions.event(LifecycleRef.negotiation("no-such"), "APPROVE"))
        .isInstanceOf(EntityNotFoundException.class);
    assertThatThrownBy(
            () ->
                descriptions.state(LifecycleRef.resource(RUNNING, "no:such:resource"), "SUBMITTED"))
        .isInstanceOf(EntityNotFoundException.class);
  }

  @Test
  @DisplayName("labels read through one Lifecycle's pinned version read its pin once")
  void pinnedVersion_readsThePinOnceForEveryLabel() {
    clearInvocations(negotiations);
    PinnedVersion pinned =
        descriptions.pinnedVersion(LifecycleRef.resource(RUNNING, PINNED_RESOURCE));

    assertThat(pinned.event("CONTACT")).map(Description::label).contains("Contact");
    assertThat(pinned.event("STEP_AWAY")).map(Description::label).contains("Step Away");
    assertThat(pinned.event("APPROVE")).isEmpty();
    assertThat(pinned.state("SUBMITTED")).map(Description::label).isPresent();

    verify(negotiations, times(1)).findById(RUNNING);
  }

  @Test
  @DisplayName(
      "a pinned version reads the pin at its first lookup, and fails there as a lookup through the"
          + " Lifecycle does")
  void pinnedVersion_failsAtItsFirstLookup() {
    PinnedVersion unpinned =
        descriptions.pinnedVersion(LifecycleRef.resource(UNDER_REVIEW, UNPINNED_RESOURCE));
    PinnedVersion missing = descriptions.pinnedVersion(LifecycleRef.negotiation("no-such"));

    assertThatThrownBy(() -> unpinned.event("CONTACT"))
        .isInstanceOf(UnstartedLifecycleException.class);
    assertThatThrownBy(() -> missing.state("SUBMITTED"))
        .isInstanceOf(EntityNotFoundException.class);
  }

  @Test
  @DisplayName("an Event name is checked against the pin, else the active version of its scope")
  void eventPinnedOrActive_readsThePinElseTheActiveVersion() {
    assertThat(descriptions.eventPinnedOrActive(LifecycleRef.negotiation(RUNNING), "APPROVE"))
        .map(Description::label)
        .contains("Approve");
    assertThat(descriptions.eventPinnedOrActive(LifecycleRef.negotiation(RUNNING), "START"))
        .isEmpty();
    assertThat(
            descriptions.eventPinnedOrActive(
                LifecycleRef.resource(UNDER_REVIEW, UNPINNED_RESOURCE), "CONTACT"))
        .map(Description::label)
        .contains("Contact");
    assertThat(
            descriptions.eventPinnedOrActive(
                LifecycleRef.resource(UNDER_REVIEW, UNPINNED_RESOURCE), "RETURN_FOR_RESUBMISSION"))
        .isEmpty();
    assertThat(descriptions.eventPinnedOrActive(LifecycleRef.negotiation("no-such"), "APPROVE"))
        .map(Description::label)
        .contains("Approve");
    assertThat(
            descriptions.eventPinnedOrActive(
                LifecycleRef.resource(RUNNING, "no:such:resource"), "APPROVE"))
        .as("a Negotiation Event is not a Resource Event")
        .isEmpty();
  }

  @Test
  @DisplayName("Negotiation State names are those a Negotiation-scope version declares")
  void negotiationStateNames_comeFromNegotiationScopeVersions() {
    assertThat(descriptions.isNegotiationStateName("PAUSED")).isTrue();
    assertThat(descriptions.isNegotiationStateName("RESOURCE_AVAILABLE")).isFalse();
    assertThat(descriptions.isNegotiationStateName("paused")).isFalse();
  }

  @Test
  @DisplayName("the active Resource version lists every State in Progress Order, Legacy included")
  void activeResourceDefinition_listsEveryStateInProgressOrder() {
    var definition = descriptions.activeResourceDefinition();

    assertThat(definition.initialState()).isEqualTo("SUBMITTED");
    assertThat(definition.states())
        .extracting(StateDescription::name)
        .containsExactly(
            "SUBMITTED",
            "REPRESENTATIVE_UNREACHABLE",
            "REPRESENTATIVE_CONTACTED",
            "RETURNED_FOR_RESUBMISSION",
            "CHECKING_AVAILABILITY",
            "RESOURCE_UNAVAILABLE_WILLING_TO_COLLECT",
            "RESOURCE_UNAVAILABLE",
            "RESOURCE_AVAILABLE",
            "ACCESS_CONDITIONS_INDICATED",
            "ACCESS_CONDITIONS_MET",
            "RESOURCE_NOT_MADE_AVAILABLE",
            "RESOURCE_MADE_AVAILABLE");
    assertThat(definition.state("RESOURCE_AVAILABLE"))
        .contains(
            new StateDescription(
                "RESOURCE_AVAILABLE",
                "Resource Available",
                "The resource is available for access",
                7));
    assertThat(definition.transitions())
        .hasSize(13)
        .contains(
            new TransitionDescription(
                "REPRESENTATIVE_CONTACTED", "STEP_AWAY", "RESOURCE_UNAVAILABLE"));
  }
}
