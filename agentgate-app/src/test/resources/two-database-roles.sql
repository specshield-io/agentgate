-- What the production database bootstrap does (infra), for TwoDatabaseRolesIT: a schema owner that runs Flyway, and a
-- restricted application login role that is a member of the group role agentgate_runtime, which the migrations' grants
-- go to.
CREATE ROLE agentgate_owner LOGIN PASSWORD 'owner-only-for-tests';
CREATE ROLE agentgate_app LOGIN PASSWORD 'app-only-for-tests';
CREATE ROLE agentgate_runtime NOLOGIN;
GRANT agentgate_runtime TO agentgate_app;
CREATE DATABASE agentgate OWNER agentgate_owner;
REVOKE ALL ON DATABASE agentgate FROM PUBLIC;
GRANT CONNECT, TEMPORARY ON DATABASE agentgate TO agentgate_app;
