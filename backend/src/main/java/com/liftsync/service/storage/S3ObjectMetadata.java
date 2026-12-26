package com.liftsync.service.storage;

/**
 * What S3 actually holds for a key, as opposed to what a client claimed it
 * uploaded. Read via HeadObject, so no object body is transferred.
 */
public record S3ObjectMetadata(long contentLength, String contentType) {
}
