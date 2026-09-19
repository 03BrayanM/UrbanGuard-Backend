#!/bin/sh
set -eu

read_secret() {
  variable_name=$1
  file_variable_name="${variable_name}_FILE"
  file_path=$(printenv "$file_variable_name" 2>/dev/null || true)
  if [ -n "$file_path" ] && [ -f "$file_path" ]; then
    cat "$file_path"
  else
    printenv "$variable_name"
  fi
}

identity_db_password=$(read_secret IDENTITY_DB_PASSWORD)
community_db_password=$(read_secret COMMUNITY_DB_PASSWORD)

psql --username "$POSTGRES_ADMIN_USER" --dbname postgres \
  --set=identity_db_name="$IDENTITY_DB_NAME" \
  --set=identity_db_user="$IDENTITY_DB_USER" \
  --set=identity_db_password="$identity_db_password" \
  --set=community_db_name="$COMMUNITY_DB_NAME" \
  --set=community_db_user="$COMMUNITY_DB_USER" \
  --set=community_db_password="$community_db_password" <<-'SQL'
    SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', :'identity_db_user', :'identity_db_password')
    WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = :'identity_db_user') \gexec

    SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', :'community_db_user', :'community_db_password')
    WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = :'community_db_user') \gexec

    SELECT format('CREATE DATABASE %I OWNER %I', :'identity_db_name', :'identity_db_user')
    WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = :'identity_db_name') \gexec

    SELECT format('CREATE DATABASE %I OWNER %I', :'community_db_name', :'community_db_user')
    WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = :'community_db_name') \gexec

    SELECT format('ALTER DATABASE %I OWNER TO %I', :'identity_db_name', :'identity_db_user') \gexec
    SELECT format('ALTER DATABASE %I OWNER TO %I', :'community_db_name', :'community_db_user') \gexec

    SELECT format('REVOKE CONNECT ON DATABASE %I FROM PUBLIC', :'identity_db_name') \gexec
    SELECT format('REVOKE CONNECT ON DATABASE %I FROM PUBLIC', :'community_db_name') \gexec
    SELECT format('GRANT CONNECT ON DATABASE %I TO %I', :'identity_db_name', :'identity_db_user') \gexec
    SELECT format('GRANT CONNECT ON DATABASE %I TO %I', :'community_db_name', :'community_db_user') \gexec
SQL
