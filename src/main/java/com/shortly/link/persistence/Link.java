package com.shortly.link.persistence;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

import org.hibernate.annotations.SQLRestriction;

/**
 * A shortened link. Maps to the {@code short_link} table (docs/architecture.md §3).
 *
 * <p>Soft delete: {@code @SQLRestriction} hides deleted rows from every Hibernate query;
 * {@link #markDeleted(Instant)} stamps {@code deleted_at} and the row stays in the table.
 * Rows are never physically removed by the application.
 */
@Entity
@Table(name = "short_link")
@SQLRestriction("deleted_at IS NULL")
public class Link {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "short_link_id_seq")
    @SequenceGenerator(name = "short_link_id_seq", sequenceName = "short_link_id_seq", allocationSize = 1)
    private Long id;

    @Column(name = "url", nullable = false, length = 2048)
    private String url;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    /**
     * Required by JPA; application code must use {@link #Link(String, Instant, Instant)}.
     */
    protected Link() {
    }

    public Link(String url, Instant expiresAt, Instant createdAt) {
        this.url = url;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    /**
     * Fallback guaranteeing {@code created_at} is never inserted as {@code NULL}
     * (Hibernate always supplies the column explicitly, so the database default
     * alone is not sufficient).
     */
    @PrePersist
    void assignCreatedAtIfMissing() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public void markDeleted(Instant deletedAt) {
        this.deletedAt = deletedAt;
    }

    public Long getId() {
        return id;
    }

    public String getUrl() {
        return url;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }
}
