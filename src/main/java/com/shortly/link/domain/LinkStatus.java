package com.shortly.link.domain;

/**
 * Request-time status of a link; never stored in the database
 * (docs/requirements.md FR-03).
 */
public enum LinkStatus {
    ACTIVE, EXPIRED
}
