package com.EstoqueFacil.EstoqueFacil.cluster;

import com.EstoqueFacil.EstoqueFacil.service.SetorService;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ClusterSyncIntegrationTest {

    private static final String TEST_SECRET = "segredo-teste-cluster-123";
    private static final String DB_NODE_1 = "cluster_test_node1";
    private static final String DB_NODE_2 = "cluster_test_node2";
    private static final String DB_NODE_3 = "cluster_test_node3";

    private static PostgreSQLContainer<?> container;
    private static String pgHost;
    private static int pgPort;
    private static String pgUser;
    private static String pgPassword;
    private static String adminJdbcUrl;
    private static boolean initialized;

    private static JdbcTemplate node2Jdbc;
    private static JdbcTemplate node3Jdbc;
    private static ClusterEventRepository node2Repo;
    private static ClusterEventRepository node3Repo;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private JdbcTemplate node1Jdbc;

    @Autowired
    private ClusterEventRepository node1Repo;

    @Autowired
    private SetorService setorService;

    @DynamicPropertySource
    static void configureNode1Properties(DynamicPropertyRegistry registry) throws Exception {
        ensureBackendAndDatabasesReady();

        registry.add("spring.datasource.url", () -> jdbcUrlFor(DB_NODE_1));
        registry.add("spring.datasource.username", () -> pgUser);
        registry.add("spring.datasource.password", () -> pgPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
        registry.add("spring.jpa.hibernate.naming.physical-strategy",
                () -> "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy");
        registry.add("cluster.enabled", () -> "true");
        registry.add("cluster.node-id", () -> "1");
        registry.add("cluster.total-nodes", () -> "3");
        registry.add("cluster.sync-secret", () -> TEST_SECRET);
        registry.add("cluster.seed-enabled", () -> "true");
        registry.add("cluster.sync-interval-ms", () -> "600000");
    }

    @BeforeAll
    static void setupPeerDatabases() throws Exception {
        ensureBackendAndDatabasesReady();

        node2Jdbc = initializePeerDatabase(DB_NODE_2, 2);
        node3Jdbc = initializePeerDatabase(DB_NODE_3, 3);

        node2Repo = createRepositoryForPeer(node2Jdbc, 2);
        node3Repo = createRepositoryForPeer(node3Jdbc, 3);
    }

    @AfterAll
    static void cleanup() {
        node2Jdbc = null;
        node3Jdbc = null;
        node2Repo = null;
        node3Repo = null;

        if (adminJdbcUrl != null) {
            try (Connection conn = DriverManager.getConnection(adminJdbcUrl, pgUser, pgPassword);
                 Statement st = conn.createStatement()) {
                st.execute("DROP DATABASE IF EXISTS " + DB_NODE_2 + " WITH (FORCE)");
                st.execute("DROP DATABASE IF EXISTS " + DB_NODE_3 + " WITH (FORCE)");
            } catch (Exception ignored) {
                // Limpeza de melhor esforço em bancos auxiliares de teste
            }
        }

        if (container != null) {
            container.stop();
            container = null;
        }
        initialized = false;
    }

    @Test
    @Order(1)
    void deveParticionarIdsECapturarSeedInicialNoNo1() {
        setorService.criarSetoresPadrao(null);

        Integer setoresNode1 = node1Jdbc.queryForObject("SELECT COUNT(*) FROM public.setor", Integer.class);
        assertEquals(3, setoresNode1);

        Integer eventosSeedNode1 = node1Jdbc.queryForObject("SELECT COUNT(*) FROM public.sync_event", Integer.class);
        assertNotNull(eventosSeedNode1);
        assertTrue(eventosSeedNode1 >= 3, "Deve capturar os setores padrão criados no nó 1 no outbox.");

        pullFromTo(node1Repo, node2Repo);
        pullFromTo(node1Repo, node3Repo);

        assertEquals(3, node2Jdbc.queryForObject("SELECT COUNT(*) FROM public.setor", Integer.class));
        assertEquals(3, node3Jdbc.queryForObject("SELECT COUNT(*) FROM public.setor", Integer.class));

        int idProd1 = insertProduto(node1Jdbc, "Produto Nó 1", "789000000001");
        int idProd2 = insertProduto(node2Jdbc, "Produto Nó 2", "789000000002");
        int idProd3 = insertProduto(node3Jdbc, "Produto Nó 3", "789000000003");

        assertEquals(1, Math.floorMod(idProd1, 3));
        assertEquals(2, Math.floorMod(idProd2, 3));
        assertEquals(0, Math.floorMod(idProd3, 3));

        convergeAllNodes();

        assertEquals(3, node1Jdbc.queryForObject("SELECT COUNT(*) FROM public.produto", Integer.class));
        assertEquals(3, node2Jdbc.queryForObject("SELECT COUNT(*) FROM public.produto", Integer.class));
        assertEquals(3, node3Jdbc.queryForObject("SELECT COUNT(*) FROM public.produto", Integer.class));
    }

    @Test
    @Order(2)
    void deveContinuarGravandoComDoisNosDesligadosESincronizarAoRetornar() {
        int idEnd = insertEndereco(node1Jdbc, "Rua Resiliência", "100", "Centro", "Recife", "PE", "50000001");
        int idTel = insertTelefone(node1Jdbc, "81988887777", "COMERCIAL");
        int idForn = insertFornecedor(node1Jdbc, "11222333000181", "Fornecedor Offline Ltda", "contato@offline.com", idEnd);
        node1Jdbc.update(
                "INSERT INTO public.fornecedor_telefone (fk_id_fornecedor, fk_id_telefone) VALUES (?, ?)",
                idForn, idTel
        );

        int idProd = insertProduto(node1Jdbc, "Produto Isolado", "789111111111");
        node1Jdbc.update("UPDATE public.produto SET valor_unitario = 49.90 WHERE id_produto = ?", idProd);

        pullFromTo(node1Repo, node2Repo);
        pullFromTo(node1Repo, node3Repo);

        assertEquals(1, node2Jdbc.queryForObject(
                "SELECT COUNT(*) FROM public.fornecedor_telefone WHERE fk_id_fornecedor = ? AND fk_id_telefone = ?",
                Integer.class, idForn, idTel
        ));
        assertEquals(1, node3Jdbc.queryForObject(
                "SELECT COUNT(*) FROM public.fornecedor_telefone WHERE fk_id_fornecedor = ? AND fk_id_telefone = ?",
                Integer.class, idForn, idTel
        ));

        String valorNo3 = node3Jdbc.queryForObject(
                "SELECT valor_unitario::text FROM public.produto WHERE id_produto = ?",
                String.class, idProd
        );
        assertEquals("49.90", valorNo3);

        node1Jdbc.update("DELETE FROM public.fornecedor_telefone WHERE fk_id_fornecedor = ? AND fk_id_telefone = ?", idForn, idTel);
        node1Jdbc.update("DELETE FROM public.produto WHERE id_produto = ?", idProd);

        pullFromTo(node1Repo, node2Repo);
        pullFromTo(node1Repo, node3Repo);

        assertEquals(0, node2Jdbc.queryForObject(
                "SELECT COUNT(*) FROM public.produto WHERE id_produto = ?", Integer.class, idProd
        ));
        assertEquals(0, node3Jdbc.queryForObject(
                "SELECT COUNT(*) FROM public.fornecedor_telefone WHERE fk_id_fornecedor = ? AND fk_id_telefone = ?",
                Integer.class, idForn, idTel
        ));
    }

    @Test
    @Order(3)
    void deveReplicarTransitivaQuandoNoDeOrigemDesliga() {
        int idTransitivo = insertProduto(node1Jdbc, "Produto Transitivo", "789222222222");

        pullFromTo(node1Repo, node2Repo);
        pullFromTo(node2Repo, node3Repo);

        String nomeNo3 = node3Jdbc.queryForObject(
                "SELECT nome FROM public.produto WHERE id_produto = ?",
                String.class, idTransitivo
        );
        assertEquals("Produto Transitivo", nomeNo3);
    }

    @Test
    @Order(4)
    void deveResolverConflitosLwwEUnicidadeSemTravarFila() {
        convergeAllNodes();

        Integer produtoId = node1Jdbc.queryForObject(
                "SELECT id_produto FROM public.produto WHERE codigo_barras = '789000000001'",
                Integer.class
        );
        assertNotNull(produtoId);

        node1Jdbc.update("UPDATE public.produto SET nome = 'Nome Mais Recente' WHERE id_produto = ?", produtoId);
        Instant passado = Instant.now().minusSeconds(120);
        SyncEventDto eventoAntigo = new SyncEventDto(
                2,
                9001L,
                9001L,
                "produto",
                ClusterConstants.OPERATION_UPDATE,
                "id_produto=" + produtoId,
                """
                {"id_produto":%d,"nome":"Nome Antigo Offline","codigo_barras":"789000000001","garantia":12,"data_cadastro":"2026-01-01","valor_unitario":10.00,"classificacao":"CONSUMO"}
                """.formatted(produtoId),
                passado
        );

        insertProduto(node2Jdbc, "Produto Conflito A", "789999999999");
        insertProduto(node3Jdbc, "Produto Conflito B", "789999999999");

        pullFromTo(node2Repo, node1Repo);
        pullFromTo(node3Repo, node1Repo);

        SyncApplyResult resultadoLww = node1Repo.applyIncomingEvent(eventoAntigo);
        assertEquals(SyncApplyResult.CONFLICT_IGNORED_LWW, resultadoLww);
        assertEquals("Nome Mais Recente", node1Jdbc.queryForObject(
                "SELECT nome FROM public.produto WHERE id_produto = ?", String.class, produtoId
        ));

        assertTrue(node1Repo.countConflicts() >= 2, "Conflitos LWW e de unicidade devem ser auditados.");

        int idPosterior = insertProduto(node3Jdbc, "Produto Após Conflito", "789333333333");
        pullFromTo(node3Repo, node1Repo);
        assertEquals(1, node1Jdbc.queryForObject(
                "SELECT COUNT(*) FROM public.produto WHERE id_produto = ?", Integer.class, idPosterior
        ));
    }

    @Test
    @Order(5)
    void deveExigirAutenticacaoNosEndpointsInternosEProtegerStatus() throws Exception {
        Filter securityFilter = webApplicationContext.getBean("springSecurityFilterChain", Filter.class);
        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .addFilters(securityFilter)
                .build();

        mockMvc.perform(get("/internal/sync/ping"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/internal/sync/ping")
                        .header(ClusterConstants.SYNC_HEADER_NAME, "token-invalido"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/internal/sync/ping")
                        .header(ClusterConstants.SYNC_HEADER_NAME, TEST_SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.nodeId").value(1));

        mockMvc.perform(get("/internal/sync/events")
                        .header(ClusterConstants.SYNC_HEADER_NAME, TEST_SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responderNodeId").value(1));

        mockMvc.perform(get("/api/cluster/status"))
                .andExpect(result -> assertFalse(
                        result.getResponse().getStatus() == 200,
                        "Endpoint administrativo não pode responder 200 sem login."
                ));
    }

    private static synchronized void ensureBackendAndDatabasesReady() throws Exception {
        if (initialized) {
            return;
        }

        String configuredPort = System.getProperty("test.pg.port");
        if (configuredPort != null && !configuredPort.isBlank()) {
            pgHost = System.getProperty("test.pg.host", "localhost");
            pgPort = Integer.parseInt(configuredPort.trim());
            pgUser = System.getProperty("test.pg.user", "test");
            pgPassword = System.getProperty("test.pg.password", "test");
            adminJdbcUrl = jdbcUrlFor("postgres");
        } else {
            boolean dockerAvailable = DockerClientFactory.instance().isDockerAvailable();
            Assumptions.assumeTrue(
                    dockerAvailable,
                    "Requer Docker ou -Dtest.pg.port para executar o teste de integração."
            );
            container = new PostgreSQLContainer<>("postgres:17-alpine")
                    .withDatabaseName("postgres")
                    .withUsername("test")
                    .withPassword("test");
            container.start();
            pgHost = container.getHost();
            pgPort = container.getMappedPort(5432);
            pgUser = container.getUsername();
            pgPassword = container.getPassword();
            adminJdbcUrl = container.getJdbcUrl();
        }

        recreateDatabase(DB_NODE_1);
        recreateDatabase(DB_NODE_2);
        recreateDatabase(DB_NODE_3);
        initialized = true;
    }

    private static void recreateDatabase(String dbName) throws Exception {
        try (Connection conn = DriverManager.getConnection(adminJdbcUrl, pgUser, pgPassword);
             Statement st = conn.createStatement()) {
            st.execute("DROP DATABASE IF EXISTS " + dbName + " WITH (FORCE)");
            st.execute("CREATE DATABASE " + dbName);
        }
    }

    private void convergeAllNodes() {
        pullFromTo(node1Repo, node2Repo);
        pullFromTo(node1Repo, node3Repo);
        pullFromTo(node2Repo, node1Repo);
        pullFromTo(node2Repo, node3Repo);
        pullFromTo(node3Repo, node1Repo);
        pullFromTo(node3Repo, node2Repo);
    }

    private static void pullFromTo(ClusterEventRepository source, ClusterEventRepository target) {
        for (int round = 0; round < ClusterConstants.MAX_PULL_ROUNDS_PER_CYCLE; round++) {
            Map<Integer, Long> cursors = target.getCurrentCursors();
            SyncPullResponse response = source.findEventsAfterCursors(cursors, ClusterConstants.DEFAULT_BATCH_SIZE);
            if (response.events().isEmpty()) {
                break;
            }
            for (SyncEventDto event : response.events()) {
                target.applyIncomingEvent(event);
            }
            if (!response.hasMore()) {
                break;
            }
        }
    }

    private static int insertProduto(JdbcTemplate jdbc, String nome, String codigoBarras) {
        return jdbc.queryForObject(
                """
                INSERT INTO public.produto (nome, codigo_barras, garantia, data_cadastro, valor_unitario, classificacao)
                VALUES (?, ?, 12, CURRENT_DATE, 25.50, 'CONSUMO')
                RETURNING id_produto
                """,
                Integer.class,
                nome, codigoBarras
        );
    }

    private static int insertEndereco(
            JdbcTemplate jdbc, String rua, String numero, String bairro, String cidade, String estado, String cep
    ) {
        return jdbc.queryForObject(
                """
                INSERT INTO public.endereco (rua, numero, bairro, cidade, estado, cep)
                VALUES (?, ?, ?, ?, ?, ?)
                RETURNING id_endereco
                """,
                Integer.class,
                rua, numero, bairro, cidade, estado, cep
        );
    }

    private static int insertTelefone(JdbcTemplate jdbc, String telefone, String tipo) {
        return jdbc.queryForObject(
                """
                INSERT INTO public.telefone (telefone, tipo)
                VALUES (?, ?)
                RETURNING id_telefone
                """,
                Integer.class,
                telefone, tipo
        );
    }

    private static int insertFornecedor(
            JdbcTemplate jdbc, String cnpj, String razaoSocial, String email, int enderecoId
    ) {
        return jdbc.queryForObject(
                """
                INSERT INTO public.fornecedor (cnpj, razao_social, email, fk_endereco_fornecedor)
                VALUES (?, ?, ?, ?)
                RETURNING id_fornecedor
                """,
                Integer.class,
                cnpj, razaoSocial, email, enderecoId
        );
    }

    private static String jdbcUrlFor(String dbName) {
        return "jdbc:postgresql://" + pgHost + ":" + pgPort + "/" + dbName;
    }

    private static JdbcTemplate initializePeerDatabase(String dbName, int nodeId) {
        DriverManagerDataSource ds = new DriverManagerDataSource(jdbcUrlFor(dbName), pgUser, pgPassword);
        ds.setDriverClassName("org.postgresql.Driver");

        LocalContainerEntityManagerFactoryBean emf = new LocalContainerEntityManagerFactoryBean();
        emf.setDataSource(ds);
        emf.setPackagesToScan("com.EstoqueFacil.EstoqueFacil.model");
        emf.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        Properties jpaProps = new Properties();
        jpaProps.setProperty("hibernate.hbm2ddl.auto", "create");
        jpaProps.setProperty("hibernate.physical_naming_strategy",
                "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy");
        emf.setJpaProperties(jpaProps);
        emf.afterPropertiesSet();
        emf.destroy();

        JdbcTemplate jdbc = new JdbcTemplate(ds);
        ClusterProperties props = createPeerProperties(nodeId);
        new ClusterDatabaseBootstrap(jdbc, props).initialize(jdbc, props);
        return jdbc;
    }

    private static ClusterEventRepository createRepositoryForPeer(JdbcTemplate jdbc, int nodeId) {
        DataSourceTransactionManager txManager = new DataSourceTransactionManager(jdbc.getDataSource());
        return new ClusterEventRepository(jdbc, txManager, createPeerProperties(nodeId));
    }

    private static ClusterProperties createPeerProperties(int nodeId) {
        ClusterProperties props = new ClusterProperties();
        props.setEnabled(true);
        props.setNodeId(nodeId);
        props.setTotalNodes(3);
        props.setSyncSecret(TEST_SECRET);
        props.setSeedEnabled(false);
        return props;
    }
}
