package com.EstoqueFacil.EstoqueFacil.cluster;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RaftConsensusUnitTest {

    @Test
    void deveCalcularQuorumParaTresNos() {
        ClusterProperties props = new ClusterProperties();
        props.setEnabled(true);
        props.setNodeId(1);
        props.setTotalNodes(3);
        props.setSyncSecret("segredo-cluster");
        props.setQuorumEnabled(true);

        assertEquals(2, props.getQuorumRequired());
        assertEquals("NODE-01", props.getNodeName());
    }

    @Test
    void deveConcederVotoParaTermoMaiorERejeitarTermoMenor() {
        ClusterProperties props = new ClusterProperties();
        props.setEnabled(true);
        props.setNodeId(2);
        props.setTotalNodes(3);
        props.setSyncSecret("segredo-cluster");
        props.setPeers(List.of("http://127.0.0.1:8081", "http://127.0.0.1:8083"));

        RaftConsensusService raft = new RaftConsensusService(props, null, null, 8082);
        raft.init();

        RaftVoteResponse grant = raft.handleVoteRequest(new RaftVoteRequest(1L, 1, "http://127.0.0.1:8081", 0L));
        assertTrue(grant.voteGranted());
        assertEquals(1L, grant.term());

        // Segundo candidato no mesmo termo deve ser rejeitado porque já votou no nó 1
        RaftVoteResponse second = raft.handleVoteRequest(new RaftVoteRequest(1L, 3, "http://127.0.0.1:8083", 0L));
        assertFalse(second.voteGranted());

        // Termo menor deve ser rejeitado
        RaftVoteResponse stale = raft.handleVoteRequest(new RaftVoteRequest(0L, 3, "http://127.0.0.1:8083", 0L));
        assertFalse(stale.voteGranted());
    }

    @Test
    void deveReconhecerLiderEQuorumViaHeartbeat() {
        ClusterProperties props = new ClusterProperties();
        props.setEnabled(true);
        props.setNodeId(2);
        props.setTotalNodes(3);
        props.setSyncSecret("segredo-cluster");

        RaftConsensusService raft = new RaftConsensusService(props, null, null, 8082);
        raft.init();

        assertFalse(raft.isQuorumActive());
        assertTrue(raft.isDegradedReadOnly());

        RaftHeartbeatResponse resp = raft.handleHeartbeat(new RaftHeartbeatRequest(
                3L, 1, "http://127.0.0.1:8081", 2, Map.of(1, 5L)
        ));

        assertTrue(resp.success());
        assertEquals(3L, raft.getCurrentTerm());
        assertEquals(1, raft.getLeaderId());
        assertEquals("http://127.0.0.1:8081", raft.getLeaderUrl());
        assertTrue(raft.isQuorumActive());
        assertFalse(raft.isDegradedReadOnly());
    }

    @Test
    void deveBloquearEscritasCom503QuandoEmModoDegradadoSemQuorum() throws Exception {
        ClusterProperties props = new ClusterProperties();
        props.setEnabled(true);
        props.setNodeId(1);
        props.setTotalNodes(3);
        props.setSyncSecret("segredo-cluster");
        props.setQuorumEnabled(true);

        RaftConsensusService raft = new RaftConsensusService(props, null, null, 8081);
        raft.init(); // Sem peers respondendo -> quorumActive = false

        ClusterWriteGuardFilter filter = new ClusterWriteGuardFilter(props, raft, null, null);

        // Escrita deve ser bloqueada com 503
        MockHttpServletRequest postReq = new MockHttpServletRequest("POST", "/api/v1/produtos");
        MockHttpServletResponse postRes = new MockHttpServletResponse();
        filter.doFilter(postReq, postRes, new MockFilterChain());
        assertEquals(503, postRes.getStatus());
        assertTrue(postRes.getContentAsString().contains("CLUSTER_DEGRADED_READ_ONLY"));

        // Leitura deve continuar funcionando (200)
        MockHttpServletRequest getReq = new MockHttpServletRequest("GET", "/api/v1/produtos");
        MockHttpServletResponse getRes = new MockHttpServletResponse();
        boolean[] called = {false};
        filter.doFilter(getReq, getRes, (req, res) -> called[0] = true);
        assertTrue(called[0]);

        // Login deve continuar funcionando (200) mesmo sem quórum
        MockHttpServletRequest loginReq = new MockHttpServletRequest("POST", "/api/auth/login");
        MockHttpServletResponse loginRes = new MockHttpServletResponse();
        boolean[] loginCalled = {false};
        filter.doFilter(loginReq, loginRes, (req, res) -> loginCalled[0] = true);
        assertTrue(loginCalled[0]);
    }

    @Test
    void deveEscalarQuorumESequencesParaNNos() {
        ClusterProperties props5 = new ClusterProperties();
        props5.setEnabled(true);
        props5.setNodeId(5);
        props5.setTotalNodes(5);
        props5.setSyncSecret("segredo-cluster");
        props5.setQuorumEnabled(true);

        props5.validate();
        assertEquals(3, props5.getQuorumRequired());
        assertEquals("NODE-05", props5.getNodeName());

        ClusterProperties props7 = new ClusterProperties();
        props7.setEnabled(true);
        props7.setNodeId(1);
        props7.setTotalNodes(7);
        props7.setSyncSecret("segredo-cluster");
        props7.setQuorumEnabled(true);
        assertEquals(4, props7.getQuorumRequired());

        assertEquals(5L, ClusterDatabaseBootstrap.computeNextSequenceValue(0L, 5, 5));
        assertEquals(10L, ClusterDatabaseBootstrap.computeNextSequenceValue(5L, 5, 5));
        assertEquals(6L, ClusterDatabaseBootstrap.computeNextSequenceValue(5L, 1, 5));
    }
}
