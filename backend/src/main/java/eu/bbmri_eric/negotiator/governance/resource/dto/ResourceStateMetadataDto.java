package eu.bbmri_eric.negotiator.governance.resource.dto;

import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.hateoas.server.core.Relation;

/**
 * A Resource State as the metadata endpoints publish it.
 *
 * <p>{@code ordinal} is the State's Progress Order, under the name the API has always used.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Relation(collectionRelation = "states", itemRelation = "state")
public class ResourceStateMetadataDto implements Serializable {
  private String value;
  private Integer ordinal;
  private String label;
  private String description;
}
