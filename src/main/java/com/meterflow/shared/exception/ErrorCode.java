package com.meterflow.shared.exception;

import org.springframework.http.HttpStatus;

/**
 * Contract for stable machine-readable error descriptors mapped to RFC 9457 Problem Details.
 */
public interface ErrorCode {

    String code();

    HttpStatus status();

    String typeSlug();

    String title();
}
