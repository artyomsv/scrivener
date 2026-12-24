-- Part 02, sections 6.1 and 7. Flyway makes the schema "ops" for its own table before this file.
CREATE SCHEMA vault;
CREATE SCHEMA session;
CREATE SCHEMA corpus;
CREATE SCHEMA audit;

-- With USAGE a role can name a table. Each right on a table comes with the table.
GRANT USAGE ON SCHEMA vault, session, corpus, audit TO docvault_app;
GRANT USAGE ON SCHEMA vault, session, ops TO docvault_worker;
GRANT USAGE ON SCHEMA audit TO docvault_logclean;
