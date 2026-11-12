package com.shortly.link.domain;

/**
 * Read-only port for other modules (docs/architecture.md §1: redirect depends on
 * the link module's domain layer, not on its persistence internals).
 * Soft-deleted links are invisible: implementations return empty for them.
 */
public interface LinkQueryPort {

    /**
     * Returns an active (non-deleted) link by its numeric ID, or empty if absent
     * or soft-deleted.
     */
    java.util.Optional<LinkView> findActiveById(Long id);
}
