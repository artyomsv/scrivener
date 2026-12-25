-- Part 02, sections 6.12 and 7.1. Public data, so no table has a row rule or the ID of a vault.
CREATE TABLE corpus.source (
  id            UUID PRIMARY KEY,
  publisher     TEXT NOT NULL,
  title         TEXT NOT NULL,                    -- official title, original language
  url           TEXT NOT NULL,
  jurisdiction  TEXT NOT NULL,                    -- for example 'CH' or 'CH-ZH'
  version       INT  NOT NULL DEFAULT 1,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT source_texts_ck        CHECK (length(publisher) BETWEEN 1 AND 200 AND length(title) BETWEEN 1 AND 400),
  CONSTRAINT source_url_ck          CHECK (url ~ '^https://' AND length(url) <= 1000),
  CONSTRAINT source_jurisdiction_ck CHECK (jurisdiction ~ '^[A-Z]{2}(-[A-Z0-9]{1,3})?$'),
  CONSTRAINT source_version_no_ck   CHECK (version >= 1)
);

CREATE TABLE corpus.source_version (
  id               UUID PRIMARY KEY,
  source_id        UUID NOT NULL REFERENCES corpus.source (id),
  number           INT  NOT NULL,                 -- 1, 2, 3 ... per source
  state            TEXT NOT NULL DEFAULT 'DRAFT',
  valid_from_year  INT  NOT NULL,                 -- first year for which the text is valid
  valid_to_year    INT,                           -- NULL = open end
  valid_from       DATE,                          -- legal date, if the source names one
  valid_to         DATE,
  downloaded_on    DATE NOT NULL,
  need_id          TEXT,                          -- ID of a SourceNeed of a pack
  media_type       TEXT,
  file_bytes       INT,                           -- signed as INT (part 06)
  file_sha256      BYTEA,
  text_sha256      BYTEA,
  page_count       INT,
  file_object      UUID,                          -- name in the bucket "corpus"
  text_object      UUID,
  signature        BYTEA,                         -- over the file hash and all fields of FR-51 (part 06)
  created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
  approved_at      TIMESTAMPTZ,
  CONSTRAINT source_version_number_uq UNIQUE (source_id, number),
  CONSTRAINT source_version_state_ck  CHECK (state IN ('DRAFT', 'APPROVED', 'REPLACED', 'WITHDRAWN')),
  CONSTRAINT source_version_years_ck  CHECK (valid_to_year IS NULL OR valid_to_year >= valid_from_year),
  CONSTRAINT source_version_dates_ck  CHECK (valid_to IS NULL OR valid_from IS NULL OR valid_to >= valid_from),
  CONSTRAINT source_version_hash_ck   CHECK (octet_length(file_sha256) = 32 AND octet_length(text_sha256) = 32),
  CONSTRAINT source_version_signature_ck CHECK (octet_length(signature) = 64),
  CONSTRAINT source_version_ready_ck  CHECK (state IN ('DRAFT', 'WITHDRAWN') OR num_nulls(media_type, file_bytes,
    file_sha256, text_sha256, page_count, file_object, text_object, signature, approved_at) = 0)
);
CREATE UNIQUE INDEX source_version_one_approved_uq
  ON corpus.source_version (source_id, valid_from_year) WHERE state = 'APPROVED';

CREATE TABLE corpus.corpus_release (
  id             UUID PRIMARY KEY,
  number         INT    NOT NULL,
  version_ids    UUID[] NOT NULL,                 -- sorted; all are APPROVED at this time
  bundle_object  UUID   NOT NULL,                 -- file that the sandbox gets, in the bucket "corpus"
  bundle_sha256  BYTEA  NOT NULL,
  signature      BYTEA  NOT NULL,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT corpus_release_number_uq UNIQUE (number),
  CONSTRAINT corpus_release_hash_ck   CHECK (octet_length(bundle_sha256) = 32),
  CONSTRAINT corpus_release_signature_ck CHECK (octet_length(signature) = 64)
);

CREATE TABLE corpus.corpus_event (
  id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  editor_sub  TEXT NOT NULL,
  action      TEXT NOT NULL,
  source_id   UUID NOT NULL REFERENCES corpus.source (id),
  version_id  UUID REFERENCES corpus.source_version (id),
  release_id  UUID REFERENCES corpus.corpus_release (id),
  CONSTRAINT corpus_event_action_ck CHECK (action IN ('SOURCE_ADDED', 'VERSION_ADDED', 'FILE_STORED', 'APPROVED',
    'REPLACED', 'WITHDRAWN'))
);
CREATE INDEX corpus_event_source_ix ON corpus.corpus_event (source_id, id DESC);

-- No right to delete: a stored answer can cite each version and each release.
GRANT SELECT, INSERT, UPDATE ON corpus.source, corpus.source_version TO docvault_app;
GRANT SELECT, INSERT ON corpus.corpus_release, corpus.corpus_event TO docvault_app;
