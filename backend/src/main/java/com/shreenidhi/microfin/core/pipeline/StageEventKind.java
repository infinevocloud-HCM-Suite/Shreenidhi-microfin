package com.shreenidhi.microfin.core.pipeline;

/** Kind of command recorded in {@code sn_core.stage_event}. */
public enum StageEventKind {
    START,
    COMPLETE,
    SEND_BACK,
    REJECT
}
