package com.meterflow.catalogue.domain;

import com.meterflow.shared.exception.MeterFlowException;

/**
 * Domain/application exception for catalogue configuration and pricing calculation failures.
 */
public class CatalogueException extends MeterFlowException {

    public CatalogueException(CatalogueErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
