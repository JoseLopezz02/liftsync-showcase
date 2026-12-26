package com.liftsync.util;

import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.exception.ConflictException;
import com.liftsync.model.log.LogReason;
import com.liftsync.service.log.SystemLogService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.OptimisticLockException;
import org.springframework.stereotype.Component;

/**
 * Helper class for concurrency control on aggregate roots whose children were modified.
 * It flushes the dirtied root so concurrent writers are detected by its @Version,
 * translating a lock failure into a ConflictException with a localized message.
 */
@Component
public class EntityVersionLockHelper {

    private final EntityManager entityManager;
    private final MessageResolver messageResolver;
    private final SystemLogService systemLogService;

    public EntityVersionLockHelper(EntityManager entityManager,
                                   MessageResolver messageResolver,
                                   SystemLogService systemLogService) {
        this.entityManager = entityManager;
        this.messageResolver = messageResolver;
        this.systemLogService = systemLogService;
    }

    /**
     * Flushes the persistence context when the entity was already dirtied and no explicit
     * lock is needed, so the @Version bump happens as part of that update.
     */
    public void flushOrConflict(String conflictMessageKey) {
        try {
            entityManager.flush();
        } catch (OptimisticLockException e) {

            systemLogService.error(
                    LogReason.ENTITY_VERSION_LOCK,
                    EntityVersionLockHelper.class,
                    "Failed to flush changes, indicating a version conflict: {}", e.getMessage()
            );
            throw new ConflictException(messageResolver.getMessage(conflictMessageKey));
        }
    }
}
