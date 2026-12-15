#!/usr/bin/env python3
"""Synthetic sales generator for the ventas-raw topic.

Runs on a Kafka broker EC2 (or locally) and, every few seconds, publishes one sale event
to ventas-raw, rotating through three kinds:

  valid    eventTime = now            -> validated, processed and aggregated by store/window
  late     eventTime in the past      -> still valid; alternates between
             * within grace  (now - 10 s):  aggregated normally
             * beyond grace  (now - 120 s): PROCESSED, but reported in ventas-raw-dlq as
               LATE_EVENT_BEYOND_GRACE instead of being aggregated
  invalid  broken on purpose          -> ventas-raw-dlq + ventas-rechazadas (stage VALIDATION)

Only the Python standard library is used. Messages are written through the
kafka-console-producer that ships in the broker container, so nothing has to be installed
on the host. The sale id is the record key, as the CRUD outbox does.

Note: these sales do not exist in PostgreSQL, so the CRUD service ignores their results
(it logs "unknown saleId") and they never show up in the processed sales panel. They exercise
the Kafka pipeline only: validation, DLQ, deduplication, aggregation, late events and lag.

Usage (on the broker EC2, docker usually needs sudo):
  sudo python3 generate-sales.py                 # every 3 s, forever, valid -> late -> invalid
  sudo python3 generate-sales.py --mode random   # random kind each tick (60/20/20)
  sudo python3 generate-sales.py --count 30      # stop after 30 events
  python3 generate-sales.py --dry-run            # print the events, do not publish
"""

from __future__ import annotations

import argparse
import itertools
import json
import random
import signal
import subprocess
import sys
import time
import uuid
from datetime import datetime, timedelta, timezone

# Same catalog as backend/Venta CatalogDataSeeder.
STORES = ["store-scl-01", "store-vap-01", "store-ccp-01"]
PRODUCTS = [
    ("p-001", "Teclado mecánico", 45990),
    ("p-002", "Mouse ergonómico", 19990),
    ("p-003", "Monitor 27\" QHD", 189990),
    ("p-004", "Audífonos USB", 29990),
    ("p-005", "Cámara web HD", 34990),
]

# Defaults of the processors (application.properties). Late offsets are chosen around them.
WINDOW_SIZE_S = 60  # APP_PROCESSOR_WINDOW_SIZE=PT1M
WINDOW_GRACE_S = 15  # APP_PROCESSOR_WINDOW_GRACE=PT15S
MAX_FUTURE_SKEW_S = 5 * 60  # APP_VALIDATOR_MAX_FUTURE_SKEW=PT5M

LATE_WITHIN_GRACE_S = 10
LATE_BEYOND_GRACE_S = WINDOW_SIZE_S + WINDOW_GRACE_S + 45  # 120 s

INVALID_CASES = [
    "missing-storeId",
    "zero-quantity",
    "negative-price",
    "empty-items",
    "future-eventTime",
    "malformed-json",
]


