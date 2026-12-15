package com.EstoqueFacil.EstoqueFacil.cluster;

import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClusterSyncUnitTest {

    @Test
    void deveValidarENormalizarPropriedadesDoCluster() {
        ClusterProperties props = new ClusterProperties();
        props.setEnabled(true);
        props.setNodeId(2);
        props.setTotalNodes(3);
        props.setSyncSecret("segredo-forte");
        props.setPeers(List.of("http://192.168.0.11:8080/", " ", "http://192.168.0.13:8080///"));

        props.validate();
        assertEquals(List.of("http://192.168.0.11:8080", "http://192.168.0.13:8080"), props.getPeers());

        ClusterProperties invalidoNodeId = new ClusterProperties();
        invalidoNodeId.setEnabled(true);
        invalidoNodeId.setNodeId(4);
        invalidoNodeId.setTotalNodes(3);
        invalidoNodeId.setSyncSecret("segredo-forte");
        assertThrows(IllegalStateException.class, invalidoNodeId::validate);

        ClusterProperties semSegredo = new ClusterProperties();
        semSegredo.setEnabled(true);
        semSegredo.setNodeId(1);
        semSegredo.setTotalNodes(3);
        semSegredo.setSyncSecret("  ");
        assertThrows(IllegalStateException.class, semSegredo::validate);
    }

    @Test
    void deveCalcularProximoValorParticionadoDeSequencePorNo() {
        // maxId = 0 -> 1, 2, 3
        assertEquals(1L, ClusterDatabaseBootstrap.computeNextSequenceValue(0L, 1, 3));
        assertEquals(2L, ClusterDatabaseBootstrap.computeNextSequenceValue(0L, 2, 3));
        assertEquals(3L, ClusterDatabaseBootstrap.computeNextSequenceValue(0L, 3, 3));

        // maxId = 1 -> próximo disponível > 1 com resíduo do nó (4, 2, 3)
        assertEquals(4L, ClusterDatabaseBootstrap.computeNextSequenceValue(1L, 1, 3));
        assertEquals(2L, ClusterDatabaseBootstrap.computeNextSequenceValue(1L, 2, 3));
        assertEquals(3L, ClusterDatabaseBootstrap.computeNextSequenceValue(1L, 3, 3));

        // maxId = 10 -> próximo > 10 com resíduo do nó (13, 11, 12)
        assertEquals(13L, ClusterDatabaseBootstrap.computeNextSequenceValue(10L, 1, 3));
        assertEquals(11L, ClusterDatabaseBootstrap.computeNextSequenceValue(10L, 2, 3));
        assertEquals(12L, ClusterDatabaseBootstrap.computeNextSequenceValue(10L, 3, 3));
    }

    @Test
    void deveSerializarEFazerParseDeCursores() {
        Map<Integer, Long> cursors = Map.of(3, 45L, 1, 12L, 2, 0L);
        String serialized = ClusterSyncService.serializeCursors(cursors);
        assertEquals("1:12,2:0,3:45", serialized);

        Map<Integer, Long> parsed = ClusterSyncService.parseCursors(serialized);
        assertEquals(12L, parsed.get(1));
        assertEquals(0L, parsed.get(2));
        assertEquals(45L, parsed.get(3));

        assertTrue(ClusterSyncService.parseCursors("").isEmpty());
        assertTrue(ClusterSyncService.parseCursors(null).isEmpty());

        assertThrows(IllegalArgumentException.class, () -> ClusterSyncService.parseCursors("invalido"));
        assertThrows(IllegalArgumentException.class, () -> ClusterSyncService.parseCursors("0:10"));
    }

    @Test
    void deveAutenticarFiltroDeSincronizacaoEmTodasAsCondicoes() throws Exception {
        ClusterProperties props = new ClusterProperties();
        props.setEnabled(false);
        props.setSyncSecret("segredo-cluster");
        ClusterSyncAuthFilter filterDisabled = new ClusterSyncAuthFilter(props);

        MockHttpServletRequest reqDisabled = new MockHttpServletRequest("GET", "/internal/sync/ping");
        MockHttpServletResponse resDisabled = new MockHttpServletResponse();
        filterDisabled.doFilter(reqDisabled, resDisabled, new MockFilterChain());
        assertEquals(503, resDisabled.getStatus());

        props.setEnabled(true);
        ClusterSyncAuthFilter filterEnabled = new ClusterSyncAuthFilter(props);

        MockHttpServletRequest reqSemToken = new MockHttpServletRequest("GET", "/internal/sync/ping");
        MockHttpServletResponse resSemToken = new MockHttpServletResponse();
        filterEnabled.doFilter(reqSemToken, resSemToken, new MockFilterChain());
        assertEquals(401, resSemToken.getStatus());

        MockHttpServletRequest reqTokenInvalido = new MockHttpServletRequest("GET", "/internal/sync/ping");
        reqTokenInvalido.addHeader(ClusterConstants.SYNC_HEADER_NAME, "errado");
        MockHttpServletResponse resTokenInvalido = new MockHttpServletResponse();
        filterEnabled.doFilter(reqTokenInvalido, resTokenInvalido, new MockFilterChain());
        assertEquals(401, resTokenInvalido.getStatus());

        MockHttpServletRequest reqValido = new MockHttpServletRequest("GET", "/internal/sync/ping");
        reqValido.addHeader(ClusterConstants.SYNC_HEADER_NAME, "segredo-cluster");
        MockHttpServletResponse resValido = new MockHttpServletResponse();
        boolean[] chainCalled = {false};
        filterEnabled.doFilter(reqValido, resValido, (request, response) -> {
            chainCalled[0] = true;
            assertNotNullAuth();
        });
        assertTrue(chainCalled[0]);
        assertEquals(200, resValido.getStatus());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void deveReportarHealthIndicatorUpMesmoEmModoDegradado() {
        Health singleNode = new ClusterSyncHealthIndicator(new StubClusterSyncService(
                new ClusterStatusDto(false, 1, 3, Map.of(), 0L, List.of())
        )).health();
        assertEquals(Status.UP, singleNode.getStatus());
        assertEquals("SINGLE_NODE", singleNode.getDetails().get("mode"));

        PeerStatusDto peerOnline = new PeerStatusDto("http://n2:8080", true, Instant.now(), Instant.now(), 5L, null);
        PeerStatusDto peerOffline = new PeerStatusDto("http://n3:8080", false, null, Instant.now(), 0L, "Timeout");

        Health degraded = new ClusterSyncHealthIndicator(new StubClusterSyncService(
                new ClusterStatusDto(true, 1, 3, Map.of(1, 10L), 0L, List.of(peerOffline, peerOffline))
        )).health();
        assertEquals(Status.UP, degraded.getStatus());
        assertEquals("DEGRADED_STANDALONE", degraded.getDetails().get("mode"));
        assertEquals(0L, degraded.getDetails().get("onlinePeers"));

        Health healthy = new ClusterSyncHealthIndicator(new StubClusterSyncService(
                new ClusterStatusDto(true, 1, 3, Map.of(1, 10L), 1L, List.of(peerOnline, peerOnline))
        )).health();
        assertEquals(Status.UP, healthy.getStatus());
        assertEquals("MESH_HEALTHY", healthy.getDetails().get("mode"));
        assertEquals(2L, healthy.getDetails().get("onlinePeers"));
    }

    @Test
    void deveValidarPropriedadesDeExpurgoDoCluster() {
        ClusterProperties retencaoInvalida = new ClusterProperties();
        retencaoInvalida.setEnabled(true);
        retencaoInvalida.setNodeId(1);
        retencaoInvalida.setTotalNodes(3);
        retencaoInvalida.setSyncSecret("segredo-forte");
        retencaoInvalida.setPurgeRetentionDays(0);
        assertThrows(IllegalStateException.class, retencaoInvalida::validate);

        ClusterProperties intervaloInvalido = new ClusterProperties();
        intervaloInvalido.setEnabled(true);
        intervaloInvalido.setNodeId(1);
        intervaloInvalido.setTotalNodes(3);
        intervaloInvalido.setSyncSecret("segredo-forte");
        intervaloInvalido.setPurgeIntervalMs(59_999L);
        assertThrows(IllegalStateException.class, intervaloInvalido::validate);
    }

    @Test
    void deveExecutarCicloDeExpurgoApenasQuandoHabilitado() {
        StubClusterEventRepository repo = new StubClusterEventRepository();
        ClusterProperties props = new ClusterProperties();
        props.setPurgeRetentionDays(15);

        ClusterSyncScheduler scheduler = new ClusterSyncScheduler(props, null, repo);

        props.setEnabled(false);
        props.setPurgeEnabled(true);
        scheduler.runPurgeCycle();
        assertEquals(0, repo.calls);

        props.setEnabled(true);
        props.setPurgeEnabled(false);
        scheduler.runPurgeCycle();
        assertEquals(0, repo.calls);

        props.setEnabled(true);
        props.setPurgeEnabled(true);
        scheduler.runPurgeCycle();
        assertEquals(1, repo.calls);
        assertEquals(15, repo.lastRetentionDays);

        ClusterEventRepository realRepo = new ClusterEventRepository(
                null,
                org.mockito.Mockito.mock(org.springframework.transaction.PlatformTransactionManager.class),
                props
        );
        assertThrows(IllegalArgumentException.class, () -> realRepo.purgeOldEvents(0));
    }

    private static void assertNotNullAuth() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        assertTrue(auth != null && auth.isAuthenticated());
    }

    private static final class StubClusterEventRepository extends ClusterEventRepository {
        int calls = 0;
        int lastRetentionDays = -1;

        StubClusterEventRepository() {
            super(
                    null,
                    org.mockito.Mockito.mock(org.springframework.transaction.PlatformTransactionManager.class),
                    new ClusterProperties()
            );
        }

        @Override
        public long purgeOldEvents(int retentionDays) {
            calls++;
            lastRetentionDays = retentionDays;
            return 3L;
        }
    }

    private static final class StubClusterSyncService extends ClusterSyncService {
        private final ClusterStatusDto status;

        StubClusterSyncService(ClusterStatusDto status) {
            super(new ClusterProperties(), null);
            this.status = status;
        }

        @Override
        public ClusterStatusDto getClusterStatus() {
            return status;
        }
    }
}
