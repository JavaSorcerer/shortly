package com.shortly.link.persistence;

import java.util.Optional;

import org.springframework.data.repository.Repository;

/**
 * Data access for {@link Link}. Deliberately extends the marker {@link Repository}
 * instead of {@code JpaRepository} so that no delete methods are exposed: deletion
 * happens only through {@link Link#markDeleted(Instant)} followed by {@link #save(Link)}
 * (docs/architecture.md §8).
 */
public interface LinkRepository extends Repository<Link, Long> {

    Link save(Link link);

    Optional<Link> findById(Long id);
}
