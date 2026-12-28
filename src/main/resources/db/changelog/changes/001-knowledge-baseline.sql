CREATE TABLE knowledge.folder
(
    id                  UUID PRIMARY KEY,
    name                VARCHAR     NOT NULL,
    path                VARCHAR     NOT NULL,
    complete_path       VARCHAR     NOT NULL UNIQUE,
    parent_id           UUID REFERENCES knowledge.folder (id) ON DELETE CASCADE,
    created_by_user_id  UUID        NOT NULL REFERENCES reference_data.users (id),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX folder_parent_id_idx ON knowledge.folder (parent_id);
CREATE INDEX idx_folder_created_by_user_id ON knowledge.folder (created_by_user_id);

CREATE TABLE knowledge.folder_group
(
    folder_id UUID NOT NULL REFERENCES knowledge.folder (id) ON DELETE CASCADE,
    group_id  UUID NOT NULL REFERENCES reference_data.groups (id) ON DELETE CASCADE,
    PRIMARY KEY (folder_id, group_id)
);

CREATE INDEX folder_group_folder_idx ON knowledge.folder_group (folder_id);
CREATE INDEX folder_group_group_idx ON knowledge.folder_group (group_id);

CREATE TABLE knowledge.resource
(
    id                  uuid                  DEFAULT uuid_generate_v4() PRIMARY KEY,
    folder_id           UUID         NOT NULL REFERENCES knowledge.folder (id) ON DELETE CASCADE,
    name                varchar(255) NOT NULL,
    content             text         NOT NULL,
    content_type        varchar(100),
    status              varchar(20)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PROCESSING', 'VECTORIZED', 'ERROR')),
    metadata            jsonb,
    source_type         varchar(20),
    source_name         varchar(500),
    size                bigint,
    created_by_user_id  UUID         NOT NULL REFERENCES reference_data.users (id),
    created_at          TIMESTAMPTZ           DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMPTZ           DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX resource_name_idx ON knowledge.resource (name);
CREATE INDEX resource_status_idx ON knowledge.resource (status);
CREATE INDEX resource_created_at_idx ON knowledge.resource (created_at DESC);
CREATE INDEX resource_folder_idx ON knowledge.resource (folder_id);
CREATE INDEX idx_resource_created_by_user_id ON knowledge.resource (created_by_user_id);

CREATE TABLE knowledge.vector_store
(
    id          text PRIMARY KEY,
    content     text NOT NULL,
    metadata    jsonb,
    embedding   vector(1536),
    resource_id UUID GENERATED ALWAYS AS ((metadata ->> 'resource_id')::uuid
) STORED
        REFERENCES knowledge.resource (id) ON DELETE CASCADE
);

CREATE INDEX vector_store_embedding_idx ON knowledge.vector_store
    USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);

CREATE INDEX vector_store_resource_id_idx ON knowledge.vector_store (resource_id);
