package com.nimbus.saas.domain;

import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

/**
 * Ids are assigned in Java (UUIDs), so Spring Data cannot tell new from existing rows by a null id. This
 * tracks it explicitly, so {@code save()} uses {@code persist} for new rows (one INSERT, same instance)
 * rather than {@code merge} (an extra SELECT and a detached copy).
 */
@MappedSuperclass
public abstract class Identified implements Persistable<Object> {
    @Transient
    private boolean persisted;

    @Override
    public boolean isNew() {
        return !persisted;
    }

    @PostLoad
    @PostPersist
    void markPersisted() {
        persisted = true;
    }
}
