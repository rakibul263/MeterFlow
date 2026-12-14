package com.meterflow.reporting.infrastructure;

import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.reporting.api.AdminOverviewResponse.RecentBillingRunItem;
import com.meterflow.reporting.api.AdminOverviewResponse.RecentPaymentFailureItem;
import com.meterflow.reporting.api.AdminOverviewResponse.RecentThresholdAlertItem;
import com.meterflow.reporting.api.CustomerDirectoryItemResponse;
import com.meterflow.reporting.api.UsageSeriesPointResponse;
import com.meterflow.shared.domain.CurrencyCode;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Strictly read-only, tenant-filtered projection queries supporting Phase 12 dashboards,
 * customer directory browsing, and historical reporting without duplicating billing math.
 */
@Repository
public class ReportingJdbcRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ReportingJdbcRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long countDistinctCustomers(UUID organizationId) {
        Long count = jdbc.queryForObject("""
                SELECT COUNT(DISTINCT customer_id) FROM (
                    SELECT customer_id FROM subscriptions WHERE organization_id = :orgId
                    UNION
                    SELECT customer_id FROM invoices WHERE organization_id = :orgId
                    UNION
                    SELECT customer_id FROM usage_events WHERE organization_id = :orgId
                    UNION
                    SELECT customer_id FROM credit_accounts WHERE organization_id = :orgId
                    UNION
                    SELECT customer_id FROM customer_budgets WHERE organization_id = :orgId
                    UNION
                    SELECT customer_id FROM customer_payment_accounts WHERE organization_id = :orgId
                ) customers
                """, new MapSqlParameterSource("orgId", organizationId), Long.class);
        return count != null ? count : 0L;
    }

    public Map<String, Long> countSubscriptionsByStatus(UUID organizationId) {
        Map<String, Long> counts = new LinkedHashMap<>();
        jdbc.query("""
                SELECT status, COUNT(*) AS cnt
                FROM subscriptions
                WHERE organization_id = :orgId
                GROUP BY status
                """, new MapSqlParameterSource("orgId", organizationId), rs -> {
            counts.put(rs.getString("status"), rs.getLong("cnt"));
        });
        return counts;
    }

    public Map<String, Long> countInvoicesByStatus(UUID organizationId) {
        Map<String, Long> counts = new LinkedHashMap<>();
        jdbc.query("""
                SELECT status, COUNT(*) AS cnt
                FROM invoices
                WHERE organization_id = :orgId
                GROUP BY status
                """, new MapSqlParameterSource("orgId", organizationId), rs -> {
            counts.put(rs.getString("status"), rs.getLong("cnt"));
        });
        return counts;
    }

    public Map<CurrencyCode, BigDecimal> sumFinalizedInvoicesByCurrency(UUID organizationId) {
        Map<CurrencyCode, BigDecimal> totals = new EnumMap<>(CurrencyCode.class);
        jdbc.query("""
                SELECT currency, COALESCE(SUM(grand_total_amount), 0) AS total
                FROM invoices
                WHERE organization_id = :orgId AND status = 'FINALIZED'
                GROUP BY currency
                """, new MapSqlParameterSource("orgId", organizationId), rs -> {
            totals.put(CurrencyCode.valueOf(rs.getString("currency")), rs.getBigDecimal("total"));
        });
        return totals;
    }

    public Map<CurrencyCode, BigDecimal> sumOutstandingPayablesByCurrency(UUID organizationId, UUID customerId) {
        Map<CurrencyCode, BigDecimal> totals = new EnumMap<>(CurrencyCode.class);
        MapSqlParameterSource params = new MapSqlParameterSource("orgId", organizationId);
        String customerClause = " ";
        if (customerId != null) {
            customerClause = " AND customer_id = :custId ";
            params.addValue("custId", customerId);
        }
        jdbc.query("""
                SELECT currency, COALESCE(SUM(outstanding_amount), 0) AS total
                FROM invoice_payment_statuses
                WHERE organization_id = :orgId AND outstanding_amount > 0
                """ + customerClause + """
                GROUP BY currency
                """, params, rs -> {
            totals.put(CurrencyCode.valueOf(rs.getString("currency")), rs.getBigDecimal("total"));
        });
        return totals;
    }

    public Map<CurrencyCode, BigDecimal> sumAvailableCreditsByCurrency(UUID organizationId) {
        Map<CurrencyCode, BigDecimal> totals = new EnumMap<>(CurrencyCode.class);
        jdbc.query("""
                SELECT currency, COALESCE(SUM(available_balance_amount), 0) AS total
                FROM credit_accounts
                WHERE organization_id = :orgId AND status = 'ACTIVE'
                GROUP BY currency
                """, new MapSqlParameterSource("orgId", organizationId), rs -> {
            totals.put(CurrencyCode.valueOf(rs.getString("currency")), rs.getBigDecimal("total"));
        });
        return totals;
    }

    public Map<String, Long> countPaymentsByStatus(UUID organizationId) {
        Map<String, Long> counts = new LinkedHashMap<>();
        jdbc.query("""
                SELECT status, COUNT(*) AS cnt
                FROM payments
                WHERE organization_id = :orgId
                GROUP BY status
                """, new MapSqlParameterSource("orgId", organizationId), rs -> {
            counts.put(rs.getString("status"), rs.getLong("cnt"));
        });
        return counts;
    }

    public Map<String, Long> countAccountsByPaymentStatus(UUID organizationId) {
        Map<String, Long> counts = new LinkedHashMap<>();
        jdbc.query("""
                SELECT payment_status, COUNT(*) AS cnt
                FROM customer_payment_accounts
                WHERE organization_id = :orgId
                GROUP BY payment_status
                """, new MapSqlParameterSource("orgId", organizationId), rs -> {
            counts.put(rs.getString("payment_status"), rs.getLong("cnt"));
        });
        return counts;
    }

    public long countActiveWebhookEndpoints(UUID organizationId) {
        Long cnt = jdbc.queryForObject("""
                SELECT COUNT(*) FROM webhook_endpoints
                WHERE organization_id = :orgId AND active = TRUE
                """, new MapSqlParameterSource("orgId", organizationId), Long.class);
        return cnt != null ? cnt : 0L;
    }

    public Map<String, Long> countWebhookDeliveriesByStatus(UUID organizationId) {
        Map<String, Long> counts = new LinkedHashMap<>();
        jdbc.query("""
                SELECT status, COUNT(*) AS cnt
                FROM webhook_deliveries
                WHERE organization_id = :orgId
                GROUP BY status
                """, new MapSqlParameterSource("orgId", organizationId), rs -> {
            counts.put(rs.getString("status"), rs.getLong("cnt"));
        });
        return counts;
    }

    public List<RecentBillingRunItem> findRecentBillingRuns(UUID organizationId, int limit) {
        return jdbc.query("""
                SELECT id, status, total_eligible, succeeded_count, failed_count,
                       finalized_invoices_created, started_at, completed_at
                FROM billing_runs
                WHERE organization_id = :orgId
                ORDER BY created_at DESC, id DESC
                LIMIT :limit
                """, new MapSqlParameterSource("orgId", organizationId).addValue("limit", limit), (rs, rowNum) ->
                new RecentBillingRunItem(
                        rs.getObject("id", UUID.class),
                        rs.getString("status"),
                        rs.getInt("total_eligible"),
                        rs.getInt("succeeded_count"),
                        rs.getInt("failed_count"),
                        rs.getInt("finalized_invoices_created"),
                        toInstant(rs.getTimestamp("started_at")),
                        toInstant(rs.getTimestamp("completed_at"))
                ));
    }

    public List<RecentPaymentFailureItem> findRecentPaymentFailures(UUID organizationId, UUID customerId, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource("orgId", organizationId).addValue("limit", limit);
        String custSql = customerId != null ? " AND customer_id = :custId " : " ";
        if (customerId != null) {
            params.addValue("custId", customerId);
        }
        return jdbc.query("""
                SELECT id, customer_id, invoice_id, amount, currency, failure_code, failure_reason, created_at
                FROM payments
                WHERE organization_id = :orgId AND status = 'FAILED'
                """ + custSql + """
                ORDER BY created_at DESC, id DESC
                LIMIT :limit
                """, params, (rs, rowNum) ->
                new RecentPaymentFailureItem(
                        rs.getObject("id", UUID.class),
                        rs.getObject("customer_id", UUID.class),
                        rs.getObject("invoice_id", UUID.class),
                        rs.getBigDecimal("amount"),
                        CurrencyCode.valueOf(rs.getString("currency")),
                        rs.getString("failure_code"),
                        rs.getString("failure_reason"),
                        toInstant(rs.getTimestamp("created_at"))
                ));
    }

    public List<RecentThresholdAlertItem> findRecentThresholdAlerts(UUID organizationId, UUID customerId, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource("orgId", organizationId).addValue("limit", limit);
        String custSql = customerId != null ? " AND customer_id = :custId " : " ";
        if (customerId != null) {
            params.addValue("custId", customerId);
        }
        return jdbc.query("""
                SELECT id, customer_id, budget_id, threshold_percent, consumed_amount, budget_amount, currency, triggered_at
                FROM budget_threshold_alerts
                WHERE organization_id = :orgId
                """ + custSql + """
                ORDER BY triggered_at DESC, id DESC
                LIMIT :limit
                """, params, (rs, rowNum) ->
                new RecentThresholdAlertItem(
                        rs.getObject("id", UUID.class),
                        rs.getObject("customer_id", UUID.class),
                        rs.getObject("budget_id", UUID.class),
                        rs.getInt("threshold_percent"),
                        rs.getBigDecimal("consumed_amount"),
                        rs.getBigDecimal("budget_amount"),
                        CurrencyCode.valueOf(rs.getString("currency")),
                        toInstant(rs.getTimestamp("triggered_at"))
                ));
    }

    public List<UUID> findCustomerIdsPage(UUID organizationId, String query, String paymentStanding, int page, int size) {
        MapSqlParameterSource params = new MapSqlParameterSource("orgId", organizationId)
                .addValue("limit", size)
                .addValue("offset", (long) page * size);
        StringBuilder filter = new StringBuilder();
        if (query != null && !query.isBlank()) {
            filter.append(" AND LOWER(CAST(c.customer_id AS TEXT)) LIKE :q ");
            params.addValue("q", "%" + query.trim().toLowerCase() + "%");
        }
        if (paymentStanding != null && !paymentStanding.isBlank()) {
            filter.append(" AND COALESCE(cpa.payment_status, 'ACTIVE') = :standing ");
            params.addValue("standing", paymentStanding.trim().toUpperCase());
        }
        String sql = """
                SELECT c.customer_id
                FROM (
                    SELECT customer_id, MAX(updated_at) AS last_ts FROM subscriptions WHERE organization_id = :orgId GROUP BY customer_id
                    UNION
                    SELECT customer_id, MAX(created_at) AS last_ts FROM invoices WHERE organization_id = :orgId GROUP BY customer_id
                    UNION
                    SELECT customer_id, MAX(created_at) AS last_ts FROM usage_events WHERE organization_id = :orgId GROUP BY customer_id
                    UNION
                    SELECT customer_id, MAX(updated_at) AS last_ts FROM credit_accounts WHERE organization_id = :orgId GROUP BY customer_id
                    UNION
                    SELECT customer_id, MAX(updated_at) AS last_ts FROM customer_budgets WHERE organization_id = :orgId GROUP BY customer_id
                    UNION
                    SELECT customer_id, MAX(updated_at) AS last_ts FROM customer_payment_accounts WHERE organization_id = :orgId GROUP BY customer_id
                ) c
                LEFT JOIN customer_payment_accounts cpa
                  ON cpa.organization_id = :orgId AND cpa.customer_id = c.customer_id
                WHERE 1=1
                """ + filter + """
                GROUP BY c.customer_id, cpa.payment_status
                ORDER BY MAX(c.last_ts) DESC, c.customer_id ASC
                LIMIT :limit OFFSET :offset
                """;
        return jdbc.query(sql, params, (rs, rowNum) -> rs.getObject("customer_id", UUID.class));
    }

    public long countCustomerIds(UUID organizationId, String query, String paymentStanding) {
        MapSqlParameterSource params = new MapSqlParameterSource("orgId", organizationId);
        StringBuilder filter = new StringBuilder();
        if (query != null && !query.isBlank()) {
            filter.append(" AND LOWER(CAST(c.customer_id AS TEXT)) LIKE :q ");
            params.addValue("q", "%" + query.trim().toLowerCase() + "%");
        }
        if (paymentStanding != null && !paymentStanding.isBlank()) {
            filter.append(" AND COALESCE(cpa.payment_status, 'ACTIVE') = :standing ");
            params.addValue("standing", paymentStanding.trim().toUpperCase());
        }
        String sql = """
                SELECT COUNT(DISTINCT c.customer_id)
                FROM (
                    SELECT customer_id FROM subscriptions WHERE organization_id = :orgId
                    UNION SELECT customer_id FROM invoices WHERE organization_id = :orgId
                    UNION SELECT customer_id FROM usage_events WHERE organization_id = :orgId
                    UNION SELECT customer_id FROM credit_accounts WHERE organization_id = :orgId
                    UNION SELECT customer_id FROM customer_budgets WHERE organization_id = :orgId
                    UNION SELECT customer_id FROM customer_payment_accounts WHERE organization_id = :orgId
                ) c
                LEFT JOIN customer_payment_accounts cpa
                  ON cpa.organization_id = :orgId AND cpa.customer_id = c.customer_id
                WHERE 1=1
                """ + filter;
        Long cnt = jdbc.queryForObject(sql, params, Long.class);
        return cnt != null ? cnt : 0L;
    }

    public List<CustomerDirectoryItemResponse> loadCustomerDirectoryDetails(UUID organizationId, List<UUID> customerIds) {
        if (customerIds == null || customerIds.isEmpty()) {
            return List.of();
        }
        Map<UUID, Long> activeSubs = new LinkedHashMap<>();
        Map<UUID, Long> totalSubs = new LinkedHashMap<>();
        Map<UUID, Long> invCounts = new LinkedHashMap<>();
        Map<UUID, String> standings = new LinkedHashMap<>();
        Map<UUID, Instant> lastTs = new LinkedHashMap<>();
        Map<UUID, Map<CurrencyCode, BigDecimal>> outstanding = new LinkedHashMap<>();
        Map<UUID, Map<CurrencyCode, BigDecimal>> credits = new LinkedHashMap<>();

        for (UUID id : customerIds) {
            outstanding.put(id, new EnumMap<>(CurrencyCode.class));
            credits.put(id, new EnumMap<>(CurrencyCode.class));
        }

        MapSqlParameterSource params = new MapSqlParameterSource("orgId", organizationId).addValue("ids", customerIds);

        jdbc.query("""
                SELECT customer_id,
                       COUNT(*) AS total_cnt,
                       SUM(CASE WHEN status IN ('ACTIVE', 'TRIALING', 'PAST_DUE') THEN 1 ELSE 0 END) AS active_cnt,
                       MAX(updated_at) AS max_ts
                FROM subscriptions
                WHERE organization_id = :orgId AND customer_id IN (:ids)
                GROUP BY customer_id
                """, params, rs -> {
            UUID cid = rs.getObject("customer_id", UUID.class);
            totalSubs.put(cid, rs.getLong("total_cnt"));
            activeSubs.put(cid, rs.getLong("active_cnt"));
            mergeTs(lastTs, cid, toInstant(rs.getTimestamp("max_ts")));
        });

        jdbc.query("""
                SELECT customer_id, COUNT(*) AS inv_cnt, MAX(created_at) AS max_ts
                FROM invoices
                WHERE organization_id = :orgId AND customer_id IN (:ids)
                GROUP BY customer_id
                """, params, rs -> {
            UUID cid = rs.getObject("customer_id", UUID.class);
            invCounts.put(cid, rs.getLong("inv_cnt"));
            mergeTs(lastTs, cid, toInstant(rs.getTimestamp("max_ts")));
        });

        jdbc.query("""
                SELECT customer_id, payment_status, updated_at
                FROM customer_payment_accounts
                WHERE organization_id = :orgId AND customer_id IN (:ids)
                """, params, rs -> {
            UUID cid = rs.getObject("customer_id", UUID.class);
            standings.put(cid, rs.getString("payment_status"));
            mergeTs(lastTs, cid, toInstant(rs.getTimestamp("updated_at")));
        });

        jdbc.query("""
                SELECT customer_id, currency, COALESCE(SUM(outstanding_amount), 0) AS total
                FROM invoice_payment_statuses
                WHERE organization_id = :orgId AND customer_id IN (:ids) AND outstanding_amount > 0
                GROUP BY customer_id, currency
                """, params, rs -> {
            UUID cid = rs.getObject("customer_id", UUID.class);
            outstanding.get(cid).put(CurrencyCode.valueOf(rs.getString("currency")), rs.getBigDecimal("total"));
        });

        jdbc.query("""
                SELECT customer_id, currency, COALESCE(SUM(available_balance_amount), 0) AS total
                FROM credit_accounts
                WHERE organization_id = :orgId AND customer_id IN (:ids) AND status = 'ACTIVE'
                GROUP BY customer_id, currency
                """, params, rs -> {
            UUID cid = rs.getObject("customer_id", UUID.class);
            credits.get(cid).put(CurrencyCode.valueOf(rs.getString("currency")), rs.getBigDecimal("total"));
        });

        List<CustomerDirectoryItemResponse> result = new ArrayList<>(customerIds.size());
        for (UUID id : customerIds) {
            result.add(new CustomerDirectoryItemResponse(
                    id,
                    activeSubs.getOrDefault(id, 0L),
                    totalSubs.getOrDefault(id, 0L),
                    invCounts.getOrDefault(id, 0L),
                    standings.getOrDefault(id, "ACTIVE"),
                    outstanding.get(id),
                    credits.get(id),
                    lastTs.get(id)
            ));
        }
        return result;
    }

    public List<UsageSeriesPointResponse> findUsageSeries(
            UUID organizationId,
            UUID customerId,
            String metricCode,
            WindowGranularity granularity,
            int limit
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource("orgId", organizationId).addValue("limit", limit);
        StringBuilder where = new StringBuilder(" WHERE ua.organization_id = :orgId ");
        if (customerId != null) {
            where.append(" AND ua.customer_id = :custId ");
            params.addValue("custId", customerId);
        }
        if (metricCode != null && !metricCode.isBlank()) {
            where.append(" AND md.code = :metricCode ");
            params.addValue("metricCode", metricCode.trim());
        }
        if (granularity != null) {
            where.append(" AND ua.granularity = :gran ");
            params.addValue("gran", granularity.name());
        }
        String sql = """
                SELECT ua.metric_definition_id, md.code, md.name, md.unit,
                       ua.aggregation_type, ua.granularity, ua.window_start, ua.window_end,
                       ua.aggregated_value, ua.event_count, ua.result_revision
                FROM usage_aggregations ua
                INNER JOIN metric_definitions md ON md.id = ua.metric_definition_id
                """ + where + """
                ORDER BY ua.window_start DESC, md.code ASC
                LIMIT :limit
                """;
        return jdbc.query(sql, params, this::mapUsagePoint);
    }

    private UsageSeriesPointResponse mapUsagePoint(ResultSet rs, int rowNum) throws SQLException {
        return new UsageSeriesPointResponse(
                rs.getObject("metric_definition_id", UUID.class),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("unit"),
                AggregationType.valueOf(rs.getString("aggregation_type")),
                WindowGranularity.valueOf(rs.getString("granularity")),
                toInstant(rs.getTimestamp("window_start")),
                toInstant(rs.getTimestamp("window_end")),
                rs.getBigDecimal("aggregated_value"),
                rs.getLong("event_count"),
                rs.getLong("result_revision")
        );
    }

    private static void mergeTs(Map<UUID, Instant> map, UUID id, Instant ts) {
        if (ts == null) return;
        Instant cur = map.get(id);
        if (cur == null || ts.isAfter(cur)) {
            map.put(id, ts);
        }
    }

    private static Instant toInstant(Timestamp ts) {
        return ts != null ? ts.toInstant() : null;
    }
}
