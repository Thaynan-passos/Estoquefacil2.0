-- =============================================================================
-- V4 — Impede cadastro de setores com nomes duplicados (case/trim-insensitive)
-- =============================================================================

-- Se já existirem setores duplicados no banco (ex.: "Financeiro" e "financeiro"),
-- preserva o registro mais antigo (menor id_setor) e diferencia os demais
-- sem quebrar chaves estrangeiras em funcionario_setor ou requisicao.
WITH ranked AS (
    SELECT id_setor,
           BTRIM(nome) AS nome_limpo,
           ROW_NUMBER() OVER (
               PARTITION BY LOWER(BTRIM(nome))
               ORDER BY id_setor
           ) AS rn
    FROM public.setor
)
UPDATE public.setor s
SET nome = LEFT(r.nome_limpo, 45 - LENGTH(' (' || r.rn || ')')) || ' (' || r.rn || ')'
FROM ranked r
WHERE s.id_setor = r.id_setor
  AND r.rn > 1;

-- Normaliza espaços nas pontas antes de criar o índice único
UPDATE public.setor
SET nome = BTRIM(nome)
WHERE nome <> BTRIM(nome);

CREATE UNIQUE INDEX IF NOT EXISTS uq_setor_nome_lower
    ON public.setor (LOWER(BTRIM(nome)));
