package eu.bbmri_eric.negotiator.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import eu.bbmri_eric.negotiator.negotiation.state_machine.negotiation.NegotiationStateChangeEvent;
import eu.bbmri_eric.negotiator.negotiation.state_machine.resource.ResourceStateChangeEvent;
import eu.bbmri_eric.negotiator.util.IntegrationTest;
import eu.bbmri_eric.negotiator.util.WithMockNegotiatorUser;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The contract of {@link LifecycleEvents}, the Lifecycle's offer of Event Firing to other modules,
 * against the seeded v1 Definition Versions.
 *
 * <p>The test imports nothing from the Lifecycle's subpackages, so it uses the module the way other
 * modules must: through its base package alone. If it compiles, the base package is enough to fire,
 * list, and tell a refusal, an Unstarted Lifecycle and a broken configuration apart.
 *
 * <p>The subject is the seeded {@code negotiation-1}: {@code IN_PROGRESS}, created by 108, pinned
 * to {@code default-negotiation} v1, with Resource {@code biobank:1:collection:1} (row 4) at {@code
 * SUBMITTED}, pinned to {@code default-resource} v1 and represented by 103 and 109. Admin is 101.
 * The caller is whoever is signed in.
 *
 * <p>{@code @DirtiesContext} runs after every method, because the tests move Lifecycles and edit
 * the definition rows. Flyway cleans and migrates on every context build.
 */
