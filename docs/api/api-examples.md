# REST API JSON Examples

Representative request/response payloads illustrating MeterFlow's core contracts, currency conventions (`BDT` / `USD`), RFC 9457 compatibility, and one-call transparency.

---

## 1. Batch Usage Ingestion (`POST /api/v1/usage-events/batch`)

### Request
```json
{
  "events": [
    {
      "customerId": "019446a0-1000-7000-8000-000000000001",
      "metricCode": "api_requests",
      "quantity": 1250,
      "eventTimestamp": "2026-12-08T05:15:00.120Z",
      "idempotencyKey": "req-998811-001",
      "properties": {
        "region": "ap-southeast-1",
        "api_endpoint": "/v2/infer",
        "model": "vision-fast"
      }
    },
    {
      "customerId": "019446a0-1000-7000-8000-000000000001",
      "metricCode": "api_requests",
      "quantity": 1250,
      "eventTimestamp": "2026-12-08T05:15:00.120Z",
      "idempotencyKey": "req-998811-001",
      "properties": {
        "region": "ap-southeast-1",
        "api_endpoint": "/v2/infer",
        "model": "vision-fast"
      }
    },
    {
      "customerId": "019446a0-1000-7000-8000-000000000001",
      "metricCode": "api_requests",
      "quantity": -5,
      "eventTimestamp": "2026-12-08T05:16:00Z",
      "idempotencyKey": "req-998811-002",
      "properties": {}
    }
  ]
}
```

### Response (`207 Multi-Status` — Partial Acceptance)
```json
{
  "batchId": "019446e2-4410-7000-a112-000000001000",
  "acceptedCount": 1,
  "duplicateCount": 1,
  "rejectedCount": 1,
  "results": [
    {
      "index": 0,
      "idempotencyKey": "req-998811-001",
      "status": "ACCEPTED",
      "eventId": "019446e2-4410-7000-a112-000000001001"
    },
    {
      "index": 1,
      "idempotencyKey": "req-998811-001",
      "status": "DUPLICATE_IGNORED",
      "eventId": "019446e2-4410-7000-a112-000000001001"
    },
    {
      "index": 2,
      "idempotencyKey": "req-998811-002",
      "status": "REJECTED",
      "error": {
        "type": "https://meterflow.dev/errors/validation-failed",
        "title": "Invalid usage event item",
        "status": 422,
        "detail": "quantity must be >= 0",
        "errorCode": "VALIDATION_FAILED"
      }
    }
  ]
}
```

---

## 2. Metric Creation (`POST /api/v1/metrics`)

### Request
```json
{
  "code": "ap_inference_requests",
  "sourceMetricCode": "api_requests",
  "name": "AP Region Inference API Calls",
  "aggregationType": "SUM",
  "valueProperty": null,
  "uniqueKeyProperty": null,
  "filters": [
    {
      "filterField": "region",
      "operator": "IN",
      "filterValue": ["ap-southeast-1", "ap-south-1"]
    },
    {
      "filterField": "api_endpoint",
      "operator": "PREFIX",
      "filterValue": "/v2/infer"
    }
  ]
}
```

### Response (`201 Created`)
```json
{
  "id": "019446b0-2000-7000-8000-000000000010",
  "code": "ap_inference_requests",
  "sourceMetricCode": "api_requests",
  "name": "AP Region Inference API Calls",
  "aggregationType": "SUM",
  "active": true,
  "filters": [
    { "filterField": "region", "operator": "IN", "filterValue": ["ap-southeast-1", "ap-south-1"] },
    { "filterField": "api_endpoint", "operator": "PREFIX", "filterValue": "/v2/infer" }
  ]
}
```

---

## 3. Pricing Plan & Version Creation

### Plan Creation (`POST /api/v1/pricing-plans`)
```json
{
  "code": "pro-api-bdt",
  "name": "Pro API Platform (BDT)",
  "description": "Monthly platform fee + graduated API usage + per-seat billing",
  "currency": "BDT"
}
```

