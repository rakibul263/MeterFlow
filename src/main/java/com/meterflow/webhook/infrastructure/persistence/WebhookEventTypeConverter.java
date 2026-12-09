package com.meterflow.webhook.infrastructure.persistence;

import com.meterflow.webhook.api.WebhookEventType;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter(autoApply = false)
public class WebhookEventTypeConverter implements AttributeConverter<WebhookEventType, String> {

    @Override
    public String convertToDatabaseColumn(WebhookEventType attribute) {
        return attribute == null ? null : attribute.wireName();
    }

    @Override
    public WebhookEventType convertToEntityAttribute(String dbData) {
        return dbData == null ? null : WebhookEventType.fromWireName(dbData);
    }
}
