FROM postgres:16-alpine
COPY infrastructure/init-domains.sh /docker-entrypoint-initdb.d/10-domains.sh
COPY infrastructure/init.sql /opt/urbanmove/init.sql
RUN chmod 755 /docker-entrypoint-initdb.d/10-domains.sh
