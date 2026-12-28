#!/bin/sh
# Private, disposable CH-FLT-02 proxy. Only the public certificate leaves tmpfs.
set -eu
cd /run/pilot
umask 077
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj /CN=localhost \
    -addext subjectAltName=DNS:localhost -keyout key.pem -out cert.pem 2>/dev/null
previous=initial
while :; do
    targets=""
    mapping=""
    ready=""
    for n in 1 2; do
        ip=$(curl --noproxy '*' -4 -s --max-time 2 -o /dev/null -w '%{remote_ip}:%{http_code}' \
            "http://$PROJECT-fleet-$n:8103/actuator/health/readiness" || true)
        case "$ip" in
            *:200)
                address="${ip%:*}:8103"
                targets="$targets server $address;"
                mapping="$mapping $address r$n;"
                ready="${ready}r$n "
                ;;
        esac
    done
    if [ "$previous" != "$targets" ]; then
        if [ -n "$targets" ]; then
            upstream="upstream fleet { $targets }"
            action="proxy_pass http://fleet;"
        else
            upstream=""
            action="return 503;"
        fi
        cat > candidate.conf <<EOF
worker_processes 1;
pid /run/pilot/nginx.pid;
events {}
http {
    $upstream
    map \$upstream_addr \$replica { default unknown; $mapping }
    log_format evidence '\$sent_http_x_correlation_id \$replica \$status';
    access_log off;
    server {
        listen 127.0.0.1:8080;
        location = /ready { return 200 "$ready"; }
    }
    server {
        listen 8443 ssl;
        ssl_certificate /run/pilot/cert.pem;
        ssl_certificate_key /run/pilot/key.pem;
        location /api/v2/fleet/ {
            access_log /run/pilot/routes evidence;
            proxy_next_upstream off;
            proxy_connect_timeout 2s;
            proxy_read_timeout 5s;
            proxy_redirect off;
            $action
        }
        location / { return 404; }
    }
}
EOF
        nginx -t -q -c /run/pilot/candidate.conf
        mv candidate.conf nginx.conf
        if [ "$previous" = initial ]; then
            nginx -c /run/pilot/nginx.conf
        else
            nginx -c /run/pilot/nginx.conf -s reload
        fi
        previous=$targets
    fi
    kill -0 "$(cat nginx.pid)"
    sleep 1
done
