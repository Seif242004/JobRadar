"""HTTP endpoints. Business endpoints need an ``internal``-scope token; probes and metrics do not."""

from __future__ import annotations

import time
from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Depends, HTTPException, Query, Request, Response, status
from fastapi.concurrency import run_in_threadpool
from prometheus_client import CONTENT_TYPE_LATEST, generate_latest

from jobradar_ranker.api.auth import Principal, require_internal
from jobradar_ranker.api.schemas import (
    RunList,
    RunView,
    ScoredPosting,
    ScoreRequest,
    ScoreResponse,
    TrainRequest,
    TrainResponse,
)
from jobradar_ranker.application.ports import RunScope
from jobradar_ranker.infra.db import ping
from jobradar_ranker.observability import SCORE_LATENCY, SCORE_REQUESTS, SCORED_ITEMS
from jobradar_ranker.wiring import Container

Authenticated = Annotated[Principal, Depends(require_internal)]

secured = APIRouter()
probes = APIRouter()


def _container(request: Request) -> Container:
    container: Container = request.app.state.container
    return container


@secured.post("/score", response_model=ScoreResponse, response_model_by_alias=True)
async def score(body: ScoreRequest, request: Request, _: Authenticated) -> ScoreResponse:
    started = time.perf_counter()
    service = _container(request).scoring
    # Model inference and a possible artifact load are blocking; keep them off the event loop.
    result = await run_in_threadpool(
        service.score, body.user_id, [i.features.to_domain() for i in body.items]
    )
    SCORE_LATENCY.observe(time.perf_counter() - started)
    SCORE_REQUESTS.labels(result.model_kind).inc()
    SCORED_ITEMS.labels(result.model_kind).inc(len(body.items))
    return ScoreResponse(
        model=result.model,
        scores=[
            ScoredPosting(posting_id=i.posting_id, score=s)
            for i, s in zip(body.items, result.scores, strict=True)
        ],
    )


@secured.post(
    "/train", response_model=TrainResponse, response_model_by_alias=True, status_code=status.HTTP_202_ACCEPTED
)
async def train(request: Request, _: Authenticated, body: TrainRequest | None = None) -> TrainResponse:
    user_id = body.user_id if body else None
    run, _future = await run_in_threadpool(_container(request).training.submit, user_id)
    return TrainResponse(run_id=run.id, scope=run.scope.value, status=run.status.value)


@secured.get("/runs", response_model=RunList, response_model_by_alias=True)
async def runs(
    request: Request,
    _: Authenticated,
    limit: Annotated[int, Query(ge=1, le=200)] = 50,
    scope: RunScope | None = None,
    user_id: Annotated[UUID | None, Query(alias="userId")] = None,
) -> RunList:
    found = await run_in_threadpool(_container(request).runs.list_recent, limit, scope, user_id)
    return RunList(items=[RunView.of(r) for r in found])


@secured.get("/runs/{run_id}", response_model=RunView, response_model_by_alias=True)
async def run_detail(run_id: UUID, request: Request, _: Authenticated) -> RunView:
    found = await run_in_threadpool(_container(request).runs.get, run_id)
    if found is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, f"training run {run_id} not found")
    return RunView.of(found)


@probes.get("/healthz")
async def healthz() -> dict[str, str]:
    """Liveness: the process is up. Deliberately checks nothing external."""
    return {"status": "UP"}


@probes.get("/readyz")
async def readyz(request: Request, response: Response) -> dict[str, str]:
    """Readiness: can serve traffic, i.e. the database answers."""
    if await run_in_threadpool(ping, _container(request).engine):
        return {"status": "UP"}
    response.status_code = status.HTTP_503_SERVICE_UNAVAILABLE
    return {"status": "DOWN"}


@probes.get("/metrics")
async def metrics() -> Response:
    return Response(generate_latest(), media_type=CONTENT_TYPE_LATEST)
