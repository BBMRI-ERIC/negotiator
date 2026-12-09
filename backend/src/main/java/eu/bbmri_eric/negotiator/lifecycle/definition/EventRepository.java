package eu.bbmri_eric.negotiator.lifecycle.definition;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
interface EventRepository extends JpaRepository<Event, Long> {

  /** Every Event of one Definition Version, ordered by id. */
  List<Event> findByLifecycleDefinitionIdOrderById(long definitionVersionId);

  /** The Event of this name in one Definition Version. Names are unique within a version. */
  Optional<Event> findByLifecycleDefinitionIdAndName(long definitionVersionId, String name);
}
