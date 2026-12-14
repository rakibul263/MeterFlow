#!/usr/bin/env python3
"""MeterFlow demo-data seeder.

Creates a complete, reproducible demo tenant through MeterFlow's public REST API:
an owner account, an organization, five billable metrics, two pricing plans,
four subscriptions, historical + current usage, budgets, prepaid credits, a tax
rule, a webhook endpoint, a Spring Batch billing run, finalized/paid invoices,
a draft invoice, and a historical pricing simulation.

Why an API script instead of raw SQL inserts?
MeterFlow enforces financial invariants with application services, immutable
plan versions, Spring Batch invoicing, append-only ledgers, outbox events and
database triggers. Seeding through the API exercises the real product flows and
never leaves the database in a state the application could not have produced.

Usage:
    python3 scripts/demo-data/seed_demo_data.py
    python3 scripts/demo-data/seed_demo_data.py --base-url http://localhost:8080

Environment overrides:
    METERFLOW_BASE_URL, DEMO_EMAIL, DEMO_PASSWORD, DEMO_FIRST_NAME,
    DEMO_LAST_NAME, DEMO_ORGANIZATION, DEMO_ORGANIZATION_SLUG

Requirements: Python 3.9+ (standard library only) and a reachable MeterFlow app.
The script is idempotent: running it again will not duplicate the demo tenant.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import time
import urllib.error
import urllib.request
import uuid
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from typing import Any, Dict, Iterable, List, Optional, Tuple

DEFAULT_BASE_URL = "http://localhost:8080"
DEFAULT_EMAIL = "demo@meterflow.dev"
DEFAULT_PASSWORD = "MeterFlow#2026!"
DEFAULT_FIRST_NAME = "Demo"
DEFAULT_LAST_NAME = "Owner"
DEFAULT_ORGANIZATION = "MeterFlow Demo Labs"
DEFAULT_ORGANIZATION_SLUG = "meterflow-demo-labs"

# Stable customer identifiers. MeterFlow deliberately has no separate customer
# profile table: customers are UUIDs referenced by usage, subscriptions,
# invoices, credits and budgets. Stable UUIDs make the demo links repeatable.
CUSTOMER_ACME = "019446b0-0000-7000-8000-000000000101"
CUSTOMER_NOVA = "019446b0-0000-7000-8000-000000000102"
CUSTOMER_ORBIT = "019446b0-0000-7000-8000-000000000103"
CUSTOMER_ZEN = "019446b0-0000-7000-8000-000000000104"


# ---------------------------------------------------------------------------
# HTTP client
# ---------------------------------------------------------------------------

class ApiError(RuntimeError):
    def __init__(self, method: str, path: str, status: int, payload: Any):
        self.method = method
        self.path = path
        self.status = status
        self.payload = payload
        detail = payload.get("detail") if isinstance(payload, dict) else payload
        super().__init__(f"{method} {path} -> HTTP {status}: {detail}")


class MeterFlowClient:
    def __init__(self, base_url: str, timeout: float = 60.0):
        self.base_url = base_url.rstrip("/")
        self.timeout = timeout
        self.token: Optional[str] = None
        self.organization_id: Optional[str] = None

    def _request(
        self,
        method: str,
        path: str,
        body: Optional[Dict[str, Any]] = None,
        *,
        token: Optional[str] = None,
        organization_id: Optional[str] = None,
        idempotency_key: Optional[str] = None,
        timeout: Optional[float] = None,
    ) -> Tuple[int, Any]:
        url = self.base_url + path
        data = None
        headers = {"Accept": "application/json"}
        if body is not None:
            data = json.dumps(body).encode("utf-8")
            headers["Content-Type"] = "application/json"
        effective_token = token if token is not None else self.token
        if effective_token:
            headers["Authorization"] = f"Bearer {effective_token}"
        effective_org = organization_id if organization_id is not None else self.organization_id
        if effective_org:
            headers["X-Organization-Id"] = effective_org
        if idempotency_key:
            headers["Idempotency-Key"] = idempotency_key

        request = urllib.request.Request(url, data=data, headers=headers, method=method)
        try:
            with urllib.request.urlopen(request, timeout=timeout or self.timeout) as response:
                raw = response.read()
                payload = json.loads(raw) if raw else None
                return response.status, payload
        except urllib.error.HTTPError as exc:
            raw = exc.read()
            try:
                payload = json.loads(raw) if raw else None
            except json.JSONDecodeError:
                payload = raw.decode("utf-8", errors="replace")
            raise ApiError(method, path, exc.code, payload) from exc
        except urllib.error.URLError as exc:
            raise ApiError(method, path, 0, {"detail": str(exc.reason)}) from exc
        except (TimeoutError, OSError) as exc:
            raise ApiError(method, path, 0, {"detail": f"{type(exc).__name__}: {exc}"}) from exc

    def get(self, path: str, **kwargs: Any) -> Any:
        return self._request("GET", path, **kwargs)[1]

    def post(self, path: str, body: Optional[Dict[str, Any]] = None, **kwargs: Any) -> Any:
        return self._request("POST", path, body, **kwargs)[1]

    def put(self, path: str, body: Optional[Dict[str, Any]] = None, **kwargs: Any) -> Any:
        return self._request("PUT", path, body, **kwargs)[1]

    def patch(self, path: str, body: Optional[Dict[str, Any]] = None, **kwargs: Any) -> Any:
        return self._request("PATCH", path, body, **kwargs)[1]

    # -- convenience -------------------------------------------------------

    def wait_until_ready(self, timeout_seconds: int = 240) -> None:
        deadline = time.time() + timeout_seconds
        last_error = "not attempted"
        while time.time() < deadline:
            try:
                payload = self.get("/actuator/health/readiness", timeout=5)
                if isinstance(payload, dict) and payload.get("status") == "UP":
                    log("MeterFlow readiness: UP")
                    return
                last_error = str(payload)
            except ApiError as exc:
                last_error = str(exc)
            time.sleep(3)
        raise SystemExit(f"MeterFlow did not become ready in {timeout_seconds}s: {last_error}")

    def login(self, email: str, password: str) -> Dict[str, Any]:
        return self.post("/api/v1/auth/login", {"email": email, "password": password})

    def register(
        self,
        email: str,
        password: str,
        first_name: str,
        last_name: str,
        organization_name: str,
        organization_slug: str,
    ) -> Dict[str, Any]:
        return self.post(
            "/api/v1/auth/register",
            {
                "firstName": first_name,
                "lastName": last_name,
                "email": email,
                "password": password,
                "organizationName": organization_name,
                "organizationSlug": organization_slug,
            },
        )


# ---------------------------------------------------------------------------
# Small helpers
# ---------------------------------------------------------------------------

def log(message: str) -> None:
    print(f"[seed] {message}", flush=True)


def fail(message: str) -> None:
    print(f"[seed][error] {message}", file=sys.stderr, flush=True)
    raise SystemExit(1)


def iso(value: datetime) -> str:
    return value.astimezone(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def parse_iso(value: str) -> datetime:
    return datetime.fromisoformat(value.replace("Z", "+00:00"))


def add_one_month(value: datetime) -> datetime:
    """Shift a UTC timestamp by one calendar month, clamping the day like the billing anchor."""
    year = value.year + (1 if value.month == 12 else 0)
    month = 1 if value.month == 12 else value.month + 1
    following_year = year + (1 if month == 12 else 0)
    following_month = 1 if month == 12 else month + 1
    days_in_month = (
        datetime(following_year, following_month, 1, tzinfo=timezone.utc)
        - datetime(year, month, 1, tzinfo=timezone.utc)
    ).days
    return value.replace(year=year, month=month, day=min(value.day, days_in_month))


def paged_content(client: MeterFlowClient, path: str) -> List[Dict[str, Any]]:
    separator = "&" if "?" in path else "?"
    payload = client.get(f"{path}{separator}page=0&size=100")
    if isinstance(payload, dict) and "content" in payload:
        return payload["content"]
    if isinstance(payload, list):
        return payload
    return []


def find_by(rows: Iterable[Dict[str, Any]], key: str, value: Any) -> Optional[Dict[str, Any]]:
    for row in rows:
        if row.get(key) == value:
            return row
    return None


def assert_ok_status(status: int, label: str) -> None:
    if status >= 300:
        fail(f"{label}: unexpected HTTP {status}")


# ---------------------------------------------------------------------------
# Seed steps
# ---------------------------------------------------------------------------

@dataclass
class SeedContext:
    client: MeterFlowClient
    email: str
    password: str
    first_name: str
    last_name: str
    organization_name: str
    organization_slug: str
    user_id: str
    organization_id: str
    metrics: Dict[str, Dict[str, Any]]
    plans: Dict[str, Dict[str, Any]]
    plan_versions: Dict[str, Dict[str, Any]]
    subscriptions: Dict[str, Dict[str, Any]]


def authenticate(ctx: SeedContext) -> None:
    log(f"Authenticating {ctx.email}")
    try:
        response = ctx.client.login(ctx.email, ctx.password)
        log("Existing demo owner authenticated.")
    except ApiError as exc:
        if exc.status not in (401, 400):
            raise
        log("Demo owner not found; registering a new owner and organization.")
        response = ctx.client.register(
            ctx.email,
            ctx.password,
            ctx.first_name,
            ctx.last_name,
            ctx.organization_name,
            ctx.organization_slug,
        )
    ctx.client.token = response["tokens"]["accessToken"]
    ctx.user_id = response["user"]["id"]
    log(f"JWT acquired for user {ctx.user_id}")


def resolve_organization(ctx: SeedContext) -> None:
    organizations = paged_content(ctx.client, "/api/v1/organizations")
    organization = find_by(organizations, "slug", ctx.organization_slug)
    if organization is None and organizations:
        organization = organizations[0]
    if organization is None:
        log("Creating demo organization.")
        organization = ctx.client.post(
            "/api/v1/organizations",
            {
                "name": ctx.organization_name,
                "slug": ctx.organization_slug,
                "contactEmail": ctx.email,
                "countryCode": "BD",
                "timezone": "Asia/Dhaka",
            },
        )
    ctx.organization_id = organization["id"]
    ctx.client.organization_id = ctx.organization_id
    log(f"Organization: {organization['name']} ({ctx.organization_id})")


def ensure_tax_rule(ctx: SeedContext) -> None:
    rows = paged_content(ctx.client, "/api/v1/tax-rules")
    if find_by(rows, "code", "BD_VAT") is not None:
        log("Tax rule BD_VAT already exists.")
        return
    ctx.client.post(
        "/api/v1/tax-rules",
        {
            "code": "BD_VAT",
            "name": "Bangladesh VAT",
            "description": "15% VAT applied to every taxable invoice line (exclusive).",
            "taxType": "VAT",
            "ratePercent": 15.0,
            "calculationMode": "EXCLUSIVE",
            "appliesToCategory": "ALL",
            "priorityOrder": 1,
            "effectiveFrom": "2020-01-01T00:00:00Z",
            "active": True,
        },
    )
    log("Tax rule BD_VAT created (15% exclusive VAT).")


METRIC_SPECS = [
    {
        "code": "API_CALLS",
        "name": "API Calls",
        "description": "Inbound REST/gRPC requests billed per call.",
        "unit": "requests",
        "aggregationType": "SUM",
        "metadata": {"category": "api", "direction": "ingress"},
    },
    {
        "code": "AI_TOKENS",
        "name": "AI Tokens",
        "description": "Prompt + completion tokens consumed by AI features.",
        "unit": "tokens",
        "aggregationType": "SUM",
        "metadata": {"category": "ai"},
    },
    {
        "code": "STORAGE_GB",
        "name": "Storage",
        "description": "Peak provisioned object storage in gigabytes.",
        "unit": "GB",
        "aggregationType": "MAXIMUM",
        "metadata": {"category": "storage"},
    },
    {
        "code": "ACTIVE_SEATS",
        "name": "Active Seats",
        "description": "Latest reported number of active workspace seats.",
        "unit": "seats",
        "aggregationType": "LATEST_VALUE",
        "metadata": {"category": "seats"},
    },
    {
        "code": "BATCH_JOBS",
        "name": "Batch Jobs",
        "description": "Scheduled batch jobs executed for the customer.",
        "unit": "jobs",
        "aggregationType": "SUM",
        "metadata": {"category": "automation"},
    },
]


def ensure_metrics(ctx: SeedContext) -> None:
    existing = paged_content(ctx.client, "/api/v1/metrics")
    by_code = {row["code"]: row for row in existing}
    for spec in METRIC_SPECS:
        if spec["code"] in by_code:
            ctx.metrics[spec["code"]] = by_code[spec["code"]]
            log(f"Metric {spec['code']} already exists.")
            continue
        created = ctx.client.post("/api/v1/metrics", dict(spec))
        ctx.metrics[spec["code"]] = created
        log(f"Metric {spec['code']} created ({spec['aggregationType']}).")


def growth_components() -> List[Dict[str, Any]]:
    return [
        {
            "sortOrder": 1,
            "displayName": "Platform fee",
            "description": "Monthly workspace fee covering the control plane.",
            "chargeType": "FLAT_FEE",
            "proratable": True,
            "taxable": True,
            "configuration": {"flatAmount": 2500.00},
        },
        {
            "sortOrder": 2,
            "displayName": "API calls",
            "description": "Every 1,000 API calls billed linearly.",
            "chargeType": "PER_UNIT",
            "metricCode": "API_CALLS",
            "proratable": False,
            "taxable": True,
            "configuration": {"unitPrice": 0.40},
        },
        {
            "sortOrder": 3,
            "displayName": "AI tokens",
            "description": "Graduated token pricing with 100,000 free tokens per month.",
            "chargeType": "GRADUATED_TIER",
            "metricCode": "AI_TOKENS",
            "proratable": False,
            "taxable": True,
            "configuration": {},
            "tiers": [
                {"tierIndex": 1, "lowerBound": 0, "upperBound": 1000000, "unitPrice": 0.0050},
                {"tierIndex": 2, "lowerBound": 1000000, "upperBound": 5000000, "unitPrice": 0.0030},
                {"tierIndex": 3, "lowerBound": 5000000, "upperBound": None, "unitPrice": 0.0015},
            ],
            "freeAllowance": {
                "allowanceQuantity": 100000,
                "windowGranularity": "MONTHLY",
                "rolloverAllowed": False,
            },
        },
        {
            "sortOrder": 4,
            "displayName": "Object storage",
            "description": "Volume-tier pricing based on peak GB stored.",
            "chargeType": "VOLUME_TIER",
            "metricCode": "STORAGE_GB",
            "proratable": False,
            "taxable": True,
            "configuration": {},
            "tiers": [
                {"tierIndex": 1, "lowerBound": 0, "upperBound": 100, "unitPrice": 12.00},
                {"tierIndex": 2, "lowerBound": 100, "upperBound": 500, "unitPrice": 10.00},
                {"tierIndex": 3, "lowerBound": 500, "upperBound": None, "unitPrice": 8.00},
            ],
        },
        {
            "sortOrder": 5,
            "displayName": "Active seats",
            "description": "Per-seat pricing using the latest reported seat count.",
            "chargeType": "PER_SEAT",
            "metricCode": "ACTIVE_SEATS",
            "proratable": True,
            "taxable": True,
            "configuration": {"seatPrice": 300.00, "integerSeatsOnly": True},
        },
        {
            "sortOrder": 6,
            "displayName": "Batch jobs",
            "description": "Automation packs of 100 jobs, rounded up with CEILING policy.",
            "chargeType": "PACKAGE",
            "metricCode": "BATCH_JOBS",
            "proratable": False,
            "taxable": True,
            "configuration": {
                "packageSize": 100,
                "packagePrice": 250.00,
                "packageRoundingPolicy": "CEILING",
            },
        },
    ]


def starter_components() -> List[Dict[str, Any]]:
    return [
        {
            "sortOrder": 1,
            "displayName": "Starter platform fee",
            "chargeType": "FLAT_FEE",
            "proratable": True,
            "taxable": True,
            "configuration": {"flatAmount": 500.00},
        },
        {
            "sortOrder": 2,
            "displayName": "API calls",
            "chargeType": "PER_UNIT",
            "metricCode": "API_CALLS",
            "proratable": False,
            "taxable": True,
            "configuration": {"unitPrice": 0.90},
        },
        {
            "sortOrder": 3,
            "displayName": "AI tokens",
            "chargeType": "PER_UNIT",
            "metricCode": "AI_TOKENS",
            "proratable": False,
            "taxable": True,
            "configuration": {"unitPrice": 0.0060},
            "freeAllowance": {
                "allowanceQuantity": 50000,
                "windowGranularity": "MONTHLY",
                "rolloverAllowed": False,
            },
        },
    ]


def ensure_plan(
    ctx: SeedContext,
    *,
    code: str,
    name: str,
    description: str,
    currency: str,
    components: List[Dict[str, Any]],
    plan_minimum_amount: Optional[str] = None,
    effective_from: Optional[datetime] = None,
) -> Tuple[Dict[str, Any], Dict[str, Any]]:
    plans = paged_content(ctx.client, "/api/v1/pricing-plans")
    plan = find_by(plans, "code", code)
    if plan is None:
        plan = ctx.client.post(
            "/api/v1/pricing-plans",
            {"code": code, "name": name, "description": description, "currency": currency},
        )
        log(f"Pricing plan {code} created.")
    else:
        log(f"Pricing plan {code} already exists.")

    versions = paged_content(ctx.client, f"/api/v1/pricing-plans/{plan['id']}/versions")
    published = [v for v in versions if v.get("status") == "PUBLISHED"]
    if published:
        full_version = ctx.client.get(
            f"/api/v1/pricing-plans/{plan['id']}/versions/{published[0]['id']}"
        )
        log(f"Plan {code} already has published version v{published[0].get('versionNumber')}.")
        return plan, full_version

    payload: Dict[str, Any] = {
        "billingCycle": "MONTHLY",
        "effectiveFrom": iso(effective_from or (datetime.now(timezone.utc) - timedelta(days=45))),
        "components": components,
    }
    if plan_minimum_amount is not None:
        payload["planMinimumCommitment"] = {
            "minimumAmount": plan_minimum_amount,
            "currency": currency,
        }

    drafts = [v for v in versions if v.get("status") == "DRAFT"]
    if drafts:
        version = ctx.client.put(
            f"/api/v1/pricing-plans/{plan['id']}/versions/{drafts[-1]['id']}", payload
        )
        log(f"Updated existing DRAFT version for {code}.")
    else:
        version = ctx.client.post(f"/api/v1/pricing-plans/{plan['id']}/versions", payload)
        log(f"Created DRAFT version for {code}.")

    validation = ctx.client.post(
        f"/api/v1/pricing-plans/{plan['id']}/versions/{version['id']}/validate"
    )
    if validation and validation.get("valid") is False:
        fail(f"Plan {code} failed validation: {validation}")

    published_version = ctx.client.post(
        f"/api/v1/pricing-plans/{plan['id']}/versions/{version['id']}/publish",
        {"effectiveFrom": payload["effectiveFrom"]},
    )
    log(f"Published {code} version v{published_version.get('versionNumber')}.")
    return plan, published_version


def ensure_plans(ctx: SeedContext) -> None:
    growth_plan, growth_version = ensure_plan(
        ctx,
        code="GROWTH_BDT",
        name="Growth (BDT)",
        description="Usage-based growth plan covering API calls, AI tokens, storage, seats and batch jobs.",
        currency="BDT",
        components=growth_components(),
        plan_minimum_amount="5000.00",
    )
    starter_plan, starter_version = ensure_plan(
        ctx,
        code="STARTER_BDT",
        name="Starter (BDT)",
        description="Simple entry plan used by the pricing simulator as an alternative scenario.",
        currency="BDT",
        components=starter_components(),
    )
    ctx.plans["GROWTH_BDT"] = growth_plan
    ctx.plans["STARTER_BDT"] = starter_plan
    ctx.plan_versions["GROWTH_BDT"] = growth_version
    ctx.plan_versions["STARTER_BDT"] = starter_version


CUSTOMER_SPECS = [
    {
        "key": "acme",
        "customer_id": CUSTOMER_ACME,
        "label": "Acme Analytics",
        "plan": "GROWTH_BDT",
        "seat_count": 12,
        "started_days_ago": 40,
        "trial": False,
    },
    {
        "key": "nova",
        "customer_id": CUSTOMER_NOVA,
        "label": "Nova Retail",
        "plan": "GROWTH_BDT",
        "seat_count": 6,
        "started_days_ago": 40,
        "trial": False,
    },
    {
        "key": "orbit",
        "customer_id": CUSTOMER_ORBIT,
        "label": "Orbit Logistics",
        "plan": "STARTER_BDT",
        "seat_count": 3,
        "started_days_ago": 2,
        "trial": True,
    },
    {
        "key": "zen",
        "customer_id": CUSTOMER_ZEN,
        "label": "Zen Studio",
        "plan": "GROWTH_BDT",
        "seat_count": 4,
        "started_days_ago": 40,
        "trial": False,
    },
]


def ensure_subscriptions(ctx: SeedContext) -> None:
    for spec in CUSTOMER_SPECS:
        existing = paged_content(
            ctx.client, f"/api/v1/subscriptions?customerId={spec['customer_id']}"
        )
        active = [s for s in existing if s.get("status") not in ("CANCELLED", "EXPIRED")]
        if active:
            ctx.subscriptions[spec["key"]] = active[0]
            log(f"Subscription for {spec['label']} already exists ({active[0]['id']}).")
            continue

        start_at = datetime.now(timezone.utc) - timedelta(days=spec["started_days_ago"])
        body: Dict[str, Any] = {
            "customerId": spec["customer_id"],
            "pricingPlanVersionId": ctx.plan_versions[spec["plan"]]["id"],
            "seatCount": spec["seat_count"],
            "startAt": iso(start_at),
            "expectedCurrency": "BDT",
        }
        if spec["trial"]:
            body["startTrial"] = True
            body["trialConfig"] = {
                "trialDays": 14,
                "autoConvertToPaid": True,
                "usageIncludedDuringTrial": True,
            }
        created = ctx.client.post(
            "/api/v1/subscriptions",
            body,
            idempotency_key=f"demo-sub-{spec['key']}",
        )
        ctx.subscriptions[spec["key"]] = created
        log(
            f"Subscription created for {spec['label']} "
            f"(customer={spec['customer_id']}, status={created['status']})."
        )


def subscription_periods(ctx: SeedContext, subscription_id: str) -> List[Dict[str, Any]]:
    periods = ctx.client.get(f"/api/v1/subscriptions/{subscription_id}/periods")
    return sorted(periods, key=lambda p: p["periodIndex"])


def build_events(
    customer_id: str,
    customer_key: str,
    period: Dict[str, Any],
    *,
    current: bool,
    metric_quantities: Dict[str, List[int]],
    seat_count: int,
) -> List[Dict[str, Any]]:
    """Build deterministic usage events for one billing period."""
    period_start = parse_iso(period["periodStart"])
    period_end = parse_iso(period["periodEnd"])
    now = datetime.now(timezone.utc)

    if current:
        # Fixed offsets from the period start keep reruns idempotent (identical payload hash).
        candidates = [timedelta(hours=1), timedelta(hours=6), timedelta(hours=24)]
        elapsed = max(now - period_start, timedelta(minutes=30))
        offsets = [min(c, elapsed * 0.8) for c in candidates]
    else:
        span = period_end - period_start
        offsets = [span * 0.10, span * 0.42, span * 0.74]

    events: List[Dict[str, Any]] = []
    for metric_code, quantities in metric_quantities.items():
        for index, quantity in enumerate(quantities):
            offset = offsets[min(index, len(offsets) - 1)]
            timestamp = min(period_start + offset, (now - timedelta(minutes=5)) if current else period_end - timedelta(hours=1))
            if timestamp < period_start:
                timestamp = period_start + timedelta(minutes=5)
            events.append(
                {
                    "customerId": customer_id,
                    "metricCode": metric_code,
                    "quantity": quantity,
                    "timestamp": iso(timestamp),
                    "idempotencyKey": (
                        f"demo-{customer_key}-{metric_code.lower()}-"
                        f"p{period['periodIndex']}-{index + 1}"
                    ),
                    "properties": {
                        "region": "ap-south-1",
                        "environment": "demo",
                        "customerLabel": customer_key,
                    },
                }
            )

    # LATEST_VALUE seats: emit the latest seat count near the end of the window.
    if current:
        seat_ts = period_start + timedelta(hours=25)
        if seat_ts > now - timedelta(minutes=10):
            seat_ts = period_start + (now - period_start) * 0.5
    else:
        seat_ts = period_end - timedelta(hours=2)
    if seat_ts < period_start:
        seat_ts = period_start + timedelta(minutes=10)
    events.append(
        {
            "customerId": customer_id,
            "metricCode": "ACTIVE_SEATS",
            "quantity": seat_count,
            "timestamp": iso(seat_ts),
            "idempotencyKey": f"demo-{customer_key}-seats-p{period['periodIndex']}-latest",
            "properties": {"region": "ap-south-1", "environment": "demo", "customerLabel": customer_key},
        }
    )
    return events


HISTORICAL_QUANTITIES = {
    "acme": {
        "API_CALLS": [12000, 8000],
        "AI_TOKENS": [900000, 650000, 300000],
        "STORAGE_GB": [220, 245],
        "BATCH_JOBS": [340],
    },
    "nova": {
        "API_CALLS": [24000, 16000],
        "AI_TOKENS": [180000, 80000],
        "STORAGE_GB": [120],
        "BATCH_JOBS": [120],
    },
    "zen": {
        "API_CALLS": [9000, 6000],
        "AI_TOKENS": [140000, 60000],
        "STORAGE_GB": [60],
        "BATCH_JOBS": [45],
    },
}

CURRENT_QUANTITIES = {
    "acme": {
        "API_CALLS": [3000],
        "AI_TOKENS": [180000],
        "STORAGE_GB": [245],
        "BATCH_JOBS": [90],
    },
    "nova": {
        "API_CALLS": [1200],
        "AI_TOKENS": [80000],
        "STORAGE_GB": [130],
        "BATCH_JOBS": [120],
    },
    "zen": {
        "API_CALLS": [500],
        "AI_TOKENS": [20000],
        "STORAGE_GB": [64],
        "BATCH_JOBS": [12],
    },
    "orbit": {
        "API_CALLS": [400],
        "AI_TOKENS": [15000],
    },
}


def ingest_events(ctx: SeedContext, events: List[Dict[str, Any]], label: str) -> None:
    if not events:
        return
    for chunk_start in range(0, len(events), 500):
        chunk = events[chunk_start : chunk_start + 500]
        try:
            response = ctx.client.post("/api/v1/usage/events/batch", {"events": chunk})
        except ApiError as exc:
            if exc.status == 207:
                response = exc.payload
            else:
                raise
        accepted = sum(1 for item in response.get("results", []) if item.get("status") == "ACCEPTED")
        duplicates = sum(1 for item in response.get("results", []) if item.get("status") == "DUPLICATE")
        conflicts = sum(1 for item in response.get("results", []) if item.get("status") == "CONFLICT")
        log(
            f"Usage batch {label}: {accepted} accepted, {duplicates} duplicate, "
            f"{conflicts} conflict (batch status={response.get('status')})."
        )


def wait_for_period_rollover(ctx: SeedContext, timeout_seconds: int = 30) -> None:
    """Wait for the subscription scheduler to close the already-ended period 0 and open period 1."""
    deadline = time.time() + timeout_seconds
    while time.time() < deadline:
        all_ready = True
        for spec in CUSTOMER_SPECS:
            if spec["trial"]:
                continue
            subscription = ctx.subscriptions[spec["key"]]
            periods = subscription_periods(ctx, subscription["id"])
            if not any(p.get("status") != "OPEN" for p in periods):
                all_ready = False
                break
        if all_ready:
            log("Subscription scheduler closed historical periods and opened current periods.")
            return
        time.sleep(2)
    log("Period rollover not observed within timeout; continuing with available periods.")


def wait_for_events_processed(
    ctx: SeedContext,
    customer_id: str,
    expected_total: int,
    label: str,
    timeout_seconds: int = 90,
) -> None:
    """Wait until the outbox relay and aggregation engine have processed every event."""
    deadline = time.time() + timeout_seconds
    last = (0, 0, 0)
    while time.time() < deadline:
        payload = ctx.client.get(f"/api/v1/usage/events?customerId={customer_id}&page=0&size=100")
        content = payload.get("content", []) if isinstance(payload, dict) else []
        total = int((payload.get("page") or {}).get("totalElements") or len(content)) if isinstance(payload, dict) else len(content)
        pending = sum(1 for event in content if event.get("processingStatus") == "PENDING")
        expired = sum(1 for event in content if event.get("processingStatus") == "EXPIRED_BEYOND_GRACE")
        last = (total, pending, expired)
        done = all(
            event.get("processingStatus") in ("PROCESSED", "LATE_ADJUSTMENT")
            for event in content
        )
        if total >= expected_total and pending == 0 and expired == 0 and content and done:
            log(f"Usage events for {label} aggregated ({total} events).")
            return
        time.sleep(1)
    log(
        f"Usage events for {label} still settling after timeout "
        f"(total={last[0]}, pending={last[1]}, expired={last[2]})."
    )


def wait_for_aggregation_quiescence(ctx: SeedContext, timeout_seconds: int = 120) -> None:
    """Wait until catch-up has no new aggregation rows and queued listeners have drained.

    Raw event status becomes PROCESSED inside the aggregation transaction, while the
    ``UsageAggregatedEvent`` listeners run asynchronously afterwards. Settling here ensures
    the initial aggregation events are handled before invoice finalization, so they are not
    mistaken for post-finalization late arrivals.
    """
    deadline = time.time() + timeout_seconds
    previous_total = -1
    stable_polls = 0
    last_total = -1
    while time.time() < deadline:
        payload = ctx.client.get("/api/v1/usage/aggregations?page=0&size=1")
        page = payload.get("page") if isinstance(payload, dict) else {}
        last_total = int((page or {}).get("totalElements") or 0)
        if last_total == previous_total:
            stable_polls += 1
        else:
            stable_polls = 0
            previous_total = last_total
        if stable_polls >= 3:
            log(f"Usage aggregation settled at {last_total} rows; draining event listeners.")
            time.sleep(5)
            return
        time.sleep(2)
    log(f"Usage aggregation did not fully settle (last total={last_total}); continuing.")


def seed_usage_before_subscriptions(ctx: SeedContext) -> None:
    """Ingest historical and current usage while no subscription period is closed yet.

    MeterFlow's late-arrival classifier quarantines events older than the 72-hour grace
    window around a closed billing period. In a live deployment, usage arrives while the
    period is open. The seeder mirrors that by sending on-time events before provisioning
    the subscriptions (which lets the lifecycle scheduler close the 40-day-old first period).
    """
    for spec in CUSTOMER_SPECS:
        key = spec["key"]
        customer_id = spec["customer_id"]
        started_days_ago = spec["started_days_ago"]
        period_start = datetime.now(timezone.utc) - timedelta(days=started_days_ago)
        events: List[Dict[str, Any]] = []

        if spec["trial"]:
            trial_end = period_start + timedelta(days=14)
            trial_period = {
                "periodIndex": 0,
                "periodStart": iso(period_start),
                "periodEnd": iso(trial_end),
            }
            events = build_events(
                customer_id,
                key,
                trial_period,
                current=True,
                metric_quantities=CURRENT_QUANTITIES.get(key, {}),
                seat_count=spec["seat_count"],
            )
        else:
            historical_end = add_one_month(period_start)
            historical_period = {
                "periodIndex": 0,
                "periodStart": iso(period_start),
                "periodEnd": iso(historical_end),
            }
            current_period = {
                "periodIndex": 1,
                "periodStart": iso(historical_end),
                "periodEnd": iso(add_one_month(historical_end)),
            }
            historical_events = build_events(
                customer_id,
                key,
                historical_period,
                current=False,
                metric_quantities=HISTORICAL_QUANTITIES.get(key, {}),
                seat_count=spec["seat_count"],
            )
            current_events = build_events(
                customer_id,
                key,
                current_period,
                current=True,
                metric_quantities=CURRENT_QUANTITIES.get(key, {}),
                seat_count=spec["seat_count"],
            )
            events = historical_events + current_events

        existing_payload = ctx.client.get(
            f"/api/v1/usage/events?customerId={customer_id}&page=0&size=1"
        )
        existing_page = existing_payload.get("page") if isinstance(existing_payload, dict) else {}
        existing_total = int((existing_page or {}).get("totalElements") or 0)
        if existing_total >= len(events):
            log(
                f"Usage events for {spec['label']} already seeded ({existing_total} events); "
                "skipping ingestion."
            )
            wait_for_events_processed(
                ctx, customer_id, len(events), spec["label"], timeout_seconds=60
            )
            continue

        # Small chunks keep the Modulith async listener fan-out well inside the DB pool.
        chunk_size = 3
        for offset in range(0, len(events), chunk_size):
            chunk = events[offset : offset + chunk_size]
            ingest_events(ctx, chunk, f"{spec['label']} ({offset + len(chunk)}/{len(events)})")
            wait_for_events_processed(
                ctx, customer_id, offset + len(chunk), spec["label"], timeout_seconds=60
            )
            time.sleep(2)

    wait_for_aggregation_quiescence(ctx)


def ensure_budget(ctx: SeedContext, customer_id: str, name: str, amount: str, key: str) -> None:
    rows = paged_content(ctx.client, f"/api/v1/customer/budgets?customerId={customer_id}")
    if rows:
        log(f"Budget for {name} already exists.")
        return
    ctx.client.post(
        "/api/v1/customer/budgets",
        {
            "customerId": customer_id,
            "name": name,
            "budgetAmount": amount,
            "currency": "BDT",
            "periodType": "BILLING_PERIOD",
            "thresholds": [50, 80, 100],
        },
        idempotency_key=f"demo-budget-{key}",
    )
    log(f"Budget created for {name} ({amount} BDT, alerts 50/80/100%).")


def ensure_credits(ctx: SeedContext) -> None:
    summary = ctx.client.get(f"/api/v1/customers/{CUSTOMER_ACME}/credits")
    accounts = summary.get("accounts", []) if isinstance(summary, dict) else []
    # The seeded credit may already be fully applied to Acme's invoice, so check for the account
    # itself rather than requiring a non-zero available balance. Re-granting with a fresh expiry
    # would reuse the idempotency key with a different payload and fail with HTTP 409.
    if accounts:
        available = sum(float(account.get("availableBalanceAmount") or 0) for account in accounts)
        log(f"Acme credit account already exists (available={available} BDT); skipping grant.")
        return
    ctx.client.post(
        f"/api/v1/customers/{CUSTOMER_ACME}/credits/grants",
        {
            "currency": "BDT",
            "amount": 5000.00,
            "category": "PROMOTIONAL",
            "reason": "Demo welcome credit for the Growth plan.",
            "expiresAt": iso(datetime.now(timezone.utc) + timedelta(days=90)),
            "externalFundingRef": "demo-credit-2026-01",
            "fundingConfirmed": True,
        },
        idempotency_key="demo-credit-acme-welcome",
    )
    log("Issued 5,000 BDT promotional credit to Acme.")


def ensure_webhook_endpoint(ctx: SeedContext) -> None:
    rows = paged_content(ctx.client, "/api/v1/customer/webhook-endpoints")
    if rows:
        log("Webhook endpoint already exists.")
        return
    ctx.client.post(
        "/api/v1/customer/webhook-endpoints",
        {
            "url": "https://example.com/meterflow-demo-webhook",
            "description": "Demo receiver. Replace with your HTTPS receiver to verify HMAC signatures.",
            "customerId": CUSTOMER_ACME,
            "subscribedEvents": ["invoice.finalised", "payment.failed", "usage.threshold_reached"],
            "active": True,
        },
    )
    log("Webhook endpoint registered (example.com demo receiver).")


def wait_for_aggregation(ctx: SeedContext) -> None:
    """Give the outbox relay + aggregation catch-up schedulers a moment to run."""
    log("Waiting for outbox relay and aggregation catch-up schedulers...")
    deadline = time.time() + 25
    while time.time() < deadline:
        try:
            rows = paged_content(ctx.client, "/api/v1/usage/aggregations")
            if rows:
                log(f"Aggregations available: {len(rows)} row(s) in the first page.")
                break
        except ApiError as exc:
            log(f"Aggregation probe failed ({exc}); retrying...")
        time.sleep(3)


def run_billing(ctx: SeedContext) -> Dict[str, Any]:
    log("Triggering a partitioned Spring Batch billing run (draft invoices).")
    response = ctx.client.post(
        "/api/v1/billing-runs",
        {"autoFinalize": False},
        idempotency_key="demo-billing-run-v1",
        timeout=240,
    )
    log(
        f"Billing run {response['id']} status={response['status']} "
        f"eligible={response.get('totalEligible')} drafts={response.get('draftInvoicesCreated')} "
        f"finalized={response.get('finalizedInvoicesCreated')} failed={response.get('failedCount')}"
    )
    if response.get("status") == "FAILED":
        log(f"Billing run failed: {response.get('errorSummary')}. Attempting a safe retry.")
        response = ctx.client.post(
            f"/api/v1/billing-runs/{response['id']}/retry",
            {},
            timeout=240,
        )
        log(f"Billing retry status={response['status']} drafts={response.get('draftInvoicesCreated')}")
    return response


def invoices_for(ctx: SeedContext, customer_id: str) -> List[Dict[str, Any]]:
    return paged_content(ctx.client, f"/api/v1/invoices?customerId={customer_id}")


def finalize_invoice(ctx: SeedContext, invoice: Dict[str, Any]) -> Dict[str, Any]:
    if invoice.get("status") != "DRAFT":
        return invoice
    finalized = ctx.client.post(
        f"/api/v1/invoices/{invoice['id']}/finalize",
        {"dueDays": 14, "reason": "Demo invoice finalized after the billing run."},
        idempotency_key=f"demo-finalize-{invoice['id']}",
        timeout=120,
    )
    log(
        f"Invoice {finalized.get('invoiceNumber') or finalized['id']} finalized: "
        f"{finalized.get('grandTotalAmount')} {finalized.get('currency')}."
    )
    return finalized


def get_payment_summary(ctx: SeedContext, invoice_id: str) -> Dict[str, Any]:
    response = ctx.client.get(
        f"/api/v1/payments/invoices/{invoice_id}/summary", timeout=30
    )
    if isinstance(response, dict) and isinstance(response.get("summary"), dict):
        return response["summary"]
    return response if isinstance(response, dict) else {}


def wait_for_payment(ctx: SeedContext, invoice_id: str, timeout_seconds: int = 90) -> bool:
    deadline = time.time() + timeout_seconds
    last_state: Any = None
    while time.time() < deadline:
        try:
            invoice = ctx.client.get(f"/api/v1/invoices/{invoice_id}")
            status = invoice.get("status")
            summary = get_payment_summary(ctx, invoice_id)
            paid = float(summary.get("settledPaidAmount") or 0)
            outstanding = float(summary.get("outstandingAmount") or 0)
            payment_status = summary.get("paymentStatus")
            if status == "PAID" or payment_status in ("PAID", "SETTLED"):
                log(
                    f"Invoice {invoice.get('invoiceNumber') or invoice_id} settled: "
                    f"paid={paid}, outstanding={outstanding}, "
                    f"paymentStatus={payment_status}, status={status}."
                )
                return True
            last_state = (status, payment_status, paid, outstanding)
            if outstanding == 0 and paid > 0:
                log(
                    f"Invoice {invoice.get('invoiceNumber') or invoice_id} settled by payment/credit: "
                    f"paid={paid}, outstanding={outstanding}, status={status}."
                )
                return True
        except ApiError as exc:
            last_state = str(exc)
        time.sleep(2)
    log(f"Invoice {invoice_id} payment is still processing (last state: {last_state}).")
    return False


def apply_invoice_credit(ctx: SeedContext, invoice: Dict[str, Any]) -> None:
    invoice_id = invoice["id"]
    try:
        summary = get_payment_summary(ctx, invoice_id)
    except ApiError:
        summary = {}
    already_applied = float(summary.get("appliedCreditTotal") or 0)
    if already_applied > 0:
        log(
            f"Invoice {invoice.get('invoiceNumber') or invoice_id} already has "
            f"{already_applied} BDT credit applied."
        )
        return
    try:
        result = ctx.client.post(
            f"/api/v1/invoices/{invoice_id}/credits/apply",
            {"reason": "Apply Acme's demo promotional credit to the finalized invoice."},
            idempotency_key=f"demo-apply-credit-{invoice_id}",
            timeout=60,
        )
        log(
            f"Applied {result.get('appliedAmount')} BDT prepaid credit to "
            f"{invoice.get('invoiceNumber') or invoice_id} "
            f"(remaining outstanding={result.get('remainingInvoiceOutstanding')})."
        )
    except ApiError as exc:
        log(f"Credit application skipped: {exc}")


def ensure_invoice_paid(ctx: SeedContext, invoice: Dict[str, Any]) -> None:
    invoice_id = invoice["id"]
    try:
        summary = get_payment_summary(ctx, invoice_id)
    except ApiError:
        summary = {}
    outstanding = float(summary.get("outstandingAmount") or 0)
    payment_status = summary.get("paymentStatus")
    if outstanding > 0 and payment_status != "PAID":
        try:
            payment = ctx.client.post(
                f"/api/v1/payments/invoices/{invoice_id}/pay",
                {
                    "currency": invoice.get("currency", "BDT"),
                    "reason": "Demo payment settled through MockPaymentProvider.",
                },
                idempotency_key=f"demo-pay-{invoice_id}",
                timeout=120,
            )
            log(
                f"Payment for {invoice.get('invoiceNumber') or invoice_id}: "
                f"status={payment.get('status')} amount={payment.get('amount')} "
                f"{payment.get('currency')}."
            )
        except ApiError as exc:
            if exc.status == 409:
                log("Invoice already settled; skipping explicit payment.")
            else:
                raise
    wait_for_payment(ctx, invoice_id)


def seed_billing_and_invoices(ctx: SeedContext) -> Optional[Dict[str, Any]]:
    acme_invoices = invoices_for(ctx, CUSTOMER_ACME)
    if not acme_invoices:
        run_billing(ctx)
        acme_invoices = invoices_for(ctx, CUSTOMER_ACME)
        nova_invoices = invoices_for(ctx, CUSTOMER_NOVA)
        zen_invoices = invoices_for(ctx, CUSTOMER_ZEN)
    else:
        log("Billing run already produced invoices; reusing them.")
        nova_invoices = invoices_for(ctx, CUSTOMER_NOVA)
        zen_invoices = invoices_for(ctx, CUSTOMER_ZEN)

    if not acme_invoices or not nova_invoices:
        log("No billable invoices were produced (subscriptions may not have a closed period yet).")
        return None

    acme_invoice = finalize_invoice(ctx, acme_invoices[0])
    apply_invoice_credit(ctx, acme_invoice)
    ensure_invoice_paid(ctx, acme_invoice)
    nova_invoice = finalize_invoice(ctx, nova_invoices[0])
    ensure_invoice_paid(ctx, nova_invoice)

    if zen_invoices:
        log(
            f"Zen Studio keeps a DRAFT invoice {zen_invoices[0]['id']} so the demo can show "
            "draft -> finalized -> paid transitions."
        )

    return acme_invoice


def ensure_simulation(
    ctx: SeedContext, invoice: Optional[Dict[str, Any]]
) -> None:
    if invoice is None:
        return
    existing = paged_content(
        ctx.client,
        f"/api/v1/admin/pricing-simulations?originalInvoiceId={invoice['id']}",
    )
    if existing:
        log("Pricing simulation already exists for Acme's finalized invoice.")
        return
    try:
        ctx.client.post(
            "/api/v1/admin/pricing-simulations",
            {
                "customerId": CUSTOMER_ACME,
                "originalInvoiceId": invoice["id"],
                "alternativePricingPlanVersionId": ctx.plan_versions["STARTER_BDT"]["id"],
                "includeTaxComparison": True,
                "notes": "Growth vs Starter on Acme's closed period (read-only comparison).",
            },
        )
        log("Pricing simulation created: Growth vs Starter.")
    except ApiError as exc:
        log(f"Simulation could not be created ({exc}); this is non-fatal.")


def print_summary(ctx: SeedContext) -> None:
    base = ctx.client.base_url
    log("")
    log("=" * 78)
    log("MeterFlow demo tenant seeded successfully")
    log("=" * 78)
    log(f"Login URL       : {base}/login")
    log(f"Email           : {ctx.email}")
    log(f"Password        : {ctx.password}")
    log(f"Organization    : {ctx.organization_name} ({ctx.organization_id})")
    log(f"Admin console   : {base}/admin")
    log(f"Customer portal : {base}/portal")
    log(f"Simulator       : {base}/admin/simulator")
    log("")
    log("Seeded customers (use with ?customerId=...):")
    for spec in CUSTOMER_SPECS:
        log(f"  - {spec['label']:<18} {spec['customer_id']}  plan={spec['plan']}  "
            f"seats={spec['seat_count']}  trial={spec['trial']}")
    log("")
    log("Next steps:")
    log("  1. Open /login and sign in with the credentials above.")
    log("  2. Open /admin/overview, /admin/customers, /admin/invoices and /admin/simulator.")
    log("  3. Open a customer's 360 page and click 'View in Portal Context'.")
    log("  4. Inspect /portal/usage, /portal/spend, /portal/budgets and /portal/invoices.")
    log("=" * 78)


def main() -> None:
    parser = argparse.ArgumentParser(description="Seed a complete MeterFlow demo tenant via REST APIs.")
    parser.add_argument("--base-url", default=os.getenv("METERFLOW_BASE_URL", DEFAULT_BASE_URL))
    parser.add_argument("--email", default=os.getenv("DEMO_EMAIL", DEFAULT_EMAIL))
    parser.add_argument("--password", default=os.getenv("DEMO_PASSWORD", DEFAULT_PASSWORD))
    parser.add_argument("--first-name", default=os.getenv("DEMO_FIRST_NAME", DEFAULT_FIRST_NAME))
    parser.add_argument("--last-name", default=os.getenv("DEMO_LAST_NAME", DEFAULT_LAST_NAME))
    parser.add_argument("--organization", default=os.getenv("DEMO_ORGANIZATION", DEFAULT_ORGANIZATION))
    parser.add_argument(
        "--organization-slug",
        default=os.getenv("DEMO_ORGANIZATION_SLUG", DEFAULT_ORGANIZATION_SLUG),
    )
    parser.add_argument(
        "--skip-billing",
        action="store_true",
        help="Seed catalogue/subscriptions/usage only; do not trigger the billing run.",
    )
    args = parser.parse_args()

    client = MeterFlowClient(args.base_url)
    client.wait_until_ready()

    ctx = SeedContext(
        client=client,
        email=args.email,
        password=args.password,
        first_name=args.first_name,
        last_name=args.last_name,
        organization_name=args.organization,
        organization_slug=args.organization_slug,
        user_id="",
        organization_id="",
        metrics={},
        plans={},
        plan_versions={},
        subscriptions={},
    )

    try:
        authenticate(ctx)
        resolve_organization(ctx)
        ensure_tax_rule(ctx)
        ensure_metrics(ctx)
        ensure_plans(ctx)
        seed_usage_before_subscriptions(ctx)
        ensure_subscriptions(ctx)
        wait_for_period_rollover(ctx)
        ensure_budget(ctx, CUSTOMER_ACME, "Acme monthly guardrail", "10000.00", "acme")
        ensure_budget(ctx, CUSTOMER_NOVA, "Nova monthly guardrail", "8000.00", "nova")
        ensure_credits(ctx)
        ensure_webhook_endpoint(ctx)

        invoice = None
        if not args.skip_billing:
            invoice = seed_billing_and_invoices(ctx)
            ensure_simulation(ctx, invoice)

        print_summary(ctx)
    except ApiError as exc:
        fail(str(exc))
    except KeyboardInterrupt:
        fail("Interrupted.")


if __name__ == "__main__":
    main()
