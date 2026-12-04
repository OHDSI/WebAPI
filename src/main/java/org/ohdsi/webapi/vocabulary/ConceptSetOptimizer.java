/** *****************************************************************************
 * Copyright 2025 Observational Health Data Sciences and Informatics
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 ***************************************************************************** */
package org.ohdsi.webapi.vocabulary;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.ohdsi.circe.vocabulary.ConceptSetExpression;

public final class ConceptSetOptimizer {

  private ConceptSetOptimizer() {
  }

  /**
   * The concepts whose descendants must be looked up to build condenser
   * candidates: every resolved concept plus every concept named in the
   * expression. Excluded items are not part of the resolved set, but without
   * them as candidates the condenser cannot express "X with descendants
   * minus Y with descendants".
   */
  public static Set<Long> candidateAncestorIds(Collection<Long> includedConcepts, ConceptSetExpression expression) {
    Set<Long> ids = new LinkedHashSet<>(includedConcepts);
    if (expression != null && expression.items != null) {
      for (ConceptSetExpression.ConceptSetItem item : expression.items) {
        if (item != null && item.concept != null && item.concept.conceptId != null) {
          ids.add(item.concept.conceptId);
        }
      }
    }
    return ids;
  }

  /**
   * Runs the condenser.
   *
   * @param includedConcepts the resolved concept set
   * @param descendantsByAncestor for each id from
   * {@link #candidateAncestorIds}, its full descendant set (including itself)
   * @return the condensed expression, or null when no solution was found
   */
  public static ConceptSetCondenser.ConceptExpression[] condense(Collection<Long> includedConcepts,
          Map<Long, ? extends Collection<Long>> descendantsByAncestor) {
    long[] included = includedConcepts.stream().mapToLong(Long::longValue).toArray();
    ConceptSetCondenser.CandidateConcept[] candidates = descendantsByAncestor.entrySet().stream()
            .map(e -> new ConceptSetCondenser.CandidateConcept(e.getKey(),
                    e.getValue().stream().mapToLong(Long::longValue).toArray()))
            .toArray(ConceptSetCondenser.CandidateConcept[]::new);
    ConceptSetCondenser condenser = new ConceptSetCondenser(included, candidates);
    condenser.condense();
    if (!condenser.hasSolution()) {
      return null;
    }
    return condenser.getConceptSetExpression();
  }

  /**
   * @return true when the condensed expression should replace the original,
   * i.e. it exists and has strictly fewer items.
   */
  public static boolean isImprovement(ConceptSetCondenser.ConceptExpression[] condensed, ConceptSetExpression original) {
    if (condensed == null) {
      return false;
    }
    int originalLength = original == null || original.items == null ? 0 : original.items.length;
    return condensed.length < originalLength;
  }
}
