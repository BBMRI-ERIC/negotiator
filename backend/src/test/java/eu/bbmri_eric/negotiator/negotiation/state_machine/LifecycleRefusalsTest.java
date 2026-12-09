package eu.bbmri_eric.negotiator.negotiation.state_machine;

import static org.assertj.core.api.Assertions.assertThat;

import eu.bbmri_eric.negotiator.common.exceptions.ForbiddenRequestException;
import eu.bbmri_eric.negotiator.common.exceptions.LifecycleConflictException;
import eu.bbmri_eric.negotiator.common.exceptions.LifecycleProblemType;
import eu.bbmri_eric.negotiator.lifecycle.FailureCategory;
import eu.bbmri_eric.negotiator.lifecycle.FiringOutcome;
import eu.bbmri_eric.negotiator.lifecycle.LifecycleRef;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A refused move answers what master answered for the same refusal: 403 for missing Required
 * Authority, 409 with a problem type for the rest, and master's sentences word for word. The
 * expected sentences are the ones master's two lifecycle services build, written out here as
 * literals.
 *
 * <p>Labels are read through the pins of the seeded {@code negotiation-1} and its one Resource, so
 * the sentences come from the seeded v1 Definition Versions.
 */
@IntegrationTest(loadTestData = true)
class LifecycleRefusalsTest {

  private static final String NEGOTIATION = "negotiation-1";
  private static final String RESOURCE = "biobank:1:collection:1";
  private static final LifecycleRef NEGOTIATION_LIFECYCLE = LifecycleRef.negotiation(NEGOTIATION);
  private static final LifecycleRef RESOURCE_LIFECYCLE =
      LifecycleRef.resource(NEGOTIATION, RESOURCE);

  @Autowired LifecycleRefusals refusals;

  @Test
  @DisplayName("missing Required Authority on a Negotiation answers master's 403")
  void negotiationAuthorization_isForbidden() {
    RuntimeException answer =
        refusals.exceptionFor(
            NEGOTIATION_LIFECYCLE,
            "APPROVE",
            refused(
                FailureCategory.AUTHORIZATION,
                "REQUIRED_AUTHORITY_NOT_HELD",
                Map.of("requiredAuthority", List.of("IS_ADMIN"))));

    assertThat(answer)
        .isExactlyInstanceOf(ForbiddenRequestException.class)
        .hasMessage("You are not allowed to approve the Negotiation");
  }

  @Test
  @DisplayName("missing Required Authority on a Resource answers master's 403")
  void resourceAuthorization_isForbidden() {
    RuntimeException answer =
        refusals.exceptionFor(
            RESOURCE_LIFECYCLE,
            "CONTACT",
            refused(
                FailureCategory.AUTHORIZATION,
                "REQUIRED_AUTHORITY_NOT_HELD",
                Map.of("requiredAuthority", List.of("IS_ADMIN"))));

    assertThat(answer)
        .isExactlyInstanceOf(ForbiddenRequestException.class)
        .hasMessage("You are not allowed to contact for this Resource");
  }

  @Test
  @DisplayName("no Transition from a Negotiation's State answers master's no-transition 409")
  void negotiationNoTransition_isAConflict() {
    RuntimeException answer =
        refusals.exceptionFor(
            NEGOTIATION_LIFECYCLE,
            "PAUSE",
            refused(
                FailureCategory.NO_TRANSITION,
                "NO_TRANSITION_FOR_EVENT",
                Map.of("event", "PAUSE", "fromState", "SUBMITTED")));

    assertConflict(
        answer,
        LifecycleProblemType.NO_TRANSITION,
        "The Negotiation is Under review, and no Transition leaves that State on Pause.");
  }

