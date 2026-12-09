package com.meterflow.catalogue.infrastructure.persistence;

import com.meterflow.catalogue.api.PackageRoundingPolicy;
import com.meterflow.shared.domain.CurrencyCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * JPA entity storing scalar and extensible JSONB parameters for a pricing component.
 */
@Entity
@Table(name = "charge_configurations")
public class ChargeConfigurationEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "pricing_component_id", nullable = false, updatable = false)
    private UUID pricingComponentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, length = 3)
    private CurrencyCode currency;

    @Column(name = "flat_amount", precision = 19, scale = 4)
    private BigDecimal flatAmount;

    @Column(name = "unit_price", precision = 19, scale = 6)
    private BigDecimal unitPrice;

    @Column(name = "package_size", precision = 24, scale = 6)
    private BigDecimal packageSize;

    @Column(name = "package_price", precision = 19, scale = 4)
    private BigDecimal packagePrice;

    @Enumerated(EnumType.STRING)
    @Column(name = "package_rounding_policy", length = 30)
    private PackageRoundingPolicy packageRoundingPolicy;

    @Column(name = "seat_price", precision = 19, scale = 4)
    private BigDecimal seatPrice;

    @Column(name = "integer_seats_only", nullable = false)
    private boolean integerSeatsOnly;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "config_json", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> configJson;

    protected ChargeConfigurationEntity() {
    }

    public ChargeConfigurationEntity(
            UUID id,
            UUID pricingComponentId,
            CurrencyCode currency,
            BigDecimal flatAmount,
            BigDecimal unitPrice,
            BigDecimal packageSize,
            BigDecimal packagePrice,
            PackageRoundingPolicy packageRoundingPolicy,
            BigDecimal seatPrice,
            boolean integerSeatsOnly,
            Map<String, Object> configJson
    ) {
        this.id = id;
        this.pricingComponentId = pricingComponentId;
        this.currency = currency;
        this.flatAmount = flatAmount;
        this.unitPrice = unitPrice;
        this.packageSize = packageSize;
        this.packagePrice = packagePrice;
        this.packageRoundingPolicy = packageRoundingPolicy;
        this.seatPrice = seatPrice;
        this.integerSeatsOnly = integerSeatsOnly;
        this.configJson = configJson == null ? Map.of() : configJson;
    }

    public UUID getId() { return id; }
    public UUID getPricingComponentId() { return pricingComponentId; }
    public CurrencyCode getCurrency() { return currency; }
    public BigDecimal getFlatAmount() { return flatAmount; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public BigDecimal getPackageSize() { return packageSize; }
    public BigDecimal getPackagePrice() { return packagePrice; }
    public PackageRoundingPolicy getPackageRoundingPolicy() { return packageRoundingPolicy; }
    public BigDecimal getSeatPrice() { return seatPrice; }
    public boolean isIntegerSeatsOnly() { return integerSeatsOnly; }
    public Map<String, Object> getConfigJson() { return configJson; }
}
