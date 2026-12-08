package org.ohdsi.webapi.versioning;

import org.junit.After;
import org.junit.Test;
import org.ohdsi.webapi.AbstractDatabaseTest;
import org.ohdsi.webapi.conceptset.ConceptSetRepository;
import org.ohdsi.webapi.conceptset.ConceptSetService;
import org.ohdsi.webapi.exception.AtlasException;
import org.ohdsi.webapi.security.authz.UserEntity;
import org.ohdsi.webapi.service.dto.ConceptSetDTO;
import org.ohdsi.webapi.versioning.domain.ConceptSetVersion;
import org.ohdsi.webapi.versioning.domain.VersionType;
import org.ohdsi.webapi.versioning.service.VersionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class VersionServiceCreateTest extends AbstractDatabaseTest {

    @Autowired
    private VersionService<ConceptSetVersion> versionService;

    @Autowired
    private ConceptSetService conceptSetService;

    @Autowired
    private ConceptSetRepository conceptSetRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final List<Integer> createdIds = new CopyOnWriteArrayList<>();

    @After
    public void cleanUp() {
        for (Integer id : createdIds) {
            jdbcTemplate.update("DELETE FROM " + ohdsiSchema + ".concept_set_version WHERE asset_id = ?", id);
            conceptSetRepository.findById(id).ifPresent(conceptSetRepository::delete);
        }
        createdIds.clear();
    }

    private int createConceptSet(String name) {
        ConceptSetDTO dto = new ConceptSetDTO();
        dto.setName(name);
        int id = conceptSetService.createConceptSet(dto).getId();
        createdIds.add(id);
        return id;
    }

    private ConceptSetVersion version(long assetId, String json) {
        ConceptSetVersion version = new ConceptSetVersion();
        version.setAssetId(assetId);
        version.setAssetJson(json);
        version.setCreatedDate(new Date());
        return version;
    }

    private String storedJson(int assetId, int version) {
        return jdbcTemplate.queryForObject(
                "SELECT asset_json FROM " + ohdsiSchema + ".concept_set_version WHERE asset_id = ? AND version = ?",
                String.class, assetId, version);
    }

    @Test
    public void createForDeletedAssetReturnsNotFound() {
        int id = createConceptSet("deleted-before-version");
        conceptSetRepository.deleteById(id);

        try {
            versionService.create(VersionType.CONCEPT_SET, version(id, "[]"));
            fail("expected 404");
        } catch (ResponseStatusException e) {
            assertEquals(HttpStatus.NOT_FOUND, e.getStatusCode());
        }
    }

    @Test
    public void concurrentCreatesKeepEveryVersion() throws Exception {
        int id = createConceptSet("concurrent-versions");
        int threads = 6;
        int rounds = 20;
        SecurityContext ctx = SecurityContextHolder.getContext();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        List<String> saved = new CopyOnWriteArrayList<>();
        try {
            for (int t = 0; t < threads; t++) {
                final int tid = t;
                futures.add(pool.submit(() -> {
                    SecurityContextHolder.setContext(ctx);
                    start.await();
                    for (int r = 0; r < rounds; r++) {
                        String json = "[\"" + tid + "-" + r + "\"]";
                        try {
                            versionService.create(VersionType.CONCEPT_SET, version(id, json));
                            saved.add(json);
                        } catch (AtlasException retriesExhausted) {
                            // Losing every retry is an acceptable failure; overwriting another version is not.
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get(300, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        List<String> stored = jdbcTemplate.queryForList(
                "SELECT asset_json FROM " + ohdsiSchema + ".concept_set_version WHERE asset_id = ?",
                String.class, id);
        assertTrue("no version was saved", !saved.isEmpty());
        assertEquals(new HashSet<>(saved), new HashSet<>(stored));
        assertEquals(saved.size(), stored.size());
    }

    @Test
    public void createWithDeletedAuthorIsNotReportedAsMissingAsset() {
        int id = createConceptSet("deleted-author");
        long userId = 990001L;
        jdbcTemplate.update("INSERT INTO " + ohdsiSchema + ".sec_user (id, login, name, origin) VALUES (?, ?, ?, 'SYSTEM')",
                userId, "deleted-author", "Deleted Author");
        jdbcTemplate.update("DELETE FROM " + ohdsiSchema + ".sec_user WHERE id = ?", userId);
        UserEntity author = new UserEntity();
        author.setId(userId);
        ConceptSetVersion version = version(id, "[]");
        version.setCreatedBy(author);

        try {
            versionService.create(VersionType.CONCEPT_SET, version);
            fail("expected the foreign key error");
        } catch (ResponseStatusException e) {
            fail("a missing author must not be reported as a missing asset: " + e.getReason());
        } catch (RuntimeException expected) {
            // The author's foreign key error passes through unchanged.
        }
    }

    @Test
    public void insertDoesNotOverwriteAnExistingVersion() {
        int id = createConceptSet("no-overwrite");
        versionService.create(VersionType.CONCEPT_SET, version(id, "[\"first\"]"));
        ConceptSetVersion clash = version(id, "[\"second\"]");
        clash.setVersion(1);

        try {
            versionService.insert(VersionType.CONCEPT_SET, clash);
            fail("expected a primary key violation");
        } catch (RuntimeException expected) {
        }
        assertEquals("[\"first\"]", storedJson(id, 1));
    }

    @Test
    public void createRetriesPastAVersionTakenMeanwhile() throws Exception {
        int id = createConceptSet("retry-past-taken");
        versionService.create(VersionType.CONCEPT_SET, version(id, "[\"first\"]"));
        SecurityContext ctx = SecurityContextHolder.getContext();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection other = getDataSource().getConnection()) {
            other.setAutoCommit(false);
            try (var insert = other.prepareStatement("INSERT INTO " + ohdsiSchema
                    + ".concept_set_version (asset_id, version, asset_json, archived, created_date) VALUES (?, 2, ?, false, now())")) {
                insert.setLong(1, id);
                insert.setString(2, "[\"other\"]");
                insert.executeUpdate();
            }
            Future<ConceptSetVersion> mine = pool.submit(() -> {
                SecurityContextHolder.setContext(ctx);
                return versionService.create(VersionType.CONCEPT_SET, version(id, "[\"mine\"]"));
            });
            // Version 2 is not committed yet, so create picks 2 and waits on the primary key.
            waitForLockWait(id);
            other.commit();
            assertEquals(3, mine.get(60, TimeUnit.SECONDS).getVersion());
        } finally {
            pool.shutdownNow();
        }
        assertEquals("[\"other\"]", storedJson(id, 2));
        assertEquals("[\"mine\"]", storedJson(id, 3));
    }

    private void waitForLockWait(int assetId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            Integer waiting = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND query ILIKE '%concept_set_version%'",
                    Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(20);
        }
        fail("create never waited on the uncommitted version of asset " + assetId);
    }

    @Test
    public void createInCurrentTransactionAppendsTheNextVersion() {
        int id = createConceptSet("current-transaction");
        versionService.create(VersionType.CONCEPT_SET, version(id, "[\"first\"]"));

        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                versionService.createInCurrentTransaction(VersionType.CONCEPT_SET, version(id, "[\"second\"]")));

        assertEquals("[\"first\"]", storedJson(id, 1));
        assertEquals("[\"second\"]", storedJson(id, 2));
    }
}
