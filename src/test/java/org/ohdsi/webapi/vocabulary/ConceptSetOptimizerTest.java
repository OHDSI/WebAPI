package org.ohdsi.webapi.vocabulary;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;
import org.ohdsi.circe.vocabulary.Concept;
import org.ohdsi.circe.vocabulary.ConceptSetExpression;

public class ConceptSetOptimizerTest {

  private static final long ROOT = 1;

  private Map<Long, List<Long>> children;

  @Before
  public void buildHierarchy() {
    children = new HashMap<>();
    for (long a = 10; a < 22; a++) {
      edge(ROOT, a);
      for (long b = 0; b < 6; b++) {
        edge(a, a * 10 + b);
      }
    }
    edge(190, 1900);
    edge(190, 1901);
    edge(120, 1200);
    edge(1200, 1201);
    edge(1200, 1202);
    edge(1201, 1203);
    // shared child under 13 and 14, so excluding 13 with descendants also removes it from 14
    edge(13, 1300);
    edge(14, 1300);
    edge(150, 1500);
    edge(170, 1700);
  }

  private void edge(long parent, long child) {
    children.computeIfAbsent(parent, k -> new ArrayList<>()).add(child);
  }

  private Set<Long> descendants(long conceptId) {
    Set<Long> result = new HashSet<>();
    Deque<Long> queue = new ArrayDeque<>();
    queue.add(conceptId);
    while (!queue.isEmpty()) {
      long id = queue.poll();
      if (result.add(id)) {
        queue.addAll(children.getOrDefault(id, new ArrayList<>()));
      }
    }
    return result;
  }

  private Set<Long> resolve(List<long[]> items) {
    Set<Long> included = new HashSet<>();
    Set<Long> excluded = new HashSet<>();
    for (long[] item : items) {
      Set<Long> ids = item[2] == 1 ? descendants(item[0]) : new HashSet<>(Arrays.asList(item[0]));
      (item[1] == 1 ? excluded : included).addAll(ids);
    }
    included.removeAll(excluded);
    return included;
  }

  private static ConceptSetExpression expression(long[]... items) {
    ConceptSetExpression expression = new ConceptSetExpression();
    expression.items = Arrays.stream(items).map(item -> {
      ConceptSetExpression.ConceptSetItem csi = new ConceptSetExpression.ConceptSetItem();
      csi.concept = new Concept();
      csi.concept.conceptId = item[0];
      csi.isExcluded = item[1] == 1;
      csi.includeDescendants = item[2] == 1;
      return csi;
    }).toArray(ConceptSetExpression.ConceptSetItem[]::new);
    return expression;
  }

  private static List<long[]> asItems(ConceptSetExpression expression) {
    List<long[]> items = new ArrayList<>();
    for (ConceptSetExpression.ConceptSetItem csi : expression.items) {
      items.add(new long[]{csi.concept.conceptId, csi.isExcluded ? 1 : 0, csi.includeDescendants ? 1 : 0});
    }
    return items;
  }

  private static List<long[]> asItems(ConceptSetCondenser.ConceptExpression[] condensed) {
    List<long[]> items = new ArrayList<>();
    for (ConceptSetCondenser.ConceptExpression ce : condensed) {
      items.add(new long[]{ce.conceptId, ce.exclude ? 1 : 0, ce.descendants ? 1 : 0});
    }
    return items;
  }

  private ConceptSetCondenser.ConceptExpression[] optimize(ConceptSetExpression expression, Set<Long> included) {
    Map<Long, Set<Long>> descendantsByAncestor = new HashMap<>();
    for (Long id : ConceptSetOptimizer.candidateAncestorIds(included, expression)) {
      descendantsByAncestor.put(id, descendants(id));
    }
    return ConceptSetOptimizer.condense(included, descendantsByAncestor);
  }

  private ConceptSetExpression issue539Expression() {
    return expression(
            new long[]{ROOT, 0, 1},
            new long[]{11, 1, 1},
            new long[]{190, 1, 1},
            new long[]{120, 1, 1},
            new long[]{13, 1, 1},
            new long[]{150, 1, 1},
            new long[]{160, 1, 0},
            new long[]{170, 1, 0});
  }

  @Test
  public void candidatesIncludeExcludedExpressionItems() {
    ConceptSetExpression expression = issue539Expression();
    Set<Long> included = resolve(asItems(expression));

    Set<Long> candidates = ConceptSetOptimizer.candidateAncestorIds(included, expression);

    assertTrue(candidates.containsAll(included));
    for (long excluded : new long[]{11, 190, 120, 13, 150, 160, 170}) {
      assertFalse(included.contains(excluded));
      assertTrue(candidates.contains(excluded));
    }
  }

  @Test
  public void keepsExclusionsAndResolvesToTheSameConcepts() {
    ConceptSetExpression expression = issue539Expression();
    Set<Long> included = resolve(asItems(expression));

    ConceptSetCondenser.ConceptExpression[] condensed = optimize(expression, included);

    assertNotNull(condensed);
    // the issue's expression is already minimal: the condenser keeps its 7 exclusions instead of
    // listing the remaining branches, so it finds 8 items again, and the endpoint keeps the original
    assertEquals(expression.items.length, condensed.length);
    assertEquals(7, Arrays.stream(condensed).filter(ce -> ce.exclude).count());
    assertEquals(included, resolve(asItems(condensed)));
    assertFalse(ConceptSetOptimizer.isImprovement(condensed, expression));
  }

  @Test
  public void removesRedundantItemsWhileKeepingExclusions() {
    ConceptSetExpression expression = expression(
            new long[]{ROOT, 0, 1},
            new long[]{15, 0, 1},
            new long[]{151, 0, 0},
            new long[]{11, 1, 1},
            new long[]{111, 1, 1},
            new long[]{170, 1, 0});
    Set<Long> included = resolve(asItems(expression));

    ConceptSetCondenser.ConceptExpression[] condensed = optimize(expression, included);

    assertTrue(ConceptSetOptimizer.isImprovement(condensed, expression));
    assertEquals(3, condensed.length);
    assertEquals(included, resolve(asItems(condensed)));
  }

  @Test
  public void guardRejectsResultThatIsNotShorter() {
    ConceptSetExpression expression = expression(
            new long[]{ROOT, 0, 1},
            new long[]{11, 1, 1});
    Set<Long> included = resolve(asItems(expression));

    ConceptSetCondenser.ConceptExpression[] condensed = optimize(expression, included);

    assertEquals(included, resolve(asItems(condensed)));
    assertFalse(ConceptSetOptimizer.isImprovement(condensed, expression));
    assertFalse(ConceptSetOptimizer.isImprovement(null, expression));
  }

  @Test
  public void guardRejectsLongerResult() {
    ConceptSetExpression expression = expression(new long[]{ROOT, 0, 1});
    ConceptSetCondenser.ConceptExpression[] longer = optimize(
            expression(new long[]{ROOT, 0, 1}, new long[]{11, 1, 1}, new long[]{12, 1, 1}),
            resolve(asItems(expression(new long[]{ROOT, 0, 1}, new long[]{11, 1, 1}, new long[]{12, 1, 1}))));

    assertTrue(longer.length > expression.items.length);
    assertFalse(ConceptSetOptimizer.isImprovement(longer, expression));
  }
}
