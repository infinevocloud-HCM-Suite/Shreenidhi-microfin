package com.shreenidhi.microfin.group.centres.api;

/** Request body to set (or clear with {@code null}) the centre's active leader. */
public record CentreLeaderRequest(Long memberId) {
}
