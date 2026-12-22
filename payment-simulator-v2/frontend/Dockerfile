FROM nginx:1.28-alpine
COPY infra/web.conf /etc/nginx/conf.d/default.conf
COPY frontend/dist/ /usr/share/nginx/html/
EXPOSE 443
HEALTHCHECK --interval=15s --timeout=5s --start-period=10s --retries=5 CMD wget --no-check-certificate -q -O /dev/null https://127.0.0.1/healthz || exit 1
