import os
from datetime import datetime
from uuid import UUID

from fastapi import APIRouter, Depends
from pydantic import BaseModel, Field
from psycopg.rows import dict_row
from psycopg_pool import ConnectionPool

from app.auth import current_user
from app.stations import STATIONS_BY_ID, station_ids_in_region

pool = ConnectionPool(
    os.environ["DATABASE_URL"],
    min_size=1,
    max_size=10,
    open=True,
)

router = APIRouter(prefix="/v1/sync")


class Change(BaseModel):
    id: UUID
    base_version: int | None = None
    station_id: str
    officer_id: str | None = None  # diabaikan; diisi dari klaim sub token
    ph: float | None = Field(None, ge=0, le=14)
    turbidity_ntu: float | None = Field(None, ge=0)
    temp_c: float | None = None
    note: str | None = None
    measured_at: datetime
    deleted: bool = False


class PushBatch(BaseModel):
    changes: list[Change] = Field(max_length=500)


def _boleh(user: dict, station_id: str | None) -> bool:
    if user["role"] == "admin":
        return True
    station = STATIONS_BY_ID.get(station_id or "")
    return station is not None and station["region"] == user["region"]


@router.post("/push")
def push(batch: PushBatch, user: dict = Depends(current_user)):
    results = []

    with pool.connection() as conn:
        conn.execute("SELECT pg_advisory_xact_lock(42)")

        for c in batch.changes:
            if c.station_id not in STATIONS_BY_ID:
                results.append({"id": str(c.id), "status": "invalid_station"})
                continue
            if not _boleh(user, c.station_id):
                results.append({"id": str(c.id), "status": "forbidden"})
                continue

            row = conn.execute(
                "SELECT version, station_id FROM measurements WHERE id = %s FOR UPDATE",
                (c.id,),
            ).fetchone()

            # TAMBAHAN: baris yang sudah ada juga harus milik wilayah pengguna
            if row is not None and not _boleh(user, row[1]):
                results.append({"id": str(c.id), "status": "forbidden"})
                continue

            if row is None:
                conn.execute(
                    """
                    INSERT INTO measurements (
                        id, station_id, officer_id, ph, turbidity_ntu,
                        temp_c, note, measured_at, deleted, change_seq
                    )
                    VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s, nextval('change_seq_gen'))
                    """,
                    (c.id, c.station_id, user["sub"], c.ph, c.turbidity_ntu,
                     c.temp_c, c.note, c.measured_at, c.deleted),
                )
                results.append({"id": str(c.id), "status": "created", "version": 1})

            elif c.base_version is None:
                results.append({"id": str(c.id), "status": "duplicate", "version": row[0]})

            elif c.base_version == row[0]:
                conn.execute(
                    """
                    UPDATE measurements
                    SET ph=%s, turbidity_ntu=%s, temp_c=%s, note=%s,
                        deleted=%s, version=version+1,
                        change_seq=nextval('change_seq_gen')
                    WHERE id=%s
                    """,
                    (c.ph, c.turbidity_ntu, c.temp_c, c.note, c.deleted, c.id),
                )
                results.append({"id": str(c.id), "status": "updated", "version": row[0] + 1})

            else:
                results.append({"id": str(c.id), "status": "conflict", "server_version": row[0]})

    return {"results": results}


@router.get("/pull")
def pull(since: int = 0, limit: int = 200, user: dict = Depends(current_user)):
    limit = max(1, min(limit, 500))

    with pool.connection() as conn:
        cur = conn.cursor(row_factory=dict_row)
        if user["role"] == "admin":
            rows = cur.execute(
                "SELECT * FROM measurements WHERE change_seq > %s ORDER BY change_seq LIMIT %s",
                (since, limit),
            ).fetchall()
        else:
            rows = cur.execute(
                """SELECT * FROM measurements
                   WHERE change_seq > %s AND station_id = ANY(%s)
                   ORDER BY change_seq LIMIT %s""",
                (since, station_ids_in_region(user["region"]), limit),
            ).fetchall()

    next_cursor = rows[-1]["change_seq"] if rows else since

    return {
        "changes": rows,
        "next_cursor": next_cursor,
        "has_more": len(rows) == limit,
    }