  @Test
  @DisplayName("no Transition from a Resource's State answers master's no-transition 409")
  void resourceNoTransition_isAConflict() {
    RuntimeException answer =
        refusals.exceptionFor(
            RESOURCE_LIFECYCLE,
            "GRANT_ACCESS_TO_RESOURCE",
            refused(
                FailureCategory.NO_TRANSITION,
                "NO_TRANSITION_FOR_EVENT",
                Map.of("event", "GRANT_ACCESS_TO_RESOURCE", "fromState", "SUBMITTED")));

    assertConflict(
        answer,
        LifecycleProblemType.NO_TRANSITION,
        "The Resource is Submitted, and no Transition leaves that State on Grant Access to"
            + " Resource.");
  }

  @Test
  @DisplayName("an unmet Information Requirement answers master's 409")
  void unmetRequirement_isAConflict() {
    RuntimeException answer =
        refusals.exceptionFor(
            RESOURCE_LIFECYCLE,
            "CONTACT",
            refused(
                FailureCategory.UNMET_REQUIREMENT,
                "INFORMATION_REQUIREMENT_NOT_SATISFIED",
                Map.of("event", "CONTACT", "negotiationId", NEGOTIATION, "resourceId", RESOURCE)));

    assertConflict(
        answer,
        LifecycleProblemType.UNMET_REQUIREMENT,
        "Contact cannot fire for this Resource until its Information Requirement form is"
            + " submitted.");
  }

  @Test
  @DisplayName("a parent Negotiation in the wrong State answers master's 409")
  void parentNotInProgress_isAConflict() {
    RuntimeException answer =
        refusals.exceptionFor(
            RESOURCE_LIFECYCLE,
            "CONTACT",
            refused(
                FailureCategory.DOMAIN_STATE_CONFLICT,
                "PARENT_NEGOTIATION_NOT_IN_PROGRESS",
                Map.of(
                    "parentNegotiationState",
                    "PAUSED",
                    "requiredParentState",
                    List.of("IN_PROGRESS"),
                    "guard",
                    "NEGOTIATION_APPROVED")));

    assertConflict(
        answer,
        LifecycleProblemType.DOMAIN_STATE_CONFLICT,
        "Contact cannot fire while the Negotiation is Paused, only while it is In Progress.");
  }

  @Test
  @DisplayName("a Guard that admits several parent States names each of them")
  void parentNotInAnyAdmittedState_namesEachState() {
    RuntimeException answer =
        refusals.exceptionFor(
            RESOURCE_LIFECYCLE,
            "CONTACT",
            refused(
                FailureCategory.DOMAIN_STATE_CONFLICT,
                "PARENT_NEGOTIATION_NOT_IN_PROGRESS",
                Map.of(
                    "parentNegotiationState",
                    "SUBMITTED",
                    "requiredParentState",
                    List.of("IN_PROGRESS", "PAUSED"),
                    "guard",
                    "NEGOTIATION_APPROVED")));

    assertConflict(
        answer,
        LifecycleProblemType.DOMAIN_STATE_CONFLICT,
        "Contact cannot fire while the Negotiation is Under review, only while it is In Progress"
            + " or Paused.");
  }

  /**
   * A reason code with no sentence of its own, such as the Terminal Aggregation Guard's, which only
   * the system can meet today. The sentence must not leak the reason code, the Guard or any id.
   */
  @Test
  @DisplayName("a Guard refusal without its own sentence answers a fixed sentence")
  void otherGuardRefusal_answersAFixedSentence() {
    RuntimeException answer =
        refusals.exceptionFor(
            NEGOTIATION_LIFECYCLE,
            "AUTO_CONCLUDE",
            refused(
                FailureCategory.DOMAIN_STATE_CONFLICT,
                "RESOURCES_STILL_RUNNING",
                Map.of(
                    "unfinishedResourceIds", List.of(RESOURCE), "guard", "TERMINAL_AGGREGATION")));

    assertConflict(
        answer,
        LifecycleProblemType.DOMAIN_STATE_CONFLICT,
        "This Event cannot fire in the current state of the Negotiation.");
  }