def iso(ts: datetime) -> str:
    return ts.astimezone(timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z")


def random_items() -> list[dict]:
    picked = random.sample(PRODUCTS, k=random.randint(1, 3))
    return [
        {"productId": pid, "productName": name, "quantity": random.randint(1, 3), "unitPrice": price}
        for pid, name, price in picked
    ]


def base_event(event_time: datetime) -> dict:
    sale_id = f"gen-{uuid.uuid4()}"
    return {
        "eventId": str(uuid.uuid4()),
        "saleId": sale_id,
        "correlationId": sale_id,
        "storeId": random.choice(STORES),
        "eventTime": iso(event_time),
        "items": random_items(),
    }


class EventFactory:
    """Builds the next event of each kind; late and invalid variants rotate."""

    def __init__(self) -> None:
        self._late = itertools.cycle([("late-within-grace", LATE_WITHIN_GRACE_S),
                                      ("late-beyond-grace", LATE_BEYOND_GRACE_S)])
        self._invalid = itertools.cycle(INVALID_CASES)

    def valid(self) -> tuple[str, str, str]:
        event = base_event(datetime.now(timezone.utc))
        return event["saleId"], json.dumps(event), "valid"

    def late(self) -> tuple[str, str, str]:
        label, offset = next(self._late)
        event = base_event(datetime.now(timezone.utc) - timedelta(seconds=offset))
        return event["saleId"], json.dumps(event), f"{label} (-{offset}s)"

    def invalid(self) -> tuple[str, str, str]:
        case = next(self._invalid)
        event = base_event(datetime.now(timezone.utc))
        key = event["saleId"]
        if case == "missing-storeId":
            del event["storeId"]
        elif case == "zero-quantity":
            event["items"][0]["quantity"] = 0
        elif case == "negative-price":
            event["items"][0]["unitPrice"] = -1000
        elif case == "empty-items":
            event["items"] = []
        elif case == "future-eventTime":
            future = datetime.now(timezone.utc) + timedelta(seconds=MAX_FUTURE_SKEW_S + 3600)
            event["eventTime"] = iso(future)
        elif case == "malformed-json":
            # The saleId still travels as the key, so the rejection stays correlatable.
            return key, '{"saleId": "' + key + '", "items": [', f"invalid:{case}"
        return key, json.dumps(event), f"invalid:{case}"


class ConsoleProducer:
    """Keeps one kafka-console-producer open inside the broker container (no JVM start per event)."""

    def __init__(self, container: str, bootstrap: str, topic: str) -> None:
        self.cmd = [
            "docker", "exec", "-i",
            # The broker sets KAFKA_OPTS with the JMX agent on 9404; the CLI must not start a second one.
            "-e", "KAFKA_OPTS=",
            container,
            "kafka-console-producer",
            "--bootstrap-server", bootstrap,
            "--topic", topic,
            "--property", "parse.key=true",
            "--property", "key.separator=|",
            "--producer-property", "acks=all",
        ]
        self.proc: subprocess.Popen | None = None

    def _start(self) -> None:
        self.proc = subprocess.Popen(self.cmd, stdin=subprocess.PIPE, text=True, encoding="utf-8")

    def send(self, key: str, value: str) -> None:
        if self.proc is None or self.proc.poll() is not None:
            if self.proc is not None:
                log(f"producer exited with code {self.proc.returncode}; restarting")
            self._start()
        assert self.proc is not None and self.proc.stdin is not None
        self.proc.stdin.write(f"{key}|{value}\n")
        self.proc.stdin.flush()

    def close(self) -> None:
        if self.proc is None:
            return
        try:
            if self.proc.stdin:
                self.proc.stdin.close()
            self.proc.wait(timeout=15)
        except (subprocess.TimeoutExpired, BrokenPipeError):
            self.proc.kill()


def detect_container() -> str:
    """Picks the broker container on this host: et-kafka-broker-<id> on EC2, et-kafka locally."""
    try:
        names = subprocess.run(
            ["docker", "ps", "--format", "{{.Names}}"], capture_output=True, text=True, check=True
        ).stdout.split()
    except (OSError, subprocess.CalledProcessError) as exc:
        sys.exit(f"Could not list docker containers ({exc}). Try with sudo or pass --container.")
    for prefix in ("et-kafka-broker-", "et-kafka"):
        match = sorted(n for n in names if n.startswith(prefix) and not n.startswith("et-kafka-ui")
                       and not n.startswith("et-kafka-init"))
        if match:
            return match[0]
    sys.exit("No Kafka broker container found (et-kafka-broker-* or et-kafka). Pass --container.")


def log(message: str) -> None:
    print(f"[{datetime.now().strftime('%H:%M:%S')}] {message}", flush=True)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Publish valid, late and invalid sales to ventas-raw.")
    parser.add_argument("--interval", type=float, default=3.0, help="seconds between events (default 3)")
    parser.add_argument("--count", type=int, default=0, help="events to send; 0 = until stopped (default)")
    parser.add_argument("--mode", choices=["cycle", "random"], default="cycle",
                        help="cycle: valid -> late -> invalid; random: 60/20/20 (default cycle)")
    parser.add_argument("--topic", default="ventas-raw")
    parser.add_argument("--bootstrap", default="localhost:9092",
                        help="bootstrap server as seen from inside the container (default localhost:9092)")
    parser.add_argument("--container", help="broker container name (default: auto-detect)")
    parser.add_argument("--dry-run", action="store_true", help="print the events without publishing")
    parser.add_argument("--seed", type=int, help="random seed, for repeatable runs")
    return parser.parse_args()


def main() -> None:
    args = parse_args()
    if args.seed is not None:
        random.seed(args.seed)

    factory = EventFactory()
    kinds = itertools.cycle([factory.valid, factory.late, factory.invalid])

    def next_event() -> tuple[str, str, str]:
        if args.mode == "random":
            return random.choices([factory.valid, factory.late, factory.invalid], weights=[60, 20, 20])[0]()
        return next(kinds)()

    producer = None
    if not args.dry_run:
        container = args.container or detect_container()
        producer = ConsoleProducer(container, args.bootstrap, args.topic)
        log(f"publishing to {args.topic} through {container} ({args.bootstrap}) every {args.interval}s")
    else:
        log("dry run: events are printed, not published")

    stats = {"valid": 0, "late": 0, "invalid": 0}
    stop = False

    def handle_stop(*_: object) -> None:
        nonlocal stop
        stop = True

    signal.signal(signal.SIGINT, handle_stop)
    signal.signal(signal.SIGTERM, handle_stop)

    sent = 0
    try:
        while not stop and (args.count == 0 or sent < args.count):
            key, value, label = next_event()
            kind = label.split(":")[0].split("-")[0].split(" ")[0]
            if producer is not None:
                producer.send(key, value)
            stats[kind] = stats.get(kind, 0) + 1
            sent += 1
            log(f"{label:<28} saleId={key}" + (f"\n    {value}" if args.dry_run else ""))
            deadline = time.monotonic() + args.interval
            while not stop and time.monotonic() < deadline and (args.count == 0 or sent < args.count):
                time.sleep(0.2)
    finally:
        if producer is not None:
            producer.close()
        log(f"stopped after {sent} events: {stats}")


if __name__ == "__main__":
    main()
