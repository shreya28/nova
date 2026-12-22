# NOVA ML service. Non-root image (about 570 MB, mostly numpy/scipy/scikit-learn); listens on 8090 inside the container.
FROM python:3.15-slim

ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 PIP_NO_CACHE_DIR=1 PIP_DISABLE_PIP_VERSION_CHECK=1 \
    NOVA_ML_HOST=0.0.0.0 NOVA_ML_PORT=8090

WORKDIR /srv
COPY requirements.txt .
RUN pip install -r requirements.txt && useradd --system --uid 10001 nova
COPY app ./app
COPY run.py .

USER nova
EXPOSE 8090
HEALTHCHECK --interval=15s --timeout=5s --retries=5 \
  CMD python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8090/health', timeout=4)"
CMD ["python", "run.py"]
