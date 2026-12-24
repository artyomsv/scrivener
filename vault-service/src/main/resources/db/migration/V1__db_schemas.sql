-- Part 02, sections 6.1 and 7. Flyway makes the schema "ops" for its own table before this file.
CREATE SCHEMA vault;
CREATE SCHEMA session;
CREATE SCHEMA corpus;
CREATE SCHEMA audit;

-- With USAGE a role can name a table. Each right on a table comes with the table.
GRANT USAGE ON SCHEMA vault, session, corpus, audit TO docvault_app;
GRANT USAGE ON SCHEMA vault, session, ops TO docvault_worker;
GRANT USAGE ON SCHEMA audit TO docvault_logclean;

-- The running service compares the version of the schema with its own (part 09, section 13).
GRANT SELECT (installed_rank, version, success) ON ops.flyway_schema_history TO docvault_worker;