### Version Creation (`POST /api/v1/pricing-plans/{planId}/versions`)
```json
{
  "billingCycle": "MONTHLY",
  "effectiveFrom": "2026-12-01T00:00:00Z",
  "trialConfig": {
    "trialDays": 14,
    "autoConvertToPaid": true,
    "trialUsageIncluded": true
  },
  "minimumCommitment": {
    "scope": "PLAN_LEVEL",
    "minimumAmount": 5000.00
  },
  "charges": [
    {
      "chargeType": "FLAT_FEE",
      "displayName": "Monthly Platform Access",
      "sortOrder": 1,
      "proratable": true,
      "taxable": true,
      "configuration": { "flatAmount": 2000.00 }
    },
    {
      "chargeType": "PER_SEAT",
      "displayName": "Team Member Seats",
      "sortOrder": 2,
      "proratable": true,
      "taxable": true,
      "configuration": { "seatPrice": 350.00 }
    },
    {
      "chargeType": "GRADUATED_TIER",
      "metricCode": "ap_inference_requests",
      "displayName": "Inference API Requests",
      "sortOrder": 3,
      "proratable": false,
      "taxable": true,
      "freeAllowance": { "allowanceUnits": 10000, "rolloverAllowed": false },
      "tiers": [
        { "tierIndex": 1, "lowerBound": 0, "upperBound": 100000, "unitPrice": 0.050000, "flatFee": 0 },
        { "tierIndex": 2, "lowerBound": 100000, "upperBound": null, "unitPrice": 0.030000, "flatFee": 0 }
      ]
    }
  ]
}
```

---

## 4. Subscription Creation (`POST /api/v1/subscriptions`)

### Request
```json
{
  "customerId": "019446a0-1000-7000-8000-000000000001",
  "pricingPlanVersionId": "019446c0-3000-7000-8000-000000000005",
  "seatCount": 4,
  "startAt": "2026-12-01T00:00:00Z",
  "startTrial": false
}
```

### Response (`201 Created`)
```json
{
  "id": "019446d0-4000-7000-8000-000000000099",
  "customerId": "019446a0-1000-7000-8000-000000000001",
  "pricingPlanVersionId": "019446c0-3000-7000-8000-000000000005",
  "currency": "BDT",
  "status": "ACTIVE",
  "seatCount": 4,
  "currentPeriodStart": "2026-12-01T00:00:00Z",
  "currentPeriodEnd": "2027-01-01T00:00:00Z",
  "cancelAtPeriodEnd": false
}
```

---

## 5. Invoice Response (`GET /api/v1/invoices/{invoiceId}`)

```json
{
  "id": "019446f0-5000-7000-8000-000000000201",
  "invoiceNumber": "INV-202612-000142",
  "customerId": "019446a0-1000-7000-8000-000000000001",
  "subscriptionId": "019446d0-4000-7000-8000-000000000099",
  "pricingPlanVersionId": "019446c0-3000-7000-8000-000000000005",
  "billingPeriod": {
    "id": "019446d1-4000-7000-8000-000000000101",
    "periodStart": "2026-12-01T00:00:00Z",
    "periodEnd": "2027-01-01T00:00:00Z"
  },
  "currency": "BDT",
  "status": "FINALIZED",
  "settlementStatus": "PAID",
  "subtotalAmount": "9900.00",
  "taxRatePercent": "15.0000",
  "taxRegion": "BD-VAT",
  "taxAmount": "1485.00",
  "grossTotalAmount": "11385.00",
  "creditAppliedAmount": "1000.00",
  "amountDue": "10385.00",
  "issuedAt": "2027-01-01T00:05:12Z",
  "dueAt": "2027-01-15T00:05:12Z",
  "finalizedAt": "2027-01-01T00:05:12Z",
  "lines": [
    {
      "lineNumber": 1,
      "lineType": "FLAT_FEE",
      "description": "Monthly Platform Access",
      "quantity": "1.000000",
      "freeAllowanceDeducted": "0.000000",
      "billableQuantity": "1.000000",
      "lineAmount": "2000.00"
    },
    {
      "lineNumber": 2,
      "lineType": "PER_SEAT",
      "description": "Team Member Seats",
      "quantity": "4.000000",
      "freeAllowanceDeducted": "0.000000",
      "billableQuantity": "4.000000",
      "lineAmount": "1400.00"
    },
    {
      "lineNumber": 3,
      "lineType": "USAGE",
      "description": "Inference API Requests",
      "quantity": "160000.000000",
      "freeAllowanceDeducted": "10000.000000",
      "billableQuantity": "150000.000000",
      "lineAmount": "6500.00"
    }
  ]
}
```

---

## 6. Invoice Explanation (`GET /api/v1/invoices/{invoiceId}/explain`)

