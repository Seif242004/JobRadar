"""Nightly retrain on a cron schedule (UTC)."""

from __future__ import annotations

import logging
from collections.abc import Callable
from datetime import UTC
from typing import Any

log = logging.getLogger(__name__)


class RetrainScheduler:
    def __init__(self, cron: str, job: Callable[[], Any]) -> None:
        from apscheduler.schedulers.background import BackgroundScheduler
        from apscheduler.triggers.cron import CronTrigger

        self._scheduler = BackgroundScheduler(timezone=UTC)
        # coalesce + max_instances=1: a missed or slow night never stacks up duplicate retrains.
        self._scheduler.add_job(
            job,
            CronTrigger.from_crontab(cron, timezone=UTC),
            id="nightly-retrain",
            coalesce=True,
            max_instances=1,
            misfire_grace_time=3600,
        )
        self._cron = cron

    def start(self) -> None:
        self._scheduler.start()
        log.info("nightly retrain scheduled with cron '%s' (UTC)", self._cron)

    def stop(self) -> None:
        self._scheduler.shutdown(wait=False)
