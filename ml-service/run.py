"""Starts the ML service for local development: python run.py (binds to 127.0.0.1:8090 only)."""

import os

import uvicorn

from app.main import create_app

if __name__ == "__main__":
    host = os.environ.get("NOVA_ML_HOST", "127.0.0.1")
    port = int(os.environ.get("NOVA_ML_PORT", "8090"))
    uvicorn.run(create_app(), host=host, port=port, log_level="info", server_header=False,
                limit_concurrency=32, timeout_keep_alive=5)