```json
{
  "invoiceId": "019446f0-5000-7000-8000-000000000201",
  "invoiceNumber": "INV-202612-000142",
  "currency": "BDT",
  "pricingPlanVersionId": "019446c0-3000-7000-8000-000000000005",
  "roundingPolicy": "DECIMAL128_INTERMEDIATE_HALF_EVEN_SCALE_2",
  "lineExplanations": [
    {
      "lineNumber": 3,
      "description": "Inference API Requests",
      "chargeType": "GRADUATED_TIER",
      "metricCode": "ap_inference_requests",
      "rawQuantity": "160000.000000",
      "freeAllowanceDeducted": "10000.000000",
      "billableQuantity": "150000.000000",
      "tierBreakdown": [
        { "tierIndex": 1, "range": "[0, 100000)", "unitsInTier": "100000.000000", "unitPrice": "0.050000", "unroundedAmount": "5000.000000" },
        { "tierIndex": 2, "range": "[100000, inf)", "unitsInTier": "50000.000000", "unitPrice": "0.030000", "unroundedAmount": "1500.000000" }
      ],
      "roundedLineAmount": "6500.00",
      "eventReferences": [
        {
          "usageAggregationId": "019446b9-0000-7000-8000-000000000555",
          "eventCount": 312,
          "firstEventTimestamp": "2026-12-01T00:02:11Z",
          "lastEventTimestamp": "2026-12-31T23:58:44Z"
        }
      ]
    }
  ],
  "minimumCommitmentCheck": {
    "minimumRequired": "5000.00",
    "computedSubtotal": "9900.00",
    "topUpApplied": "0.00"
  },
  "taxExplanation": {
    "taxRegion": "BD-VAT",
    "ratePercent": "15.0000",
    "taxableSubtotal": "9900.00",
    "formula": "roundHalfEven(9900.00 * 15.0000 / 100, 2)",
    "taxAmount": "1485.00"
  },
  "creditApplication": {
    "creditAppliedAmount": "1000.00",
    "amountDue": "10385.00"
  }
}
```

---

## 7. Credit Transaction (`POST /api/v1/customers/{customerId}/credits`)

### Request
```json
{
  "transactionType": "PREPAID_TOPUP",
  "amount": 5000.00,
  "currency": "BDT",
  "reason": "Annual prepaid enterprise credit deposit #PO-7741"
}
```

### Response (`201 Created`)
```json
{
  "transactionId": "019446f5-6000-7000-8000-000000000301",
  "creditAccountId": "019446f4-6000-7000-8000-000000000300",
  "customerId": "019446a0-1000-7000-8000-000000000001",
  "transactionType": "PREPAID_TOPUP",
  "currency": "BDT",
  "amount": "5000.00",
  "balanceAfter": "6000.00",
  "idempotencyKey": "topup-po-7741",
  "createdAt": "2026-12-08T05:40:00Z"
}
```

---

## 8. Outbound Webhook Event Payload (`invoice.finalised`)

Delivered with header `X-MeterFlow-Signature: t=1799625912,v1=7d8e...`:
```json
{
  "eventId": "019446f8-7000-7000-8000-000000000401",
  "eventType": "invoice.finalised",
  "apiVersion": "v1",
  "occurredAt": "2027-01-01T00:05:12Z",
  "customerId": "019446a0-1000-7000-8000-000000000001",
  "data": {
    "invoiceId": "019446f0-5000-7000-8000-000000000201",
    "invoiceNumber": "INV-202612-000142",
    "subscriptionId": "019446d0-4000-7000-8000-000000000099",
    "currency": "BDT",
    "grossTotalAmount": "11385.00",
    "creditAppliedAmount": "1000.00",
    "amountDue": "10385.00",
    "dueAt": "2027-01-15T00:05:12Z"
  }
}
```

---

## 9. Pricing Simulation (`POST /api/v1/simulations/plan-comparison`)

### Request
```json
{
  "customerId": "019446a0-1000-7000-8000-000000000001",
  "subscriptionId": "019446d0-4000-7000-8000-000000000099",
  "billingPeriodId": "019446d1-4000-7000-8000-000000000101",
  "candidatePlanVersionId": "019446c0-3000-7000-8000-000000000008"
}
```

### Response (`200 OK`)
```json
{
  "customerId": "019446a0-1000-7000-8000-000000000001",
  "billingPeriodId": "019446d1-4000-7000-8000-000000000101",
  "currency": "BDT",
  "baselinePlanVersionId": "019446c0-3000-7000-8000-000000000005",
  "candidatePlanVersionId": "019446c0-3000-7000-8000-000000000008",
  "baselineSubtotal": "9900.00",
  "candidateSubtotal": "8450.00",
  "deltaAmount": "-1450.00",
  "deltaPercent": "-14.65",
  "lineComparisons": [
    {
      "displayName": "Inference API Requests",
      "baselineAmount": "6500.00",
      "candidateAmount": "4950.00",
      "deltaAmount": "-1550.00"
    }
  ]
}
```