  @ParameterizedTest
  @EnumSource(FailureCategory.class)
  @DisplayName("an unknown reason code answers its category's status with a fixed sentence")
  void unknownReasonCode_answersTheCategoryWithAFixedSentence(FailureCategory category) {
    RuntimeException answer =
        refusals.exceptionFor(
            RESOURCE_LIFECYCLE,
            "CONTACT",
            refused(category, "SOME_FUTURE_REASON", Map.of("resourceId", RESOURCE)));

    if (category == FailureCategory.AUTHORIZATION) {
      assertThat(answer).isExactlyInstanceOf(ForbiddenRequestException.class);
    } else {
      assertThat(answer).isExactlyInstanceOf(LifecycleConflictException.class);
      assertThat(((LifecycleConflictException) answer).getType().name()).isEqualTo(category.name());
    }
    assertThat(answer.getMessage())
        .isNotBlank()
        .doesNotContain("SOME_FUTURE_REASON")
        .doesNotContain(RESOURCE)
        .doesNotContain("CONTACT")
        .doesNotContain("Contact");
  }

  /**
   * An Event the pinned Definition Version does not declare has no label, and no sentence can name
   * it. Master failed with {@link IllegalArgumentException} (400) for an Event its enums did not
   * hold, and so does this, for {@code START} and {@code RETURN_FOR_RESUBMISSION} too: v1 declares
   * neither. A controller refuses such a name before it reaches a service anyway.
   */
  @ParameterizedTest(name = "{1}")
  @MethodSource("eventsThePinnedVersionDoesNotDeclare")
  @DisplayName("an Event the pinned version does not declare fails with IllegalArgumentException")
  void undeclaredEvent_failsWithIllegalArgument(LifecycleRef lifecycle, String event) {
    assertThat(
            refusals.exceptionFor(
                lifecycle,
                event,
                refused(
                    FailureCategory.NO_TRANSITION,
                    "UNKNOWN_EVENT",
                    Map.of("event", event, "definitionVersionId", 1L))))
        .isExactlyInstanceOf(IllegalArgumentException.class);
  }

  static Stream<Arguments> eventsThePinnedVersionDoesNotDeclare() {
    return Stream.of(
        Arguments.of(NEGOTIATION_LIFECYCLE, "START"),
        Arguments.of(RESOURCE_LIFECYCLE, "RETURN_FOR_RESUBMISSION"),
        Arguments.of(RESOURCE_LIFECYCLE, "NOT_AN_EVENT"));
  }

  /**
   * The Guard's parent States are Wiring configuration, never checked against a Negotiation
   * definition, so one the parent's pinned version does not declare has no label to name.
   */
  @Test
  @DisplayName("a parent State the Negotiation's version does not declare answers a fixed sentence")
  void parentStateTheNegotiationDoesNotDeclare_answersAFixedSentence() {
    RuntimeException answer =
        refusals.exceptionFor(
            RESOURCE_LIFECYCLE,
            "CONTACT",
            refused(
                FailureCategory.DOMAIN_STATE_CONFLICT,
                "PARENT_NEGOTIATION_NOT_IN_PROGRESS",
                Map.of(
                    "parentNegotiationState",
                    "PAUSED",
                    "requiredParentState",
                    List.of("NOT_A_NEGOTIATION_STATE"),
                    "guard",
                    "NEGOTIATION_APPROVED")));

    assertConflict(
        answer,
        LifecycleProblemType.DOMAIN_STATE_CONFLICT,
        "This Event cannot fire in the current state of the Negotiation.");
  }

  private static FiringOutcome.Refused refused(
      FailureCategory category, String reasonCode, Map<String, Object> details) {
    return new FiringOutcome.Refused(category, reasonCode, details);
  }

  private static void assertConflict(
      RuntimeException answer, LifecycleProblemType type, String sentence) {
    assertThat(answer).isExactlyInstanceOf(LifecycleConflictException.class).hasMessage(sentence);
    assertThat(((LifecycleConflictException) answer).getType()).isEqualTo(type);
  }
}