@IntegrationTest(loadTestData = true)
@RecordApplicationEvents
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class LifecycleEventsIntegrationTest {

  private static final String NEGOTIATION = "negotiation-1";
  private static final String RESOURCE = "biobank:1:collection:1";
  private static final long RESOURCE_ROW_ID = 4L;

  /** A Resource the seed does not link to {@code negotiation-1}. */
  private static final long ANOTHER_RESOURCE_ROW_ID = 5L;

  private static final long ADMIN = 101L;
  private static final long CREATOR = 108L;
  private static final long REPRESENTATIVE = 109L;

  @Autowired LifecycleEvents lifecycleEvents;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;
  @Autowired PlatformTransactionManager transactionManager;

  // ---------------------------------------------------------------- Negotiation scope

  @Test
  @WithMockNegotiatorUser(id = CREATOR)
  @DisplayName("the creator pauses the Negotiation, and the move is committed")
  void fire_atTheNegotiation_whenPermitted_movesIt() {
    FiringOutcome outcome = lifecycleEvents.fire(LifecycleRef.negotiation(NEGOTIATION), "PAUSE");

    assertThat(outcome).isEqualTo(new FiringOutcome.Moved("IN_PROGRESS", "PAUSED"));
    assertThat(negotiationState()).isEqualTo("PAUSED");
  }

  @Test
  @WithMockNegotiatorUser(id = REPRESENTATIVE)
  @DisplayName("a representative may not pause the Negotiation: refused as data, nothing moved")
  void fire_atTheNegotiation_whenTheCallerLacksAuthority_isRefused() {
    FiringOutcome outcome = lifecycleEvents.fire(LifecycleRef.negotiation(NEGOTIATION), "PAUSE");

    assertThat(outcome)
        .isEqualTo(
            new FiringOutcome.Refused(
                FailureCategory.AUTHORIZATION,
                "REQUIRED_AUTHORITY_NOT_HELD",
                Map.of("requiredAuthority", List.of("IS_ADMIN", "IS_CREATOR"))));
    assertThat(negotiationState()).isEqualTo("IN_PROGRESS");
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("an Event with no Transition from the current State is refused with that State")
  void fire_atTheNegotiation_withNoTransition_isRefusedWithTheState() {
    FiringOutcome outcome = lifecycleEvents.fire(LifecycleRef.negotiation(NEGOTIATION), "APPROVE");

    assertThat(outcome)
        .isEqualTo(
            new FiringOutcome.Refused(
                FailureCategory.NO_TRANSITION,
                "NO_TRANSITION_FOR_EVENT",
                Map.of("event", "APPROVE", "fromState", "IN_PROGRESS")));
    assertThat(negotiationState()).isEqualTo("IN_PROGRESS");
  }

  @Test
  @WithMockNegotiatorUser(id = CREATOR)
  @DisplayName("the creator's Possible Events at the Negotiation")
  void possibleEvents_atTheNegotiation_areTheCreatorsOwn() {
    assertThat(lifecycleEvents.possibleEvents(LifecycleRef.negotiation(NEGOTIATION)))
        .as("everything the creator may fire from IN_PROGRESS, and not the System Event")
        .containsExactlyInAnyOrder("PAUSE", "ABANDON", "CONCLUDE");
  }

  @Test
  @WithMockNegotiatorUser(id = CREATOR)
  @DisplayName("a move fired with a Post id names that Post on its state change")
  void fire_atTheNegotiation_withAPostId_namesThePostOnTheStateChange() {
    FiringOutcome outcome =
        lifecycleEvents.fire(LifecycleRef.negotiation(NEGOTIATION), "PAUSE", "post-1");

    assertThat(outcome).isEqualTo(new FiringOutcome.Moved("IN_PROGRESS", "PAUSED"));
    assertThat(events.stream(NegotiationStateChangeEvent.class))
        .singleElement()
        .extracting(NegotiationStateChangeEvent::getPostId)
        .isEqualTo("post-1");
  }

  // ---------------------------------------------------------------- Resource scope

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("a Post id for a Resource's Lifecycle is refused before anything moves")
  void fire_atTheResource_withAPostId_isAnIllegalArgument() {
    assertThatThrownBy(() -> lifecycleEvents.fire(theResource(), "CONTACT", "post-1"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(resourceState()).isEqualTo("SUBMITTED");
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("an admin contacts the Resource's representatives, and the move is committed")
  void fire_atTheResource_whenPermitted_movesIt() {
    FiringOutcome outcome = lifecycleEvents.fire(theResource(), "CONTACT");

    assertThat(outcome).isEqualTo(new FiringOutcome.Moved("SUBMITTED", "REPRESENTATIVE_CONTACTED"));
    assertThat(resourceState()).isEqualTo("REPRESENTATIVE_CONTACTED");
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN)
  @DisplayName("authority comes from the token: the admin's person without ROLE_ADMIN is refused")
  void fire_atTheResource_readsAuthorityFromTheToken() {
    FiringOutcome outcome = lifecycleEvents.fire(theResource(), "CONTACT");

    assertThat(outcome).isInstanceOf(FiringOutcome.Refused.class);
    assertThat(((FiringOutcome.Refused) outcome).category())
        .isEqualTo(FailureCategory.AUTHORIZATION);
    assertThat(resourceState()).isEqualTo("SUBMITTED");
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("Possible Events at the Resource leave out a requirement-blocked Event")
  void possibleEvents_atTheResource_leaveOutARequirementBlockedEvent() {
    requireInformationFor("CONTACT");

    assertThat(lifecycleEvents.possibleEvents(theResource()))
        .containsExactly("MARK_AS_UNREACHABLE");
    assertThat(lifecycleEvents.possibleEventsIfRequirementsMet(theResource()))
        .as("once the form is on file, the admin could contact the representatives")
        .containsExactlyInAnyOrder("CONTACT", "MARK_AS_UNREACHABLE");
  }

  // ---------------------------------------------------------------- Override

  @Test
  @DisplayName(
      "an Override writes the State and its Record and announces OVERRIDE, judging nothing")
  void override_insideATransaction_writesTheStateAndAnnouncesIt() {
    int recordsBefore = resourceRecords();

    inATransaction(
        () -> lifecycleEvents.override(theResourceLifecycle(), "RESOURCE_MADE_AVAILABLE"));

    assertThat(resourceState())
        .as("no Transition leads there from SUBMITTED, and no one is signed in: no gate runs")
        .isEqualTo("RESOURCE_MADE_AVAILABLE");
    assertThat(resourceRecords()).isEqualTo(recordsBefore + 1);
    assertThat(events.stream(ResourceStateChangeEvent.class))
        .singleElement()
        .satisfies(
            change -> {
              assertThat(change.getNegotiationId()).isEqualTo(NEGOTIATION);
              assertThat(change.getResourceId()).isEqualTo(RESOURCE);
              assertThat(change.getFromState()).isEqualTo("SUBMITTED");
              assertThat(change.getToState()).isEqualTo("RESOURCE_MADE_AVAILABLE");
              assertThat(change.getEvent()).isEqualTo("OVERRIDE");
            });
  }

  @Test
  @DisplayName("an Override outside a transaction is refused before anything is written")
  void override_outsideATransaction_isRefused() {
    assertThatThrownBy(
            () -> lifecycleEvents.override(theResourceLifecycle(), "RESOURCE_MADE_AVAILABLE"))
        .isInstanceOf(IllegalTransactionStateException.class);
    assertThat(resourceState()).isEqualTo("SUBMITTED");
    assertThat(events.stream(ResourceStateChangeEvent.class)).isEmpty();
  }

  @Test
  @DisplayName("an Override onto a link with no pin is broken data, and nothing is announced")
  void override_onALinkWithNoPin_isAnIllegalState() {
    jdbc.update(
        "update negotiation_resource_link set lifecycle_definition_id = null"
            + " where negotiation_id = ? and resource_id = ?",
        NEGOTIATION,
        RESOURCE_ROW_ID);

    assertThatThrownBy(
            () ->
                inATransaction(
                    () ->
                        lifecycleEvents.override(
                            theResourceLifecycle(), "RESOURCE_MADE_AVAILABLE")))
        .isInstanceOf(IllegalStateException.class);
    assertThat(resourceState()).isEqualTo("SUBMITTED");
    assertThat(events.stream(ResourceStateChangeEvent.class)).isEmpty();
  }

  // ---------------------------------------------------------------- What cannot be judged

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("a link with no pin is an Unstarted Lifecycle")
  void aLinkWithNoPin_isAnUnstartedLifecycle() {
    jdbc.update(
        "update negotiation_resource_link set lifecycle_definition_id = null"
            + " where negotiation_id = ? and resource_id = ?",
        NEGOTIATION,
        RESOURCE_ROW_ID);

    assertThatThrownBy(() -> lifecycleEvents.fire(theResource(), "CONTACT"))
        .isInstanceOf(UnstartedLifecycleException.class);
    assertThatThrownBy(() -> lifecycleEvents.possibleEvents(theResource()))
        .isInstanceOf(UnstartedLifecycleException.class);
    assertThatThrownBy(() -> lifecycleEvents.possibleEventsIfRequirementsMet(theResource()))
        .isInstanceOf(UnstartedLifecycleException.class);
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("a caller may answer an Unstarted listing and still commit its own transaction")
  void anUnstartedListing_leavesTheCallersTransactionCommittable() {
    jdbc.update(
        "update negotiation_resource_link set lifecycle_definition_id = null"
            + " where negotiation_id = ? and resource_id = ?",
        NEGOTIATION,
        RESOURCE_ROW_ID);

    inATransaction(
        () -> {
          assertThatThrownBy(() -> lifecycleEvents.possibleEvents(theResource()))
              .isInstanceOf(UnstartedLifecycleException.class);
          assertThatThrownBy(() -> lifecycleEvents.possibleEventsIfRequirementsMet(theResource()))
              .isInstanceOf(UnstartedLifecycleException.class);
        });
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("a pin to a Definition Version that does not compile is a broken configuration")
  void aPinToAVersionThatDoesNotCompile_isABrokenConfiguration() {
    DefinitionRows rows = new DefinitionRows(jdbc);
    long broken = rows.writeVersion("broken-resource", "RESOURCE", 1, false, false);
    rows.writeState(broken, "SUBMITTED", false, false);
    jdbc.update(
        "update negotiation_resource_link set lifecycle_definition_id = ?"
            + " where negotiation_id = ? and resource_id = ?",
        broken,
        NEGOTIATION,
        RESOURCE_ROW_ID);

    assertThatThrownBy(() -> lifecycleEvents.possibleEvents(theResource()))
        .as("a version with no initial State cannot compile")
        .isInstanceOf(LifecycleConfigurationException.class);
    assertThatThrownBy(() -> lifecycleEvents.fire(theResource(), "CONTACT"))
        .isInstanceOf(LifecycleConfigurationException.class);
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("an Action whose Definition Resolution fails is a broken configuration, undone")
  void aFailedDefinitionResolution_isABrokenConfiguration() {
    jdbc.update("update negotiation set current_state = 'PAUSED' where id = ?", NEGOTIATION);
    jdbc.update(
        "insert into negotiation_resource_link (negotiation_id, resource_id) values (?, ?)",
        NEGOTIATION,
        ANOTHER_RESOURCE_ROW_ID);
    jdbc.update("update lifecycle_definition set active = false where scope = 'RESOURCE'");

    assertThatThrownBy(() -> lifecycleEvents.fire(LifecycleRef.negotiation(NEGOTIATION), "UNPAUSE"))
        .as("Spawn on UNPAUSE must pin the new link, and no Resource version is active")
        .isInstanceOf(LifecycleConfigurationException.class);
    assertThat(negotiationState()).isEqualTo("PAUSED");
  }

  @Test
  @WithMockNegotiatorUser(id = ADMIN, authorities = "ROLE_ADMIN")
  @DisplayName("a pinned link in no State is broken data, neither unstarted nor configuration")
  void aPinnedLinkInNoState_isBrokenData() {
    jdbc.update(
        "update negotiation_resource_link set current_state = null"
            + " where negotiation_id = ? and resource_id = ?",
        NEGOTIATION,
        RESOURCE_ROW_ID);

    assertThatThrownBy(() -> lifecycleEvents.possibleEvents(theResource()))
        .isInstanceOf(IllegalStateException.class)
        .isNotInstanceOf(LifecycleConfigurationException.class);
  }

  @Test
  @DisplayName("with no one signed in, nothing is judged and nothing moves")
  void withNoOneSignedIn_nothingIsJudged() {
    assertThatThrownBy(() -> lifecycleEvents.fire(LifecycleRef.negotiation(NEGOTIATION), "PAUSE"))
        .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
    assertThatThrownBy(() -> lifecycleEvents.possibleEvents(theResource()))
        .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
    assertThat(negotiationState()).isEqualTo("IN_PROGRESS");
  }

  // ---------------------------------------------------------------- Fixtures

  private static LifecycleRef theResource() {
    return LifecycleRef.resource(NEGOTIATION, RESOURCE);
  }

  private static LifecycleRef.ResourceLifecycle theResourceLifecycle() {
    return new LifecycleRef.ResourceLifecycle(NEGOTIATION, RESOURCE);
  }

  private void inATransaction(Runnable work) {
    new TransactionTemplate(transactionManager).executeWithoutResult(status -> work.run());
  }

  private int resourceRecords() {
    return jdbc.queryForObject(
        "select count(*) from negotiation_resource_lifecycle_record where negotiation_id = ?",
        Integer.class,
        NEGOTIATION);
  }

  private String resourceState() {
    return jdbc.queryForObject(
        "select current_state from negotiation_resource_link"
            + " where negotiation_id = ? and resource_id = ?",
        String.class,
        NEGOTIATION,
        RESOURCE_ROW_ID);
  }

  private void requireInformationFor(String event) {
    Long accessFormId = jdbc.queryForObject("select min(id) from access_form", Long.class);
    jdbc.update(
        "insert into information_requirement (required_access_form_id, for_event) values (?, ?)",
        accessFormId,
        event);
  }

  private String negotiationState() {
    return jdbc.queryForObject(
        "select current_state from negotiation where id = ?", String.class, NEGOTIATION);
  }
}
