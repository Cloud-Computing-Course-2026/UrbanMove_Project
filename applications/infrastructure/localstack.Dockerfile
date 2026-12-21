FROM localstack/localstack:3.8
COPY infra/init-s3.sh /etc/localstack/init/ready.d/init-s3.sh
RUN chmod 755 /etc/localstack/init/ready.d/init-s3.sh
