# Tres data marts

pipeline.py normaliza y deduplica eventos, valida conflictos y calcula mobility, economy y maintenance. Los costes preliminares se suman mediante Decimal y por moneda.

Cada reconstrucción escribe trusted y una generación completa bajo curated/. El manifest se publica tras los tres objetos. postgres.py bloquea la reconstrucción antes de leer el lago y activa los tres snapshots en una transacción.

La generación depende del contenido y permite reproceso idempotente. El worker actual reconstruye el conjunto completo de eventos, apropiado para el volumen de demostración. Mayores volúmenes requieren particiones y agregación incremental verificable.

Ejecutar pruebas desde la raíz con python -m unittest discover -s applications/lambdas/data_marts -v. Con DATA_LAKE_DIRECTORY, handler.py usa FileStore. S3 se selecciona con DATA_LAKE_BUCKET y S3_ENDPOINT_URL. ANALYTICS_DSN y PGPASSWORD activan la publicación PostgreSQL.

Los indicadores de liquidación requieren productores de Monedero. Otras métricas avanzadas requieren completar sus proyecciones. Consultar [analítica](../../../docs/analitica.md).
