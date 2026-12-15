-- =============================================================================
-- V1 — Schema base do EstoqueFacil
-- Gerado a partir das entidades JPA. Flyway aplica apenas uma vez.
-- =============================================================================

-- -------------------------
-- endereco
-- -------------------------
CREATE TABLE IF NOT EXISTS public.endereco (
    id_endereco SERIAL PRIMARY KEY,
    bairro      VARCHAR(45)  NOT NULL,
    rua         VARCHAR(45)  NOT NULL,
    estado      VARCHAR(2)   NOT NULL,
    cep         VARCHAR(8)   NOT NULL,
    cidade      VARCHAR(45)  NOT NULL,
    numero      VARCHAR(20)
);

-- -------------------------
-- telefone
-- -------------------------
CREATE TABLE IF NOT EXISTS public.telefone (
    id_telefone  SERIAL PRIMARY KEY,
    telefone     VARCHAR(11)  NOT NULL,
    tipo         VARCHAR(45)  NOT NULL,
    CONSTRAINT uq_telefone UNIQUE (telefone)
);

-- -------------------------
-- produto
-- -------------------------
CREATE TABLE IF NOT EXISTS public.produto (
    id_produto    SERIAL PRIMARY KEY,
    nome          VARCHAR(45)     NOT NULL,
    codigo_barras VARCHAR(20)     NOT NULL,
    garantia      INT             NOT NULL DEFAULT 0,
    data_cadastro DATE            NOT NULL,
    valor_unitario DECIMAL(10,2)  NOT NULL,
    classificacao VARCHAR(20)     NOT NULL,
    CONSTRAINT uq_produto_nome          UNIQUE (nome),
    CONSTRAINT uq_produto_codigo_barras UNIQUE (codigo_barras)
);

-- -------------------------
-- setor
-- -------------------------
CREATE TABLE IF NOT EXISTS public.setor (
    id_setor          SERIAL PRIMARY KEY,
    nome              VARCHAR(45) NOT NULL,
    capacidade        INT         NOT NULL DEFAULT 0,
    tipo              VARCHAR(30) NOT NULL,
    fk_endereco_setor INT         NOT NULL,
    CONSTRAINT uq_setor_endereco UNIQUE (fk_endereco_setor),
    CONSTRAINT fk_setor_endereco FOREIGN KEY (fk_endereco_setor)
        REFERENCES public.endereco (id_endereco)
);

-- -------------------------
-- funcionario
-- -------------------------
CREATE TABLE IF NOT EXISTS public.funcionario (
    id_funcionario  SERIAL PRIMARY KEY,
    cpf             VARCHAR(11)  NOT NULL,
    nome            VARCHAR(45)  NOT NULL,
    email           VARCHAR(45)  NOT NULL,
    senha_hash      VARCHAR(255) NOT NULL,
    cargo           VARCHAR(20)  NOT NULL,
    ativo           BOOLEAN      NOT NULL DEFAULT TRUE,
    fk_id_endereco  INT          NOT NULL,
    CONSTRAINT uq_funcionario_cpf   UNIQUE (cpf),
    CONSTRAINT uq_funcionario_email UNIQUE (email),
    CONSTRAINT fk_funcionario_endereco FOREIGN KEY (fk_id_endereco)
        REFERENCES public.endereco (id_endereco)
);

-- -------------------------
-- fornecedor
-- -------------------------
CREATE TABLE IF NOT EXISTS public.fornecedor (
    id_fornecedor        SERIAL PRIMARY KEY,
    cnpj                 VARCHAR(14) NOT NULL,
    razao_social         VARCHAR(45) NOT NULL,
    email                VARCHAR(45) NOT NULL,
    fk_endereco_fornecedor INT       NOT NULL,
    CONSTRAINT uq_fornecedor_cnpj         UNIQUE (cnpj),
    CONSTRAINT uq_fornecedor_razao_social UNIQUE (razao_social),
    CONSTRAINT uq_fornecedor_email        UNIQUE (email),
    CONSTRAINT fk_fornecedor_endereco FOREIGN KEY (fk_endereco_fornecedor)
        REFERENCES public.endereco (id_endereco)
);

-- -------------------------
-- funcionario_telefone
-- -------------------------
CREATE TABLE IF NOT EXISTS public.funcionario_telefone (
    fk_id_funcionario INT NOT NULL,
    fk_id_telefone    INT NOT NULL,
    CONSTRAINT pk_funcionario_telefone PRIMARY KEY (fk_id_funcionario, fk_id_telefone),
    CONSTRAINT fk_ft_funcionario FOREIGN KEY (fk_id_funcionario)
        REFERENCES public.funcionario (id_funcionario),
    CONSTRAINT fk_ft_telefone FOREIGN KEY (fk_id_telefone)
        REFERENCES public.telefone (id_telefone)
);

-- -------------------------
-- fornecedor_telefone
-- -------------------------
CREATE TABLE IF NOT EXISTS public.fornecedor_telefone (
    fk_id_fornecedor INT NOT NULL,
    fk_id_telefone   INT NOT NULL,
    CONSTRAINT pk_fornecedor_telefone PRIMARY KEY (fk_id_fornecedor, fk_id_telefone),
    CONSTRAINT fk_fnt_fornecedor FOREIGN KEY (fk_id_fornecedor)
        REFERENCES public.fornecedor (id_fornecedor),
    CONSTRAINT fk_fnt_telefone FOREIGN KEY (fk_id_telefone)
        REFERENCES public.telefone (id_telefone)
);

