-- FindBack v2.0.0: Hybrid RAG (pgvector HNSW + Full-Text Search + RRF + Geo-Temporal Filtering)
-- Also adds cursor/offset item pagination and privacy-preserving RAG observability telemetry.

begin;

create extension if not exists vector with schema extensions;
create extension if not exists pg_trgm with schema extensions;
create extension if not exists unaccent with schema extensions;

-- ---------------------------------------------------------------------------
-- 1. Dedicated relational vector index table (public item fields ONLY;
--    never indexes `private_details` so hidden ownership proof cannot leak).
-- ---------------------------------------------------------------------------
create table if not exists public.item_embeddings (
    item_id text primary key,
    owner_id text not null,
    item_type text not null check (item_type in ('LOST', 'FOUND')),
    category text not null,
    status text not null default 'ACTIVE',
    title text not null,
    location_name text not null default '',
    latitude double precision not null,
    longitude double precision not null,
    event_date_ms bigint not null,
    chunk_text text not null,
    content_hash text not null,
    embedding_model text not null default 'gemini-embedding-2',
    embedding extensions.vector(768) not null,
    fts tsvector generated always as (to_tsvector('simple', coalesce(chunk_text, ''))) stored,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

-- HNSW cosine index for fast Approximate Nearest Neighbor (ANN) vector search
create index if not exists idx_item_embeddings_hnsw
    on public.item_embeddings
    using hnsw (embedding extensions.vector_cosine_ops)
    with (m = 16, ef_construction = 64);

-- GIN full-text index & trigram index for lexical / Vietnamese typo tolerance
create index if not exists idx_item_embeddings_fts
    on public.item_embeddings using gin (fts);

create index if not exists idx_item_embeddings_trgm
    on public.item_embeddings using gin (chunk_text extensions.gin_trgm_ops);

-- Metadata composite index for pre-filtering active LOST/FOUND items
create index if not exists idx_item_embeddings_filters
    on public.item_embeddings (status, item_type, category, event_date_ms desc);

alter table public.item_embeddings enable row level security;
revoke all on public.item_embeddings from public, anon, authenticated;
grant select on public.item_embeddings to authenticated;

drop policy if exists item_embeddings_read on public.item_embeddings;
create policy item_embeddings_read on public.item_embeddings
    for select to authenticated
    using (status in ('ACTIVE', 'MATCHED'));

-- ---------------------------------------------------------------------------
-- 2. Privacy-preserving RAG observability & telemetry table
-- ---------------------------------------------------------------------------
create table if not exists findback_private.rag_telemetry (
    id bigint generated always as identity primary key,
    user_id uuid,
    query_hash text not null,
    embedding_model text not null,
    generation_model text not null,
    retrieved_count integer not null default 0,
    cited_count integer not null default 0,
    guardrail_flagged boolean not null default false,
    guardrail_reason text,
    retrieval_ms integer not null default 0,
    generation_ms integer not null default 0,
    total_ms integer not null default 0,
    created_at timestamptz not null default now()
);

alter table findback_private.rag_telemetry enable row level security;
revoke all on findback_private.rag_telemetry from public, anon, authenticated;

-- ---------------------------------------------------------------------------
-- 3. Service-role RPC: Idempotent upsert of an item's embedding vector
-- ---------------------------------------------------------------------------
create or replace function public.findback_upsert_item_embedding(
    p_item_id text,
    p_owner_id text,
    p_item_type text,
    p_category text,
    p_status text,
    p_title text,
    p_location_name text,
    p_latitude double precision,
    p_longitude double precision,
    p_event_date_ms bigint,
    p_chunk_text text,
    p_content_hash text,
    p_embedding_model text,
    p_embedding extensions.vector(768)
) returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
begin
    insert into public.item_embeddings (
        item_id, owner_id, item_type, category, status, title, location_name,
        latitude, longitude, event_date_ms, chunk_text, content_hash,
        embedding_model, embedding, updated_at
    )
    values (
        p_item_id, p_owner_id, p_item_type, p_category, p_status, p_title, p_location_name,
        round(p_latitude::numeric, 3)::double precision,
        round(p_longitude::numeric, 3)::double precision,
        p_event_date_ms, p_chunk_text, p_content_hash,
        p_embedding_model, p_embedding, now()
    )
    on conflict (item_id) do update set
        status = excluded.status,
        title = excluded.title,
        location_name = excluded.location_name,
        latitude = excluded.latitude,
        longitude = excluded.longitude,
        event_date_ms = excluded.event_date_ms,
        chunk_text = excluded.chunk_text,
        content_hash = excluded.content_hash,
        embedding_model = excluded.embedding_model,
        embedding = excluded.embedding,
        updated_at = now()
    where public.item_embeddings.content_hash <> excluded.content_hash
       or public.item_embeddings.status <> excluded.status;

    return jsonb_build_object('item_id', p_item_id, 'indexed', true);
end;
$$;

revoke all on function public.findback_upsert_item_embedding(
    text, text, text, text, text, text, text, double precision, double precision,
    bigint, text, text, text, extensions.vector
) from public, anon, authenticated;
grant execute on function public.findback_upsert_item_embedding(
    text, text, text, text, text, text, text, double precision, double precision,
    bigint, text, text, text, extensions.vector
) to service_role;

-- ---------------------------------------------------------------------------
-- 4. Hybrid Search RPC: Dense Cosine (pgvector HNSW) + Lexical (FTS/Trigram)
--    + Reciprocal Rank Fusion (RRF) + Geo-Temporal & Safety Metadata Filters
-- ---------------------------------------------------------------------------
create or replace function public.findback_hybrid_search(
    p_query_text text,
    p_query_embedding extensions.vector(768),
    p_viewer_id text default null,
    p_item_type text default null,
    p_category text default null,
    p_user_lat double precision default null,
    p_user_lon double precision default null,
    p_radius_km double precision default null,
    p_days_window integer default null,
    p_exclude_owner_id text default null,
    p_top_k integer default 8,
    p_rrf_k integer default 60,
    p_dense_weight double precision default 0.65,
    p_lexical_weight double precision default 0.35
) returns table (
    item_id text,
    owner_id text,
    item_type text,
    category text,
    status text,
    title text,
    location_name text,
    latitude double precision,
    longitude double precision,
    event_date_ms bigint,
    chunk_text text,
    dense_score double precision,
    lexical_score double precision,
    rrf_score double precision,
    distance_km double precision
)
language sql
stable
security definer
set search_path = ''
as $$
with candidates as (
    select
        e.*,
        case
            when p_user_lat is not null and p_user_lon is not null then
                6371.0 * 2.0 * asin(least(1.0, sqrt(
                    power(sin(radians(e.latitude - p_user_lat) / 2.0), 2) +
                    cos(radians(p_user_lat)) * cos(radians(e.latitude)) *
                    power(sin(radians(e.longitude - p_user_lon) / 2.0), 2)
                )))
            else null
        end as dist_km
    from public.item_embeddings e
    where e.status in ('ACTIVE', 'MATCHED')
      and (p_item_type is null or e.item_type = p_item_type)
      and (p_category is null or e.category = p_category)
      and (p_exclude_owner_id is null or e.owner_id <> p_exclude_owner_id)
      and (
          p_viewer_id is null
          or not findback_private.blocked(p_viewer_id, e.owner_id)
      )
      and (
          p_days_window is null
          or p_days_window <= 0
          or e.event_date_ms >= (extract(epoch from now()) * 1000)::bigint - (p_days_window::bigint * 86400000)
      )
),
geo_filtered as (
    select *
    from candidates
    where p_radius_km is null
       or p_radius_km <= 0
       or dist_km is null
       or dist_km <= p_radius_km
),
dense_ranked as (
    select
        g.item_id,
        greatest(0.0, 1.0 - (g.embedding <=> p_query_embedding)) as dense_sim,
        row_number() over (order by g.embedding <=> p_query_embedding asc) as dense_rank
    from geo_filtered g
    order by g.embedding <=> p_query_embedding asc
    limit greatest(p_top_k * 4, 24)
),
lexical_ranked as (
    select
        g.item_id,
        (
            coalesce(ts_rank_cd(g.fts, plainto_tsquery('simple', coalesce(p_query_text, ''))), 0.0) * 0.6 +
            coalesce(extensions.similarity(g.chunk_text, coalesce(p_query_text, '')), 0.0) * 0.4
        ) as lex_sim,
        row_number() over (
            order by (
                coalesce(ts_rank_cd(g.fts, plainto_tsquery('simple', coalesce(p_query_text, ''))), 0.0) * 0.6 +
                coalesce(extensions.similarity(g.chunk_text, coalesce(p_query_text, '')), 0.0) * 0.4
            ) desc
        ) as lex_rank
    from geo_filtered g
    where coalesce(trim(p_query_text), '') <> ''
    limit greatest(p_top_k * 4, 24)
),
fused as (
    select
        g.item_id,
        g.owner_id,
        g.item_type,
        g.category,
        g.status,
        g.title,
        g.location_name,
        g.latitude,
        g.longitude,
        g.event_date_ms,
        g.chunk_text,
        coalesce(d.dense_sim, 0.0) as dense_score,
        coalesce(l.lex_sim, 0.0) as lexical_score,
        (
            coalesce(p_dense_weight / (p_rrf_k + d.dense_rank), 0.0) +
            coalesce(p_lexical_weight / (p_rrf_k + l.lex_rank), 0.0)
        ) as rrf_score,
        g.dist_km as distance_km
    from geo_filtered g
    left join dense_ranked d on d.item_id = g.item_id
    left join lexical_ranked l on l.item_id = g.item_id
    where d.item_id is not null or l.item_id is not null
)
select *
from fused
order by rrf_score desc, dense_score desc
limit least(greatest(p_top_k, 1), 25);
$$;

revoke all on function public.findback_hybrid_search(
    text, extensions.vector, text, text, text, double precision, double precision,
    double precision, integer, text, integer, integer, double precision, double precision
) from public, anon, authenticated;
grant execute on function public.findback_hybrid_search(
    text, extensions.vector, text, text, text, double precision, double precision,
    double precision, integer, text, integer, integer, double precision, double precision
) to service_role;

-- ---------------------------------------------------------------------------
-- 5. Paginated public items RPC (replaces unbounded full-table snapshot reads)
-- ---------------------------------------------------------------------------
create or replace function public.findback_items_page(
    p_limit integer default 20,
    p_offset integer default 0,
    p_type text default null,
    p_category text default null
) returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
with filtered as (
    select data
    from public.fb_documents
    where collection = 'items'
      and (p_type is null or data->>'type' = p_type)
      and (p_category is null or data->>'category' = p_category)
    order by (data->>'createdAt')::bigint desc
    limit least(greatest(p_limit, 1), 50) + 1
    offset greatest(p_offset, 0)
),
items_array as (
    select coalesce(jsonb_agg(data), '[]'::jsonb) as items
    from (select data from filtered limit least(greatest(p_limit, 1), 50)) q
)
select jsonb_build_object(
    'items', (select items from items_array),
    'hasMore', (select count(*) > least(greatest(p_limit, 1), 50) from filtered),
    'nextOffset', greatest(p_offset, 0) + least(greatest(p_limit, 1), 50)
);
$$;

revoke all on function public.findback_items_page(integer, integer, text, text) from public, anon;
grant execute on function public.findback_items_page(integer, integer, text, text) to authenticated;

-- ---------------------------------------------------------------------------
-- 6. RAG telemetry logging RPC (service_role only)
-- ---------------------------------------------------------------------------
create or replace function public.findback_log_rag_telemetry(
    p_user_id uuid,
    p_query_hash text,
    p_embedding_model text,
    p_generation_model text,
    p_retrieved_count integer,
    p_cited_count integer,
    p_guardrail_flagged boolean,
    p_guardrail_reason text,
    p_retrieval_ms integer,
    p_generation_ms integer,
    p_total_ms integer
) returns void
language sql
security definer
set search_path = ''
as $$
    insert into findback_private.rag_telemetry (
        user_id, query_hash, embedding_model, generation_model,
        retrieved_count, cited_count, guardrail_flagged, guardrail_reason,
        retrieval_ms, generation_ms, total_ms
    ) values (
        p_user_id, p_query_hash, p_embedding_model, p_generation_model,
        p_retrieved_count, p_cited_count, p_guardrail_flagged, p_guardrail_reason,
        p_retrieval_ms, p_generation_ms, p_total_ms
    );
$$;

revoke all on function public.findback_log_rag_telemetry(
    uuid, text, text, text, integer, integer, boolean, text, integer, integer, integer
) from public, anon, authenticated;
grant execute on function public.findback_log_rag_telemetry(
    uuid, text, text, text, integer, integer, boolean, text, integer, integer, integer
) to service_role;

commit;
