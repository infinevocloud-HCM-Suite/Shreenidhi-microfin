package com.shreenidhi.microfin.core.menu.api;

/** Shortcut entry on the phone bottom bar. */
public record MenuLeaf(
    String key,
    String labelKey,
    String label,
    String path,
    String icon
) {
}
