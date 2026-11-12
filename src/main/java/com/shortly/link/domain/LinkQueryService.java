package com.shortly.link.domain;

import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shortly.link.persistence.LinkRepository;

/**
 * Adapter for {@link LinkQueryPort} backed by the link module's repository.
 * Soft-deleted rows are already filtered out by the entity's {@code @SQLRestriction}.
 */
@Service
public class LinkQueryService implements LinkQueryPort {

    private final LinkRepository linkRepository;

    public LinkQueryService(LinkRepository linkRepository) {
        this.linkRepository = linkRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LinkView> findActiveById(Long id) {
        return linkRepository.findById(id)
                .map(link -> new LinkView(link.getId(), link.getUrl(), link.getCreatedAt(), link.getExpiresAt()));
    }
}
