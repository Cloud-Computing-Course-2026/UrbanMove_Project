FROM python:3.12-slim
WORKDIR /app
COPY lambdas/lake_ingestion/requirements.txt ./
RUN pip install --no-cache-dir -r requirements.txt
COPY lambdas/data_marts/pipeline.py lambdas/data_marts/storage.py lambdas/data_marts/postgres.py ./
COPY lambdas/lake_ingestion/handler.py ./ingestion.py
COPY lambdas/lake_ingestion/worker.py ./
RUN useradd --create-home urbanmove
USER urbanmove
ENTRYPOINT ["python", "worker.py"]
