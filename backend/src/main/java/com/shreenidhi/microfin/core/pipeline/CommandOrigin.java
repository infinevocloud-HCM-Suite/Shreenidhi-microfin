package com.shreenidhi.microfin.core.pipeline;

/**
 * Distinguishes generic {@code /api/pipeline/**} endpoint calls from stage-owned service calls (T-52 rule 11).
 */
public enum CommandOrigin {
    STAGE_SERVICE,
    GENERIC_ENDPOINT
}
