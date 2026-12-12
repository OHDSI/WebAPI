package org.ohdsi.webapi.pathway;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.cosium.spring.data.jpa.entity.graph.domain2.EntityGraph;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;
import org.ohdsi.webapi.pathway.domain.PathwayAnalysisEntity;
import org.ohdsi.webapi.pathway.dto.PathwayAnalysisDTO;
import org.ohdsi.webapi.pathway.repository.PathwayAnalysisEntityRepository;
import org.ohdsi.webapi.security.authz.AuthorizationService;
import org.ohdsi.webapi.security.authz.access.AccessType;
import org.ohdsi.webapi.security.authz.access.EntityGrant;
import org.ohdsi.webapi.security.authz.access.UserAuthorizations;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

public class PathwayListingAuthorizationTest {

    private PathwayAnalysisEntityRepository repository;
    private AuthorizationService authorizationService;
    private PathwayServiceImpl service;

    @Before
    public void setUp() {
        repository = mock(PathwayAnalysisEntityRepository.class);
        authorizationService = mock(AuthorizationService.class);
        when(repository.getPathwayAnalysisTagMap()).thenReturn(Collections.emptyMap());

        service = new PathwayServiceImpl(
                repository,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                authorizationService);
        ReflectionTestUtils.setField(service, "defaultGlobalReadPermissions", false);
    }

    private static PathwayAnalysisEntity pathway(int id, String name) {
        PathwayAnalysisEntity entity = new PathwayAnalysisEntity();
        entity.setId(id);
        entity.setName(name);
        return entity;
    }

    @Test
    public void getPageUsesPathwayAccessGrantsWhenFilteringPerEntity() {
        PathwayAnalysisEntity owned = pathway(1, "Owned pathway");
        PathwayAnalysisEntity sharedRead = pathway(2, "Shared read pathway");
        PathwayAnalysisEntity unshared = pathway(3, "Unshared pathway");

        UserAuthorizations authz = new UserAuthorizations();
        authz.pathwayAccess = Map.of(
                1L, new EntityGrant(Set.of(), true),
                2L, new EntityGrant(Set.of(AccessType.READ), false));
        authz.cohortCharacterizationAccess = Map.of(
                3L, new EntityGrant(Set.of(AccessType.READ, AccessType.WRITE), true));

        when(authorizationService.getCurrentUserAuthorizations()).thenReturn(authz);
        when(authorizationService.isPermitted("read:pathway")).thenReturn(false);
        when(authorizationService.isPermitted("write:pathway")).thenReturn(false);
        when(repository.findAll(any(EntityGraph.class))).thenReturn(List.of(owned, sharedRead, unshared));

        Page<PathwayAnalysisDTO> page = service.getPage(PageRequest.of(0, 10));

        assertEquals(2, page.getTotalElements());
        PathwayAnalysisDTO first = page.getContent().get(0);
        assertEquals(Integer.valueOf(1), first.getId());
        assertTrue(first.isReadAccess());
        assertTrue(first.isWriteAccess());

        PathwayAnalysisDTO second = page.getContent().get(1);
        assertEquals(Integer.valueOf(2), second.getId());
        assertTrue(second.isReadAccess());
        assertFalse(second.isWriteAccess());
    }

    @Test
    public void getPageSetsWriteAccessFromPathwayGrantsUnderGlobalRead() {
        PathwayAnalysisEntity writable = pathway(1, "Writable pathway");
        PathwayAnalysisEntity readOnly = pathway(2, "Read-only pathway");
        Pageable pageable = PageRequest.of(0, 10);

        UserAuthorizations authz = new UserAuthorizations();
        authz.pathwayAccess = Map.of(1L, new EntityGrant(Set.of(AccessType.WRITE), false));
        authz.cohortCharacterizationAccess = Map.of(2L, new EntityGrant(Set.of(AccessType.WRITE), true));

        when(authorizationService.getCurrentUserAuthorizations()).thenReturn(authz);
        when(authorizationService.isPermitted("read:pathway")).thenReturn(true);
        when(authorizationService.isPermitted("write:pathway")).thenReturn(false);
        when(repository.findAll(eq(pageable), any(EntityGraph.class)))
                .thenReturn(new PageImpl<>(List.of(writable, readOnly), pageable, 2));

        Page<PathwayAnalysisDTO> page = service.getPage(pageable);

        assertEquals(2, page.getTotalElements());
        assertTrue(page.getContent().get(0).isReadAccess());
        assertTrue(page.getContent().get(0).isWriteAccess());
        assertTrue(page.getContent().get(1).isReadAccess());
        assertFalse(page.getContent().get(1).isWriteAccess());
    }
}
