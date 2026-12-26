package com.liftsync.service.storage;

import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Component;

import com.liftsync.config.TransactionManager;
import com.liftsync.model.log.LogReason;
import com.liftsync.service.log.SystemLogService;


@Component
public class S3MediaCleaner {

    private final S3Service s3Service;
    private final TransactionManager transactionManager;
    private final SystemLogService systemLogService;

    public S3MediaCleaner(S3Service s3Service,
                          TransactionManager transactionManager,
                          SystemLogService systemLogService) {
        this.s3Service = s3Service;
        this.transactionManager = transactionManager;
        this.systemLogService = systemLogService;
    }

    // Throws while anything is left, so the caller's transaction rolls back and the keys survive for a retry.
    public void deleteNow(Collection<String> keys) {
        List<String> toDelete = present(keys);
        if (toDelete.isEmpty()) {
            return;
        }

        List<String> refused = s3Service.deleteAll(toDelete);
        if (!refused.isEmpty()) {
            throw new IllegalStateException(
                    "S3 refused to delete " + refused.size() + " of " + toDelete.size() + " objects: " + refused);
        }
    }

    public void deleteAfterCommit(Collection<String> keys, LogReason reason) {
        List<String> toDelete = present(keys);

        if (toDelete.isEmpty()) {
            return;
        }

        transactionManager.runAfterCommit(() -> {
            try {
                List<String> refused = s3Service.deleteAll(toDelete);
                if (!refused.isEmpty()) {
                    systemLogService.error(reason, S3MediaCleaner.class,
                            "S3 refused to delete {} of {} objects: {}", refused.size(), toDelete.size(), refused);
                }
            } catch (Exception e) {
                systemLogService.error(reason, S3MediaCleaner.class,
                        "Failed to delete {} S3 objects: {}", toDelete.size(), e.getMessage());
            }
        });
    }

    private static List<String> present(Collection<String> keys) {
        return keys.stream()
                .filter(key -> key != null && !key.isBlank())
                .distinct()
                .toList();
    }
}
