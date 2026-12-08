package org.ohdsi.webapi.versioning.service;

import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.hibernate.exception.ConstraintViolationException;
import org.ohdsi.webapi.exception.AtlasException;
import org.ohdsi.webapi.service.AbstractDaoService;
import org.ohdsi.webapi.versioning.domain.Version;
import org.ohdsi.webapi.versioning.domain.VersionBase;
import org.ohdsi.webapi.versioning.domain.VersionPK;
import org.ohdsi.webapi.versioning.domain.VersionType;
import org.ohdsi.webapi.versioning.dto.VersionUpdateDTO;
import org.ohdsi.webapi.versioning.repository.CharacterizationVersionRepository;
import org.ohdsi.webapi.versioning.repository.CohortVersionRepository;
import org.ohdsi.webapi.versioning.repository.ConceptSetVersionRepository;
import org.ohdsi.webapi.versioning.repository.IrVersionRepository;
import org.ohdsi.webapi.versioning.repository.PathwayVersionRepository;
import org.ohdsi.webapi.versioning.repository.ReusableVersionRepository;
import org.ohdsi.webapi.versioning.repository.VersionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import jakarta.persistence.EntityManager;

@Service
@Transactional
public class VersionService<T extends Version> extends AbstractDaoService {
    private static final String UNIQUE_VIOLATION = "23505";
    private static final String FOREIGN_KEY_VIOLATION = "23503";

    @Value("${versioning.maxAttempt}")
    private int maxAttempt;

    private static final Logger logger = LoggerFactory.getLogger(VersionService.class);
    private final EntityManager entityManager;
    private final Map<VersionType, VersionRepository<T>> repositoryMap;

    @Autowired
    private ObjectProvider<VersionService<T>> versionServiceProvider;

    @Autowired
    public VersionService(
            EntityManager entityManager,
            ConceptSetVersionRepository conceptSetVersionRepository,
            CohortVersionRepository cohortRepository,
            ReusableVersionRepository reusableRepository,
            CharacterizationVersionRepository characterizationRepository,
            IrVersionRepository irVersionRepository,
            PathwayVersionRepository pathwayVersionRepository
    ) {
        this.entityManager = entityManager;

        this.repositoryMap = new HashMap<>();
        this.repositoryMap.put(VersionType.CONCEPT_SET, (VersionRepository<T>) conceptSetVersionRepository);
        this.repositoryMap.put(VersionType.COHORT, (VersionRepository<T>) cohortRepository);
        this.repositoryMap.put(VersionType.REUSABLE, (VersionRepository<T>) reusableRepository);
        this.repositoryMap.put(VersionType.CHARACTERIZATION, (VersionRepository<T>) characterizationRepository);
        this.repositoryMap.put(VersionType.INCIDENCE_RATE, (VersionRepository<T>) irVersionRepository);
        this.repositoryMap.put(VersionType.PATHWAY, (VersionRepository<T>) pathwayVersionRepository);
    }

    private VersionRepository<T> getRepository(VersionType type) {
        return repositoryMap.get(type);
    }

    public List<VersionBase> getVersions(VersionType type, long assetId) {
        return getRepository(type).findAllVersions(assetId);
    }

    public T create(VersionType type, T assetVersion) {
        int attemptsCounter = 0;
        boolean saved = false;
        // Trying to save current version. Current version is selected from database
        // If current version number is already used - get latest version from database again and try to save.
        while (!saved && attemptsCounter < maxAttempt) {
            attemptsCounter++;

            Integer latestVersion = getRepository(type).getLatestVersion(assetVersion.getAssetId());
            if (Objects.nonNull(latestVersion)) {
                assetVersion.setVersion(latestVersion + 1);
            } else {
                assetVersion.setVersion(1);
            }

            try {
                assetVersion = versionServiceProvider.getObject().insert(type, assetVersion);
                saved = true;
            } catch (RuntimeException e) {
                String sqlState = sqlState(e);
                if (FOREIGN_KEY_VIOLATION.equals(sqlState) && violatesAssetKey(e)) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Asset not found");
                }
                if (!UNIQUE_VIOLATION.equals(sqlState)) {
                    throw e;
                }
                logger.warn("Version {} of asset {} was taken, retrying", assetVersion.getVersion(), assetVersion.getAssetId());
            }
        }
        if (!saved) {
            log.error("Error during saving version");
            throw new AtlasException("Error during saving version");
        }
        return assetVersion;
    }

    /** Saves the next version in the caller's transaction; the caller must hold the asset row lock (#2430). */
    public void createInCurrentTransaction(VersionType type, T assetVersion) {
        Integer latestVersion = getRepository(type).getLatestVersion(assetVersion.getAssetId());
        assetVersion.setVersion(Objects.nonNull(latestVersion) ? latestVersion + 1 : 1);
        entityManager.persist(assetVersion);
        entityManager.flush();
    }

    public T update(VersionType type, VersionUpdateDTO updateDTO) {
        T currentVersion = getRepository(type).findById(updateDTO.getVersionPk()).orElse(null);
        if (Objects.isNull(currentVersion)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Version not found");
        }

        currentVersion.setComment(updateDTO.getComment());
        currentVersion.setArchived(updateDTO.isArchived());
        return save(type, currentVersion);
    }

    public void delete(VersionType type, long assetId, int version) {
        VersionPK pk = new VersionPK(assetId, version);
        T currentVersion = getRepository(type).getOne(pk);
        if (Objects.isNull(currentVersion)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Version not found");
        }
        currentVersion.setArchived(true);
    }

    public T getById(VersionType type, long assetId, int version) {
        VersionPK pk = new VersionPK(assetId, version);
        return getRepository(type).findById(pk).orElse(null);
    }

    // Versions carry an assigned key, so saveAndFlush would merge and overwrite an existing
    // version with the same number instead of failing on the primary key.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public T insert(VersionType type, T version) {
        entityManager.persist(version);
        entityManager.flush();
        entityManager.refresh(version);
        return getRepository(type).getOne(version.getPk());
    }

    private static String sqlState(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SQLException sqlException) {
                for (SQLException s = sqlException; s != null; s = s.getNextException()) {
                    if (Objects.nonNull(s.getSQLState())) {
                        return s.getSQLState();
                    }
                }
            }
        }
        return null;
    }

    // Version tables also reference sec_user through created_by_id; only the asset key means the asset is gone.
    private static boolean violatesAssetKey(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConstraintViolationException violation && Objects.nonNull(violation.getConstraintName())) {
                return violation.getConstraintName().toLowerCase().endsWith("_version_asset_id");
            }
        }
        return false;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public T save(VersionType type, T version) {
        version = getRepository(type).saveAndFlush(version);
        entityManager.refresh(version);
        return getRepository(type).getOne(version.getPk());
    }
}