-- -------------------------
-- funcionario_setor
-- -------------------------
CREATE TABLE IF NOT EXISTS public.funcionario_setor (
    fk_id_funcionario INT  NOT NULL,
    fk_id_setor       INT  NOT NULL,
    data_inicio       DATE NOT NULL,
    CONSTRAINT pk_funcionario_setor PRIMARY KEY (fk_id_funcionario, fk_id_setor),
    CONSTRAINT fk_fs_funcionario FOREIGN KEY (fk_id_funcionario)
        REFERENCES public.funcionario (id_funcionario),
    CONSTRAINT fk_fs_setor FOREIGN KEY (fk_id_setor)
        REFERENCES public.setor (id_setor)
);

-- -------------------------
-- lote
-- -------------------------
CREATE TABLE IF NOT EXISTS public.lote (
    id_lote          SERIAL PRIMARY KEY,
    numero_lote      BIGINT       NOT NULL,
    data_fabricacao  DATE         NOT NULL,
    data_validade    DATE         NOT NULL,
    quantidade       INT          NOT NULL DEFAULT 0,
    data_fornecimento DATE        NOT NULL,
    fk_id_produto    INT          NOT NULL,
    fk_id_fornecedor INT          NOT NULL,
    CONSTRAINT uq_lote_numero_lote UNIQUE (numero_lote),
    CONSTRAINT fk_lote_produto    FOREIGN KEY (fk_id_produto)
        REFERENCES public.produto (id_produto),
    CONSTRAINT fk_lote_fornecedor FOREIGN KEY (fk_id_fornecedor)
        REFERENCES public.fornecedor (id_fornecedor)
);

-- -------------------------
-- movimentacao
-- -------------------------
CREATE TABLE IF NOT EXISTS public.movimentacao (
    id_movimentacao            SERIAL PRIMARY KEY,
    status                     VARCHAR(20)  NOT NULL,
    data_movimentacao          DATE         NOT NULL,
    descricao                  VARCHAR(45)  NOT NULL,
    quantidade                 INT          NOT NULL DEFAULT 0,
    tipo                       VARCHAR(20),
    fk_id_produto              INT          NOT NULL,
    fk_id_funcionario_executor  INT          NOT NULL,
    fk_id_funcionario_aprovador INT          NOT NULL,
    CONSTRAINT fk_mov_produto   FOREIGN KEY (fk_id_produto)
        REFERENCES public.produto (id_produto),
    CONSTRAINT fk_mov_executor  FOREIGN KEY (fk_id_funcionario_executor)
        REFERENCES public.funcionario (id_funcionario),
    CONSTRAINT fk_mov_aprovador FOREIGN KEY (fk_id_funcionario_aprovador)
        REFERENCES public.funcionario (id_funcionario)
);

-- -------------------------
-- requisicao
-- -------------------------
CREATE TABLE IF NOT EXISTS public.requisicao (
    id_requisicao   SERIAL PRIMARY KEY,
    data_requisicao DATE         NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    motivo          VARCHAR(500) NOT NULL,
    codigo_retirada VARCHAR(16)  UNIQUE,
    codigo_utilizado BOOLEAN     NOT NULL DEFAULT FALSE,
    data_retirada   TIMESTAMP,
    fk_id_setor     INT          NOT NULL,
    fk_id_funcionario INT        NOT NULL,
    CONSTRAINT fk_req_setor       FOREIGN KEY (fk_id_setor)
        REFERENCES public.setor (id_setor),
    CONSTRAINT fk_req_funcionario FOREIGN KEY (fk_id_funcionario)
        REFERENCES public.funcionario (id_funcionario)
);

-- -------------------------
-- requisicao_produto
-- -------------------------
CREATE TABLE IF NOT EXISTS public.requisicao_produto (
    fk_id_requisicao    INT NOT NULL,
    fk_id_produto       INT NOT NULL,
    quantidade_solicitada INT NOT NULL DEFAULT 0,
    CONSTRAINT pk_requisicao_produto PRIMARY KEY (fk_id_requisicao, fk_id_produto),
    CONSTRAINT fk_rp_requisicao FOREIGN KEY (fk_id_requisicao)
        REFERENCES public.requisicao (id_requisicao),
    CONSTRAINT fk_rp_produto    FOREIGN KEY (fk_id_produto)
        REFERENCES public.produto (id_produto)
);

-- -------------------------
-- relatorio
-- -------------------------
CREATE TABLE IF NOT EXISTS public.relatorio (
    id_relatorio         SERIAL PRIMARY KEY,
    data_emissao         DATE          NOT NULL,
    descricao            VARCHAR(500)  NOT NULL,
    valor_total_entradas DECIMAL(10,2) NOT NULL DEFAULT 0,
    valor_total_saidas   DECIMAL(10,2) NOT NULL DEFAULT 0,
    data_inicio          DATE          NOT NULL,
    data_fim             DATE          NOT NULL,
    fk_id_funcionario    INT           NOT NULL,
    CONSTRAINT fk_rel_funcionario FOREIGN KEY (fk_id_funcionario)
        REFERENCES public.funcionario (id_funcionario)
);

-- -------------------------
-- password_reset_token
-- -------------------------
CREATE TABLE IF NOT EXISTS public.password_reset_token (
    id               BIGSERIAL    PRIMARY KEY,
    token_hash       VARCHAR(64)  NOT NULL,
    fk_id_funcionario INT         NOT NULL,
    expires_at       TIMESTAMP    NOT NULL,
    used             BOOLEAN      NOT NULL DEFAULT FALSE,
    CONSTRAINT uq_password_reset_token UNIQUE (token_hash),
    CONSTRAINT fk_prt_funcionario FOREIGN KEY (fk_id_funcionario)
        REFERENCES public.funcionario (id_funcionario)
);
