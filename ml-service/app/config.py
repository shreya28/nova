"""Settings for the ML service. The only secret is the shared service token, read from the environment."""

import os
from pathlib import Path

MIN_TOKEN_LENGTH = 32
MAX_BODY_BYTES = 5 * 1024 * 1024


def _load_repo_dotenv() -> None:
    """Reads NOVA_ML_* keys from the repository's git-ignored .env, so local runs need no extra setup.

    Only NOVA_ML_* keys are loaded: this process has no use for the cloud AI keys that file may also hold.
    Real environment variables always win.
    """
    env_file = Path(__file__).resolve().parents[2] / ".env"
    if not env_file.is_file():
        return
    for raw in env_file.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        key = key.strip()
        if key.startswith("NOVA_ML_"):
            os.environ.setdefault(key, value.strip().strip('"').strip("'"))


def service_token() -> str:
    _load_repo_dotenv()
    token = os.environ.get("NOVA_ML_TOKEN", "")
    if len(token) < MIN_TOKEN_LENGTH:
        raise RuntimeError(
            f"NOVA_ML_TOKEN must be set to a random value of at least {MIN_TOKEN_LENGTH} characters "
            "(the backend sends the same value). See ml-service/README.md."
        )
    return token
