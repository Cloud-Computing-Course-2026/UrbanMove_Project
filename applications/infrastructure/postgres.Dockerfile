FROM postgres:16-alpine
COPY infra/init-domains.sh /docker-entrypoint-initdb.d/10-domains.sh
COPY infra/init.sql /opt/urbanmove/init.sql
RUN chmod 755 /docker-entrypoint-initdb.d/10-domains.sh
