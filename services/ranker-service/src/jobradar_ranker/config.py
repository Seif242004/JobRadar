"""Runtime configuration, read from environment variables (12-factor).

Secrets (client secret, database password inside DATABASE_URL, S3 keys) have no defaults: they
must come from the environment. Everything else defaults to a laptop-friendly value.
"""

from __future__ import annotations

from functools import lru_cache
from pathlib import Path

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="", case_sensitive=False, extra="ignore")

    # --- HTTP -----------------------------------------------------------------------------
    port: int = Field(default=8090, alias="PORT")

    # --- Storage ----------------------------------------------------------------------------
    database_url: str = Field(
        default="postgresql+psycopg://ranker@localhost:5432/ranker", alias="DATABASE_URL"
    )
    model_dir: Path = Field(default=Path("./models"), alias="MODEL_DIR")
    s3_endpoint: str | None = Field(default=None, alias="S3_ENDPOINT")
    s3_bucket: str | None = Field(default=None, alias="S3_BUCKET")
    s3_prefix: str = Field(default="ranker/", alias="S3_PREFIX")

    # --- Security ---------------------------------------------------------------------------
    jwks_uri: str = Field(default="http://localhost:8081/.well-known/jwks.json", alias="JWKS_URI")
    jwt_issuer: str | None = Field(default="https://jobradar.dev", alias="JWT_ISSUER")
    auth_disabled: bool = Field(default=False, alias="RANKER_AUTH_DISABLED")
    required_scope: str = "internal"

    # --- Service-to-service (client credentials) ---------------------------------------------
    service_token_uri: str = Field(default="http://localhost:8081/oauth2/token", alias="SERVICE_TOKEN_URI")
    service_client_id: str = Field(default="ranker-service", alias="SERVICE_CLIENT_ID")
    service_client_secret: str | None = Field(default=None, alias="SERVICE_CLIENT_SECRET")
    matching_base_url: str = Field(default="http://localhost:8084", alias="MATCHING_BASE_URL")

    # --- Kafka ------------------------------------------------------------------------------
    consumer_enabled: bool = Field(default=True, alias="RANKER_CONSUMER_ENABLED")
    kafka_bootstrap_servers: str = Field(default="localhost:9092", alias="KAFKA_BOOTSTRAP_SERVERS")
    feedback_topic: str = Field(default="jobradar.feedback.v1", alias="FEEDBACK_TOPIC")
    consumer_group: str = Field(default="ranker-service", alias="KAFKA_CONSUMER_GROUP")

    # --- Training ---------------------------------------------------------------------------
    retrain_enabled: bool = Field(default=True, alias="RANKER_RETRAIN_ENABLED")
    # Standard five-field cron, evaluated in UTC. 02:00 is after the nightly digest has gone out.
    retrain_cron: str = Field(default="0 2 * * *", alias="RANKER_RETRAIN_CRON")
    min_user_events: int = Field(default=30, alias="RANKER_MIN_USER_EVENTS")
    min_global_pairs: int = Field(default=20, alias="RANKER_MIN_GLOBAL_PAIRS")
    seed: int = Field(default=42, alias="RANKER_SEED")


@lru_cache
def get_settings() -> Settings:
    return Settings()
