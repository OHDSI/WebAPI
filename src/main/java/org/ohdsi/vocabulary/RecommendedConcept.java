package org.ohdsi.vocabulary;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.ArrayList;
import org.ohdsi.circe.vocabulary.Concept;

/** A recommended concept with the relationships that led to its selection. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class RecommendedConcept extends Concept {
    @JsonProperty("RELATIONSHIPS")
    public ArrayList<String> relationships = new ArrayList<>();
}
