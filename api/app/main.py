# Sumber: Modul Praktikum P1, P2, P3, dan P4a
import hashlib
import json
import random
import time
from .observability import setup as setup_observability
from datetime import datetime, timezone

from fastapi import Depends, FastAPI, Request, Response
from fastapi.middleware.gzip import GZipMiddleware

from app.auth import current_user, router as auth_router
from app.measurements import router as measurements_router
from app.stations import STATIONS
from app.sync import router as sync_router, pool

app = FastAPI(title="MusiWatch API - Praktik 4a")
app.add_middleware(GZipMiddleware, minimum_size=1000)


@app.get("/v1/stations")
def list_stations(
    request: Request,
    response: Response,
    limit: int = 50,
    offset: int = 0,
    user: dict = Depends(current_user),
):
    limit = max(1, min(limit, 500))
    offset = max(0, offset)
    page = STATIONS[offset: offset + limit]

    etag = '"' + hashlib.sha256(
        json.dumps(page, sort_keys=True).encode()
    ).hexdigest()[:16] + '"'

    if request.headers.get("if-none-match") == etag:
        return Response(status_code=304, headers={"ETag": etag})

    response.headers["ETag"] = etag
    response.headers["Cache-Control"] = "private, max-age=60"

    return {
        "items": page,
        "next_offset": offset + limit if offset + limit < len(STATIONS) else None,
    }


@app.get("/v1/flaky")
def flaky(user: dict = Depends(current_user)):
    """Simulasi server tidak stabil: 30% 503, sisanya lambat acak."""
    if random.random() < 0.3:
        return Response(status_code=503)

    time.sleep(random.uniform(0.05, 0.4))
    return {"ok": True, "ts": datetime.now(timezone.utc).isoformat()}


# Pemeriksaan kesehatan tetap publik (dipakai probe dan healthcheck)
@app.get("/health/live")
def live():
    return {"status": "alive"}


@app.get("/health/ready")
def ready(response: Response):
    try:
        with pool.connection(timeout=2) as conn:
            conn.execute("SELECT 1")
        return {"status": "ready"}
    except Exception:
        response.status_code = 503
        return {"status": "not-ready"}


app.include_router(auth_router)
app.include_router(sync_router)
app.include_router(measurements_router)

setup_observability(app)