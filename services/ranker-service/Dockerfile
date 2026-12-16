# syntax=docker/dockerfile:1.7
# JobRadar ranker-service: FastAPI + PyTorch (CPU-only), port 8090.

ARG PYTHON_VERSION=3.12

# ---- build: resolve dependencies into a self-contained virtualenv ------------------------------
FROM python:${PYTHON_VERSION}-slim AS build

ENV PIP_NO_CACHE_DIR=1 PIP_DISABLE_PIP_VERSION_CHECK=1
RUN python -m venv /opt/venv
ENV PATH="/opt/venv/bin:$PATH"

# The CPU-only wheel is ~200 MB instead of several GB of CUDA libraries the VM cannot use.
# Installed first and on its own so this heavy layer is cached across code changes.
RUN pip install "torch>=2.5,<3" --index-url https://download.pytorch.org/whl/cpu

WORKDIR /src
COPY pyproject.toml README.md ./
COPY src ./src
RUN pip install .

# ---- runtime: slim image, no compilers, non-root ----------------------------------------------
FROM python:${PYTHON_VERSION}-slim AS runtime

ENV PATH="/opt/venv/bin:$PATH" \
    PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PORT=8090 \
    MODEL_DIR=/var/lib/ranker/models

RUN groupadd --system --gid 10001 ranker \
    && useradd --system --uid 10001 --gid ranker --home-dir /var/lib/ranker --shell /usr/sbin/nologin ranker \
    && mkdir -p /var/lib/ranker/models \
    && chown -R ranker:ranker /var/lib/ranker

COPY --from=build /opt/venv /opt/venv

USER 10001:10001
WORKDIR /var/lib/ranker
EXPOSE 8090
VOLUME ["/var/lib/ranker/models"]

HEALTHCHECK --interval=30s --timeout=3s --start-period=20s --retries=3 \
    CMD ["python", "-c", "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8090/healthz', timeout=2).status == 200 else 1)"]

ENTRYPOINT ["jobradar-ranker"]
